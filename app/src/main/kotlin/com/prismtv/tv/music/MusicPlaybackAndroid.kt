package com.prismtv.tv.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.prismtv.core.music.MusicEngine
import com.prismtv.core.music.MusicEvent
import com.prismtv.core.music.MusicStream
import com.prismtv.tv.MainActivity
import com.prismtv.player.SoundRenderersFactory

/**
 * The app's one music player (Media3's ExoPlayer, sound only), made once for the app's life. A media session in
 * [MusicService] wraps it, so the music plays on when Prism TV leaves the screen (Home, another app) and the box's
 * media keys and Android's own controls reach it. Its next and previous go to Prism TV's queue ([onNext],
 * [onPrevious]); everything else is the player's own, except while a song plays in YouTube's player ([web]).
 */
@OptIn(UnstableApi::class)
object MusicPlayback {
    private var exo: ExoPlayer? = null
    private var connecting: ListenableFuture<MediaController>? = null

    /** The song's headers (an add-on's or a server's), sent with every request for it. */
    @Volatile var headers: Map<String, String> = emptyMap()

    /** Next and previous from the box's media keys or Android's controls: Prism TV's queue. */
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null

    /** Play/Pause and Stop for a song in YouTube's player ([web]): its page's, and the music's own Stop. */
    var onWebPlay: ((Boolean) -> Unit)? = null
    var onWebStop: (() -> Unit)? = null

    /** The song YouTube's player plays for the music ([MusicWeb]), and when its place was read. Main thread. */
    private var webSong: WebSong? = null
    private var webAt = 0L

    /** The session's player while the session lives ([MusicService]). */
    private var shown: SessionPlayer? = null

    fun player(context: Context): ExoPlayer = exo ?: make(context.applicationContext).also { exo = it }

    /** Bytes the song's server has sent since [ExoMusic.play] last set it to 0 ([MusicEngine.bytesIn]). */
    val bytesIn = java.util.concurrent.atomic.AtomicLong()

    /** Counts what comes in over the network, on the player's loading thread. */
    private val counting = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork) bytesIn.addAndGet(bytesTransferred.toLong())
        }
    }

    /**
     * A song plays in YouTube's player for the music (or none, null): the session shows it, its title, picture, place
     * and Play/Pause, in place of this player's (which plays nothing then). Main thread.
     */
    fun web(c: Context, song: WebSong?) {
        val old = webSong
        val now = SystemClock.elapsedRealtime()
        val tell = MusicWeb.worthTelling(old, song, now - webAt)
        if (!tell && song != null) return
        webSong = song
        webAt = now
        if (song != null) keepAlive(c)
        if (tell) shown?.refresh()
    }

    private fun make(c: Context): ExoPlayer {
        val web = DefaultHttpDataSource.Factory()
            .setUserAgent("PrismTV-Android")
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(true)
            .setTransferListener(counting)
        val sources = DefaultDataSource.Factory(c, ResolvingDataSource.Factory(web) { spec ->
            val h = headers
            if (h.isNotEmpty()) spec.withAdditionalHeaders(h) else spec
        })
        val music = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        // Prism TV's own sound decoders after the box's: an Atmos song on a box with no Dolby decoder and no Dolby out
        return ExoPlayer.Builder(c, SoundRenderersFactory(c))
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            // a film or a call takes the sound: the music pauses (and the player stops it for a film)
            .setAudioAttributes(music, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    /** What the session shows Android: the player, with next and previous always offered (Prism TV's queue). */
    fun sessionPlayer(c: Context): Player = SessionPlayer(player(c)).also { shown = it }

    /** The session is gone ([MusicService.onDestroy]). */
    fun sessionGone() {
        shown = null
    }

    private class SessionPlayer(exo: Player) : ForwardingSimpleBasePlayer(exo) {
        fun refresh() = invalidateState()

        override fun getState(): State {
            val s = super.getState()
            val w = webSong ?: return s.buildUpon().setAvailableCommands(withQueue(s.availableCommands)).build()
            // the song in YouTube's player: one item, ready, playing or paused, its place running on from the last read
            val meta = MediaMetadata.Builder().setTitle(w.title).setArtist(w.artist)
                .apply { if (w.art.startsWith("http")) setArtworkUri(Uri.parse(w.art)) }
                .build()
            val item = MediaItemData.Builder(w.key)
                .setMediaItem(MediaItem.Builder().setMediaId(w.key).setMediaMetadata(meta).build())
                .apply { if (w.durationMs > 0) setDurationUs(w.durationMs * 1000L) }
                .build()
            val at = w.positionMs + if (w.playing) SystemClock.elapsedRealtime() - webAt else 0L
            val place = (if (w.durationMs > 0) at.coerceAtMost(w.durationMs) else at).coerceAtLeast(0L)
            val commands = Player.Commands.Builder().addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            ).build()
            return s.buildUpon()
                .setAvailableCommands(withQueue(commands))
                .setPlayerError(null)
                .setPlaylist(listOf(item))
                .setCurrentMediaItemIndex(0)
                .setPlaybackState(Player.STATE_READY)
                .setIsLoading(false)
                .setPlayWhenReady(w.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setContentPositionMs(
                    if (w.playing) SimpleBasePlayer.PositionSupplier.getExtrapolating(place, 1f)
                    else SimpleBasePlayer.PositionSupplier.getConstant(place),
                )
                .build()
        }

        private fun withQueue(c: Player.Commands): Player.Commands = c.buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT).add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS).add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .build()

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            val w = webSong ?: return super.handleSetPlayWhenReady(playWhenReady)
            onWebPlay?.invoke(playWhenReady)
            // shown at once; the page's own word follows ([web])
            webSong = w.copy(positionMs = w.positionMs + if (w.playing) SystemClock.elapsedRealtime() - webAt else 0L, playing = playWhenReady)
            webAt = SystemClock.elapsedRealtime()
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> {
            if (webSong == null) return super.handleStop()
            onWebStop?.invoke()
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> = when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                onNext?.invoke()
                Futures.immediateVoidFuture()
            }
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                onPrevious?.invoke()
                Futures.immediateVoidFuture()
            }
            // YouTube's player is not moved from outside
            else -> if (webSong != null) Futures.immediateVoidFuture() else super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
    }

    /** The service started (by connecting to its session), so the music may play on behind other apps. */
    fun keepAlive(c: Context) {
        if (connecting != null) return
        val app = c.applicationContext
        connecting = MediaController.Builder(app, SessionToken(app, ComponentName(app, MusicService::class.java))).buildAsync()
    }

    /** The music is over (the app closes): the service is let go. */
    fun letGo() {
        connecting?.let { MediaController.releaseFuture(it) }
        connecting = null
    }
}

/** Prism TV's media session: the music plays on in the background, Android shows what plays and its controls work. */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, MusicPlayback.sessionPlayer(this)).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * Android can start this service on its own: a media key pressed when no player is active goes to the last app that
     * played (Prism TV after its music), by starting this service in the foreground. Media3 only goes to the foreground
     * once something plays, so when the key started nothing Android closed the whole app ten seconds later ("did not
     * then call Service.startForeground()", his Shield in Music search, 21 Dec 2026). Each start while nothing plays
     * goes to the foreground at once and leaves it again (the notice is never kept), and the service stops after a
     * few seconds if nothing has started playing (it stays alive while the app is open: the app is connected to it).
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val r = super.onStartCommand(intent, flags, startId)
        if (!isPlaybackOngoing) {
            runCatching {
                startForeground(START_NOTICE, startNotice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            Handler(Looper.getMainLooper()).postDelayed({ if (!isPlaybackOngoing) stopSelf(startId) }, IDLE_STOP_MS)
        }
        return r
    }

    private fun startNotice(): Notification {
        val notices = getSystemService(NotificationManager::class.java)
        if (notices.getNotificationChannel(START_CHANNEL) == null) {
            notices.createNotificationChannel(NotificationChannel(START_CHANNEL, "Music", NotificationManager.IMPORTANCE_LOW))
        }
        return Notification.Builder(this, START_CHANNEL).setSmallIcon(applicationInfo.icon).setContentTitle("Prism TV").build()
    }

    override fun onDestroy() {
        // the player is the app's (MusicPlayback): only the session goes
        MusicPlayback.sessionGone()
        session?.release()
        session = null
        super.onDestroy()
    }

    private companion object {
        /** Not Media3's own notice (1001). */
        const val START_NOTICE = 4711
        const val START_CHANNEL = "music_start"
        const val IDLE_STOP_MS = 5_000L
    }
}

/** [MusicEngine] on the app's one music player. Called on the main thread. */
@OptIn(UnstableApi::class)
class ExoMusic(private val context: Context) : MusicEngine {
    private val p: ExoPlayer get() = MusicPlayback.player(context)
    override var listener: ((MusicEvent) -> Unit)? = null
    private var told = false
    private var attached = false

    private val events = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> if (!told) {
                    told = true
                    listener?.invoke(MusicEvent.Started)
                }
                Player.STATE_ENDED -> listener?.invoke(MusicEvent.Ended)
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (told) listener?.invoke(MusicEvent.Playing(isPlaying))
        }

        override fun onPlayerError(error: PlaybackException) {
            // a link that said nothing of its kind and was not a file the player knows: a playlist of parts, as
            // Kodi's player would have found by looking (HLS, then DASH), before it is called a failure
            val again = tries.firstOrNull()
            if (!told && again != null && error.errorCode in NOT_A_FILE) {
                tries = tries.drop(1)
                return load(again)
            }
            listener?.invoke(MusicEvent.Failed(plain(error), again = passing(error), detail = logDetail(error)))
        }
    }

    private var url = ""
    private var meta: MediaMetadata = MediaMetadata.EMPTY

    /** The kinds of link still to try for this song when it would not open as the kind it was taken for. */
    private var tries: List<String> = emptyList()

    override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) =
        play(MusicStream(url, headers), title, artist, art)

    override fun play(s: MusicStream, title: String, artist: String, art: String) {
        if (!attached) {
            p.addListener(events)
            attached = true
        }
        MusicPlayback.keepAlive(context)
        MusicPlayback.headers = s.headers
        url = s.url
        meta = MediaMetadata.Builder().setTitle(title).setArtist(artist)
            .apply { if (art.startsWith("http")) setArtworkUri(Uri.parse(art)) }
            .build()
        told = false
        MusicPlayback.bytesIn.set(0L)
        // a kind the source named is taken at its word; a link that named none is opened as a file first
        tries = if (s.kind.isEmpty()) listOf(MusicStream.HLS, MusicStream.DASH) else emptyList()
        load(s.kind)
    }

    private fun load(kind: String) {
        val item = MediaItem.Builder().setUri(url).setMediaMetadata(meta)
        when (kind) {
            MusicStream.HLS -> item.setMimeType(MimeTypes.APPLICATION_M3U8)
            MusicStream.DASH -> item.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        p.setMediaItem(item.build())
        p.prepare()
        p.playWhenReady = true
    }

    /** Sound check: the song's level (ExoPlayer's own volume; passthrough audio such as Dolby Atmos is not touched). */
    override fun volume(level: Float) {
        p.volume = level.coerceIn(0f, 1f)
    }

    override fun pause() = p.pause()
    override fun resume() = p.play()
    override fun seekTo(ms: Long) = p.seekTo(ms)

    override fun stop() {
        told = false
        tries = emptyList()
        p.stop()
        p.clearMediaItems()
    }

    override val positionMs: Long get() = p.currentPosition
    override val durationMs: Long get() = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
    override val playing: Boolean get() = p.isPlaying
    override val bytesIn: Long get() = MusicPlayback.bytesIn.get()

    /** The codec as the music words name it (eac3_joc is Dolby Atmos, flac and alac lossless). */
    override val codec: String get() = when (val mime = p.audioFormat?.sampleMimeType.orEmpty()) {
        "audio/eac3-joc" -> "eac3_joc"
        "audio/eac3" -> "eac3"
        "audio/ac3" -> "ac3"
        "audio/true-hd" -> "truehd"
        "audio/flac" -> "flac"
        "audio/alac" -> "alac"
        "audio/mp4a-latm" -> "aac"
        "audio/mpeg" -> "mp3"
        "audio/opus" -> "opus"
        "audio/vorbis" -> "vorbis"
        "audio/raw" -> "pcm"
        else -> mime.substringAfter('/')
    }

    private companion object {
        /** What the player says of a link that is not a file it knows (a playlist of parts opened as a file). */
        val NOT_A_FILE = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        )
    }

    /** A server's passing trouble: worth the same link once more ([MusicEvent.Failed.again]). */
    private fun passing(e: PlaybackException): Boolean = e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        ((e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0) in 500..599

    /** For the box's log: the player's name for the error, and the server's answer when it gave one (never the link). */
    private fun logDetail(e: PlaybackException): String {
        val code = (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        return e.errorCodeName + (code?.let { ", answer $it" } ?: "")
    }

    private fun plain(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "no connection to its server"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "its server refused it"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "it is not there any more"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "this box cannot play its sound"
        else -> "it could not be played"
    }
}
