package com.prismtv.tv.home

import android.content.Context
import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Home's trailer player: a small ExoPlayer of its own (never the film's), made when a trailer starts and let go when
 * it stops, drawn on a TextureView so the page's shades and rows lie over it in order. Trailers are SDR films from
 * IMDb: a TextureView is fine for them (the film's player keeps its SurfaceView for HDR and Dolby Vision).
 */
/** How long after a trailer stops its player is let go (the card's shrink takes 520 ms). */
private const val RELEASE_AFTER_MS = 900L

/**
 * How far ahead a trailer is read: 15 to 20 s and at most 16 MB, not Media3's 50 s (30 to 50 MB of a 1080p trailer).
 * Every trailer's player has its own buffer, thrown away with it; on Home, where a trailer starts on each title the
 * focus rests on, that was the large-object churn in his Shield's log (15 Dec 2026).
 */
private const val AHEAD_MS = 15_000
private const val AHEAD_MOST_MS = 20_000
private const val AHEAD_BYTES = 16 * 1024 * 1024

@OptIn(UnstableApi::class)
class ExoTrailerVideo(private val context: Context) : TrailerVideo {
    private var player: ExoPlayer? by mutableStateOf(null)
    private var drawn = false
    private var failed = false
    private var retried = false
    private var view: TextureView? = null
    private var aspect = 0f

    /** The whole picture, kept to its own shape (black bars as on Kodi): a TextureView stretches it otherwise. */
    private fun fit(v: TextureView) {
        val w = v.width.toFloat()
        val h = v.height.toFloat()
        if (aspect <= 0f || w <= 0f || h <= 0f) return
        val screen = w / h
        val m = Matrix()
        if (aspect > screen) m.setScale(1f, screen / aspect, w / 2, h / 2) else m.setScale(aspect / screen, 1f, w / 2, h / 2)
        v.setTransform(m)
    }

    override var noPicture = false
        private set

    override fun start(url: String, volume: Float) = start(url, volume, emptyMap())

    /** Also the Live TV guide's small preview (a channel's stream, with the headers its server wants). */
    override fun start(url: String, volume: Float, headers: Map<String, String>) {
        stop()
        drawn = false
        failed = false
        retried = false
        noPicture = false
        aspect = 0f
        val agent = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value ?: "PrismTV-Android"
        val web = DefaultHttpDataSource.Factory().setUserAgent(agent).setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) })
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                AHEAD_MS, AHEAD_MOST_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setTargetBufferBytes(AHEAD_BYTES)
            .build()
        val p = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(web))
            .setLoadControl(load)
            .build()
        p.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                drawn = true
            }

            override fun onPlayerError(error: PlaybackException) {
                // the Shield's decoder can refuse a new picture surface as the trailer starts (MediaCodec
                // setOutputSurface: "requested buffer count 2 is less than minimum 3", his log of 15 Dec 2026): once,
                // the trailer is opened again where it was, its decoder made afresh on the surface there is now
                val type = (error as? ExoPlaybackException)?.type
                if (!retried && player === p && (type == ExoPlaybackException.TYPE_UNEXPECTED || type == ExoPlaybackException.TYPE_RENDERER)) {
                    retried = true
                    p.prepare()
                    return
                }
                failed = true
            }

            override fun onTracksChanged(tracks: Tracks) {
                noPicture = !tracks.isEmpty && tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.containsType(C.TRACK_TYPE_VIDEO)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                aspect = if (videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 0f
                view?.let(::fit)
            }
        })
        // a trailer is no reason to take the sound from anything else, nor to keep the screen from sleeping
        p.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            false,
        )
        p.volume = volume
        view?.let { p.setVideoTextureView(it) }
        p.setMediaItem(MediaItem.fromUri(url))
        p.playWhenReady = true
        p.prepare()
        player = p
        // no screensaver over a playing trailer
        view?.keepScreenOn = true
    }

    override fun volume(v: Float) {
        player?.volume = v
    }

    override fun stop() {
        val p = player ?: return
        player = null
        view?.keepScreenOn = false
        // let go once the page's motion is over: a player's release waits for its decoders and its sound (a fifth of a
        // second and more on the Shield), and Back from a card's trailer lost the card's whole shrink to that wait
        p.volume = 0f
        p.playWhenReady = false
        main.postDelayed({ p.release() }, RELEASE_AFTER_MS)
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    override val positionMs: Long
        get() {
            val p = player ?: return -1
            return if (drawn) p.currentPosition else -1
        }

    override val over: Boolean
        get() {
            val p = player ?: return true
            return failed || p.playbackState == Player.STATE_ENDED
        }

    /** The surface behind Home: the playing trailer is drawn on it, filling the screen. */
    @Composable
    fun Surface(modifier: Modifier) {
        val p = player
        AndroidView(
            factory = { c ->
                TextureView(c).also { t ->
                    view = t
                    t.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> fit(v as TextureView) }
                }
            },
            modifier = modifier,
            update = { v ->
                p?.setVideoTextureView(v)
                v.keepScreenOn = p != null
                fit(v)
            },
            onRelease = { v ->
                player?.clearVideoTextureView(v)
                if (view === v) view = null
            },
        )
    }
}
