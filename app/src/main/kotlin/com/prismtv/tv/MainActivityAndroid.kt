package com.prismtv.tv

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.prismtv.core.accounts.Nuvio
import com.prismtv.core.looks.BlurLevel
import com.prismtv.core.looks.ShrinkBlur
import com.prismtv.core.play.Engine
import com.prismtv.core.play.BoxCaps
import com.prismtv.core.play.RateMatch
import com.prismtv.player.BoxCapsReader
import com.prismtv.player.PlayerPair
import com.prismtv.design.glass.GlassPlatform
import com.prismtv.design.glass.LIQUID_SIGMA_DP
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.pictures.AppPictures
import com.prismtv.tv.settings.StepsKind
import com.prismtv.tv.ui.Env
import com.prismtv.tv.ui.LocalEnv
import com.prismtv.tv.trailer.YoutubeView
import com.prismtv.tv.ui.PrismRoot
import com.prismtv.tv.update.InstallEvent
import com.prismtv.tv.update.UpdateInfo
import com.prismtv.tv.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Prism TV's one activity. Every key goes to [AppGraph.onKey] (no Android focus system: each screen's model keeps
 * its own focus, as the Kodi skin's windows do). Intents can open Settings on a page, the Control Centre or the
 * design samples; debug builds also take settings and keys (CI's pictures).
 */
class MainActivity : ComponentActivity() {
    private lateinit var graph: AppGraph
    private var pendingUpdate: UpdateInfo? = null
    private var bridge: TextBridge? = null

    /** The player (Media3), made the first time something plays and let go when the activity ends. */
    /** Media3, with mpv behind it for a video Media3 can't play (Settings › Playback › Video player). */
    private var pair: PlayerPair? = null
    // the first player is made with the Playback settings as they are, so a film starts on it (not on one made again)
    private val engine: PlayerPair get() = pair ?: PlayerPair.make(this, runCatching { graph.playerSetup() }.getOrNull()).also { pair = it }

    /** Home's trailer player (its own small ExoPlayer, made when a trailer starts). */
    private val trailerVideo by lazy { com.prismtv.tv.home.ExoTrailerVideo(this) }

    /** How smoothly the screen follows each arrow press (Settings › System › Help and diagnostics › Diagnostics). */
    private val smooth = com.prismtv.core.diag.Smoothness()
    @Volatile private var vsyncNs = 16_666_667L
    private var frameThread: android.os.HandlerThread? = null
    private val frameWatch = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        smooth.frame(metrics.getMetric(android.view.FrameMetrics.VSYNC_TIMESTAMP), vsyncNs)
    }
    private val previewVideo by lazy { com.prismtv.tv.home.ExoTrailerVideo(this) }

    /** The music player (the app's one, which plays on in the background). */
    private val musicEngine by lazy { com.prismtv.tv.music.ExoMusic(this) }

    /** The side keyboard's microphone (made with the activity, as Android asks of its result callbacks). */
    private val dictation = com.prismtv.tv.keyboard.Dictation(this)

    /** Who waits for the text file being chosen (Accounts › Import keys from a file). */
    private var textFileAnswer: ((String?) -> Unit)? = null

    /**
     * Android's file picker for a text file (made with the activity, as Android asks of its result callbacks). The
     * file is read off the main thread, at most [com.prismtv.core.settings.KeysFile.MAX]; what it holds is never logged.
     */
    private val pickText = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val answer = textFileAnswer ?: return@registerForActivityResult
        textFileAnswer = null
        if (uri == null) {
            answer(null)
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readNBytesCompat(com.prismtv.core.settings.KeysFile.MAX)
                        String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            answer(text)
        }
    }

    /** Who waits for Android's answer about reading the box's music or photos (pick E4). */
    private var filesAnswer: ((Boolean) -> Unit)? = null

    /** Android's own question for leave to read the box's music or photos (made with the activity, as Android asks). */
    private val askMedia = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { given ->
        val answer = filesAnswer ?: return@registerForActivityResult
        filesAnswer = null
        answer(given)
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        // the frames drawn, on their own thread, for Diagnostics' smoothness line
        runCatching {
            val t = android.os.HandlerThread("prism-frames").also { it.start() }
            frameThread = t
            window.addOnFrameMetricsAvailableListener(frameWatch, android.os.Handler(t.looper))
        }
        val app = application as PrismTvApp
        // background work that fails is written down and said, not let take the app down with it
        val guard = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            app.noteTrouble(e)
            Log.w("PrismTV", "background work failed: ${e.javaClass.name}")
            if (::graph.isInitialized) graph.trouble(e)
        }
        graph = AppGraph(app.store, AndroidPlatform(), web = app.web, background = { f -> lifecycleScope.launch(guard) { f() } }, nuvioKey = Nuvio.PUBLISHED_KEY)
        // the box's media keys and Android's controls: next and previous go to Prism TV's queue
        com.prismtv.tv.music.MusicPlayback.onNext = { graph.music.player.next() }
        com.prismtv.tv.music.MusicPlayback.onPrevious = { graph.music.player.previous() }
        // a song in YouTube's player (the music's last resort) is what the media session shows while it plays
        com.prismtv.tv.music.MusicPlayback.onWebPlay = { on -> graph.youtube.setPlaying(on) }
        com.prismtv.tv.music.MusicPlayback.onWebStop = { graph.music.player.stop() }
        lifecycleScope.launch {
            snapshotFlow { com.prismtv.tv.music.MusicWeb.of(graph.music.player, graph.youtube) }
                .collect { com.prismtv.tv.music.MusicPlayback.web(applicationContext, it) }
        }
        handle(intent, fresh = savedInstanceState == null)
        // the start-up piece when Prism TV opens fresh (once per run of the app; not over a film it was asked to play)
        if (savedInstanceState == null && graph.screen != Screen.PLAYER) graph.hello()
        // and the start-up screen over Home while it loads, once per run of the app (debug builds asked for a page by
        // CI go straight to it; prism.action boot pictures the screen and keeps it up)
        if (savedInstanceState == null && !startedOnce) {
            startedOnce = true
            val extras = intent?.extras
            val debugAsk = BuildConfig.DEBUG && extras?.keySet()?.any { it.startsWith("prism.") } == true
            if (debugAsk && extras?.getString("prism.action") == "boot") graph.beginStartUp(hold = true)
            else if (!debugAsk) graph.beginStartUp()
        }
        setContent {
            // debug builds add their test picture (src/debug: a made-up city full of edges, for CI's glass pictures)
            val detail = if (BuildConfig.DEBUG) resources.getIdentifier("backdrop_detail", "drawable", packageName) else 0
            // each decoded the first time it is shown (about 8 MB each at 1920×1080; most runs never show them)
            val own = remember(detail) {
                com.prismtv.tv.pictures.OwnPictures(
                    resources,
                    listOf(R.drawable.backdrop_dusk, R.drawable.backdrop_coast, R.drawable.backdrop_aurora) + listOfNotNull(detail.takeIf { it != 0 }),
                )
            }
            val env = remember(own) {
                Env(
                    backdrops = own,
                    pictures = AppPictures(own, app.pictures),
                    clock = ::clock,
                    timeAt = ::timeAt,
                    version = BuildConfig.VERSION_NAME,
                    video = { m -> VideoSurface(m) },
                    videoCopy = ::copyVideo,
                    noVideoCopy = com.prismtv.player.AMLOGIC,
                    videoBehind = { m -> VideoSurface(m, behind = true) },
                    youtube = { m, mod -> YoutubeView(m, mod) },
                    trailer = { m -> trailerVideo.Surface(m) },
                    livePreview = { m -> previewVideo.Surface(m) },
                    startUpLoop = { m -> com.prismtv.tv.ui.StartUpLoop(m) },
                    startUpLogo = { m -> com.prismtv.tv.ui.StartUpLogo(m) },
                    startUpRibbon = { m -> com.prismtv.tv.ui.StartUpRibbon(m) },
                    appIcon = { m -> com.prismtv.tv.ui.AppIcon(m) },
                )
            }
            CompositionLocalProvider(LocalEnv provides env) { PrismRoot(graph) }
        }
        // an Android text box behind the keyboard, so the Google Home app's remote or a phone can type
        bridge = TextBridge(this, graph).also { it.start(lifecycleScope) }
        // Android 11 and older: the live blur's steps worked out once, before the first page needs them
        if (!GlassPlatform.liveBlur) {
            val m = resources.displayMetrics
            lifecycleScope.launch(Dispatchers.Default) {
                // at the pages' own scale: the screen is 960 dp across whatever Android says (DesignCanvas)
                val d = minOf(m.widthPixels / 960f, m.heightPixels / 540f)
                (listOf(LIQUID_SIGMA_DP) + BlurLevel.entries.flatMap { listOf(it.sigmaDp, it.launcherSigmaDp) }).forEach { ShrinkBlur.stepsFor(it * d, m.widthPixels) }
            }
        }
        // Home's trailer, the music screensaver and the guide's preview look at what is in front four times a second
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(250)
                    // the trailers, the music screensaver (the screen kept on while music plays, opened after the
                    // box's own time) and the Live TV guide's small preview
                    graph.fastTick()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.autoCheck()
                graph.weatherTick()
                while (true) {
                    delay(30_000)
                    graph.tick()
                }
            }
        }
        // what was busy when the app's memory jumped (Trung's "a bit laggy", 22 Dec 2026): a line in the log, no names
        com.prismtv.core.diag.Busy.log = { Log.i("PrismTV", it) }
        // and how much each heavy job made while it ran (ART's running total, Android 6 and later)
        com.prismtv.core.diag.Busy.allocated = {
            runCatching { android.os.Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull() }.getOrNull() ?: -1L
        }
        lifecycleScope.launch {
            val watch = com.prismtv.core.diag.MemoryWatch()
            val rt = Runtime.getRuntime()
            while (true) {
                delay(2_000)
                watch.sample(rt.totalMemory() - rt.freeMemory(), graph.screen.name.lowercase())?.let { Log.i("PrismTV", it) }
            }
        }
        lifecycleScope.launch {
            Updater.events.collect { e ->
                when (e) {
                    InstallEvent.Installing -> graph.show("Installing Prism TV…")
                    is InstallEvent.Failed -> graph.show(e.message)
                    is InstallEvent.NeedsConfirmation -> runCatching { startActivity(e.intent) }
                        .onFailure { graph.show("Android didn’t show its install question.") }
                }
            }
        }
    }

    /**
     * The video: a SurfaceView (HDR and Dolby Vision need one) kept to the film's own shape, with its subtitles over
     * it, given to the player while it is shown.
     */
    @Composable
    private fun VideoSurface(modifier: Modifier, behind: Boolean = false) {
        val e = engine
        // this view only: the film may have moved to a newer one already (the player and Home's backdrop swap)
        val made = remember { arrayOfNulls<android.view.View>(1) }
        AndroidView(factory = { c -> e.videoView(c, behind).also { made[0] = it } }, modifier = modifier)
        DisposableEffect(e) { onDispose { e.detachVideo(made[0]) } }
    }

    /** A small copy of the film's picture for the player panels' glass (Env.videoCopy); null where the box gives none. */
    private suspend fun copyVideo(width: Int): com.prismtv.tv.ui.VideoCopy? {
        val e = pair ?: return null
        return kotlinx.coroutines.suspendCancellableCoroutine { k ->
            e.copyPicture(width) { bitmap, at ->
                val copy = bitmap?.let {
                    com.prismtv.tv.ui.VideoCopy(
                        it.asImageBitmap(),
                        at?.let { r -> androidx.compose.ui.geometry.Rect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) },
                    )
                }
                if (k.isActive) k.resumeWith(Result.success(copy))
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // the phone app answers while Prism TV is on the screen
        graph.shown(true)
        // a paused film let go of its decoders when Prism TV left the screen: read again where it was
        graph.player.shownAgain()
    }

    override fun onStop() {
        super.onStop()
        graph.shown(false)
        // the app left the screen (Home pressed, the box asleep): the film pauses and its place is kept; a YouTube
        // trailer closes
        graph.player.paused()
        graph.youtube.finish()
        // Home's trailer stops at once (no fade: nothing is on the screen); the music screensaver goes
        graph.homeTrailer.stop()
        graph.musicSaver.close()
        trailerVideo.stop()
        // the Live TV guide's small preview ends (it starts again after five seconds on a channel)
        graph.livePreview.stop()
        previewVideo.stop()
        // and the launcher's cards are brought up to date for when it shows
        graph.publishCards()
        // running on behind for the phone app: the memory a screen needs is let go (the Shield closed Prism TV for it)
        if (graph.store.bool(com.prismtv.tv.phone.PhoneHost.SETTING) && graph.store.bool(com.prismtv.tv.phone.PhoneHost.BEHIND)) (application as PrismTvApp).letGoBehind()
    }

    override fun onDestroy() {
        if (graph.player.item != null) graph.player.stopAndClose()
        // the queue is this page's: with it gone, the music ends too
        graph.music.player.stop()
        com.prismtv.tv.music.MusicPlayback.onNext = null
        com.prismtv.tv.music.MusicPlayback.onPrevious = null
        com.prismtv.tv.music.MusicPlayback.onWebPlay = null
        com.prismtv.tv.music.MusicPlayback.onWebStop = null
        com.prismtv.tv.music.MusicPlayback.letGo()
        dictation.release()
        graph.stopSounds()
        // nothing answers the phone once this page is gone (the next start runs it again)
        com.prismtv.tv.phone.PhoneService.keep(applicationContext, false)
        runCatching { window.removeOnFrameMetricsAvailableListener(frameWatch) }
        frameThread?.quitSafely()
        pair?.release()
        pair = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
            bridge?.windowFocused()
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        // what the box and TV can do, read again (another TV, another mode), off the main thread
        lifecycleScope.launch(Dispatchers.Default) { boxCaps = readCaps() }
        // and again when a TV comes or goes while Prism TV is in front (an HDMI switch: his AM9 Pro, 23 Dec 2026);
        // the screen's modes and HDR settle a moment after the plug broadcast
        if (tvWatch == null) tvWatch = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: Intent?) {
                if (isInitialStickyBroadcast) return
                lifecycleScope.launch(Dispatchers.Default) {
                    delay(TV_SETTLE_MS)
                    boxCaps = readCaps()
                }
            }
        }.also {
            androidx.core.content.ContextCompat.registerReceiver(
                this, it, android.content.IntentFilter(android.media.AudioManager.ACTION_HDMI_AUDIO_PLUG),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    override fun onPause() {
        tvWatch?.let { runCatching { unregisterReceiver(it) } }
        tvWatch = null
        super.onPause()
    }

    private var tvWatch: android.content.BroadcastReceiver? = null

    /** What this box and its TV can do (Settings › Playback, the player's Auto); read on resume. */
    @Volatile private var boxCaps: BoxCaps? = null

    private fun readCaps(): BoxCaps = BoxCapsReader.read(applicationContext, runCatching { display }.getOrNull())

    /** Match frame rate or resolution changed the TV's mode (and Prism TV's window asks for it until set back). */
    private var modeChanged = false

    /**
     * Full screen with no system bars, as the launcher does it: boxes with tablet-style Android (the Ugoos AM9 Pro's
     * Android side) otherwise keep a navigation bar across the foot of the TV (his photo, 9 Dec 2026). A swipe or a
     * system key shows them for a moment.
     */
    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun clock(): String = timeAt(System.currentTimeMillis())

    private fun timeAt(ms: Long): String {
        val pattern = if (DateFormat.is24HourFormat(this)) "H:mm" else "h:mm"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))
    }

    /**
     * `prism.action`: `settings` (with `prism.tab`, a section's name or `root` for the list of sections, and `prism.steps`, a slider page), `cc` (the
     * Control Centre), `accounts`, `home` or `samples` (with `prism.page`). Debug builds: `prism.set.<id>` sets a setting, `prism.keys` presses keys (comma list),
     * `prism.picture` (an int) holds one picture behind Home, `prism.sample` (`on`/`off`) Home's made-up titles, `prism.type` text typed into the keyboard on show, `prism.done` its blue key.
     */
    private fun handle(intent: Intent?, fresh: Boolean = true) {
        // a card in the launcher's widgets or Spotlight: play it, or open its page
        if (fresh && intent?.data?.scheme == com.prismtv.core.browse.Link.SCHEME && graph.openLink(intent.dataString)) return
        val extras = intent?.extras ?: return
        if (BuildConfig.DEBUG) {
            extras.keySet().filter { it.startsWith(SET) }.forEach { key ->
                val id = key.removePrefix(SET)
                val value = extras.getString(key) ?: return@forEach
                if (id == "settings_bg") graph.store.setSettingsBackground(value) else graph.store[id] = value
            }
            // prism.musicurl: the made-up songs play this sound file through the box's own player (CI)
            extras.getString("prism.musicurl")?.let { com.prismtv.core.music.SampleMusic.realUrl = it.ifEmpty { null } }
            // prism.translate: the made-up songs' words translated for real, by the box's own translator (CI)
            if (extras.containsKey("prism.translate")) com.prismtv.core.music.SampleMusic.realTranslation = extras.getString("prism.translate") == "real"
            // prism.sample: Home's made-up titles (CI has no TMDb key)
            if (extras.containsKey("prism.sample")) graph.sampleTitles = extras.getString("prism.sample") != "off"
            graph.settingsChanged()
        }
        when (extras.getString("prism.action")) {
            "settings" -> graph.openSettings(
                extras.getString("prism.tab"),
                extras.getString("prism.steps")?.let { s -> StepsKind.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } },
            )
            "samples" -> graph.openSamples(extras.getInt("prism.page", 0))
            // the source list with made-up sources (debug builds: CI has no add-ons)
            "sources" -> if (BuildConfig.DEBUG) graph.openSampleSources()
            "loading" -> if (BuildConfig.DEBUG) graph.openSampleLoading()
            // the player on a made-up episode (debug builds: CI has no video); prism.at: where it is, in seconds
            // prism.film: the made-up film instead (the end screen's More Like This and scene buttons)
            "player" -> if (BuildConfig.DEBUG) {
                graph.openSamplePlayer((extras.getString("prism.at")?.toLongOrNull() ?: 600L) * 1000, film = extras.getString("prism.film") == "true")
            }
            // a real video file through the box's player (debug builds: CI's ASS subtitle test); prism.url: its address
            "video" -> if (BuildConfig.DEBUG) extras.getString("prism.url")?.let { graph.openTestVideo(it) }
            // Watch Party's page with a made-up room of three (debug builds: CI has no relay)
            // prism.party: relay (the page that says one is needed), setup (Settings' menu)
            "party" -> if (BuildConfig.DEBUG) {
                when (extras.getString("prism.party")) {
                    "relay" -> graph.party.start()
                    "setup" -> graph.party.setup()
                    else -> graph.openSampleParty()
                }
            }
            "home" -> graph.goHome()
            // prism.net (debug builds): the network panel open with made-up values (wifi, weak, ethernet, testing,
            // offline, idle), as the launcher's CI pictures it
            "cc" -> {
                graph.openControlCentre()
                if (BuildConfig.DEBUG) extras.getString("prism.net")?.let { graph.openSampleNetPanel(it) }
            }
            "weather" -> graph.openWeather()
            // Settings › System › Help and diagnostics: Diagnostics' answer, and Share the log's code
            "diagnostics" -> {
                graph.openSettings()
                graph.diagnostics()
            }
            "share_log" -> {
                graph.openSettings()
                graph.shareLog()
            }
            // the welcome (no TMDb key at a start)
            "welcome" -> {
                graph.goHome()
                graph.welcomeAtStart(force = true)
            }
            "accounts" -> graph.openAccounts()
            "search" -> graph.openSearch()
            "upcoming" -> graph.openUpcoming()
            "edit_home" -> graph.openEditHome(extras.getString("prism.tab"))
            "edit_bar" -> graph.openEditBar()
            // YouTube's player inside Prism TV with YouTube's own sample video (its API documentation's), for CI
            "youtube" -> if (BuildConfig.DEBUG) graph.playYoutube(extras.getString("prism.key") ?: "M7lc1UVf-VE", "YouTube’s sample video")
            // the Music hub with made-up music (debug builds: CI has no music sources); prism.page: home, albums,
            // album, nowplaying, lyrics, queue
            "music" -> if (BuildConfig.DEBUG) graph.openSampleMusic(extras.getString("prism.page") ?: "home")
            "ask" -> if (BuildConfig.DEBUG) graph.openSampleAsk()
            // Settings' list of add-on links with two made-up ones (a pick opens its moves over the list)
            "links" -> if (BuildConfig.DEBUG) graph.openSampleLinks()
            // the banner over Home (debug builds: its words from prism.page)
            "notice" -> if (BuildConfig.DEBUG) graph.show(extras.getString("prism.page") ?: "That source didn’t play. Trying the next one…")
            // the Live TV page with made-up channels and programmes (debug builds: CI has no live TV sources)
            "live" -> if (BuildConfig.DEBUG) graph.openSampleLive()
            // the guide's Sport page with made-up games over the made-up channels (debug builds)
            "sport" -> if (BuildConfig.DEBUG) graph.openSampleSport()
            // the Photos page with made-up photos (debug builds: CI has no media servers)
            "photos" -> if (BuildConfig.DEBUG) graph.openSamplePhotos()
            // the viewing stats page with made-up numbers (debug builds: CI has no watch history)
            "stats" -> if (BuildConfig.DEBUG) graph.openSampleStats()
            // made-up profiles (debug builds); prism.page: cc (the Control Centre's list), ask (Who's watching), pictures
            "profiles" -> if (BuildConfig.DEBUG) graph.openSampleProfiles(extras.getString("prism.page") ?: "cc")
            // the phone app's code page (debug builds: CI pictures it on the emulator's own address)
            "phone" -> if (BuildConfig.DEBUG) graph.openPhone(withSwitch = false)
        }
        if (BuildConfig.DEBUG) {
            // prism.keys: keys in order; "hold" is OK held (a card's menu)
            extras.getString("prism.keys")?.split(',')?.forEach { k ->
                if (k.trim().equals("hold", ignoreCase = true)) {
                    graph.onHold()
                } else {
                    Nav.entries.firstOrNull { it.name.equals(k.trim(), ignoreCase = true) }?.let {
                        if (it in ARROWS) pressed()
                        graph.onKey(it)
                    }
                }
            }
            // prism.picture: the picture held behind Home (3: the test picture); -1 lets the Spotlight choose again
            // prism.type: text typed into the keyboard on show (Search's own, or the one over a page)
            extras.getString("prism.type")?.let { t ->
                when {
                    graph.keyboard.isOpen -> graph.keyboard.type(t)
                    graph.screen == Screen.SEARCH && graph.search.sideMode -> graph.search.side.typeKeys(t)
                    graph.screen == Screen.SEARCH -> graph.search.keys.type(t)
                    else -> graph.keyboard.type(t)
                }
            }
            // prism.done: the keyboard's blue key (Done, or Search), as Android's keyboard sends it
            if (extras.containsKey("prism.done")) {
                when {
                    graph.keyboard.isSide -> graph.keyboard.submit()
                    graph.screen == Screen.SEARCH && graph.search.sideMode -> graph.search.side.pressSearch()
                    else -> graph.typing?.submit()
                }
            }
            if (extras.containsKey("prism.picture")) graph.home.pinnedPicture = extras.getInt("prism.picture").takeIf { it >= 0 }
        }
    }

    /**
     * OK held for [LONG_PRESS_MS] on a card opens its menu (the launcher's long press). Where a card is in focus, OK
     * waits for its key to come up: let go sooner, it is a plain OK; held, the menu opens and the key coming up does
     * nothing more. Everywhere else OK goes at once, as before.
     */
    private val holdHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var okDown = false
    private var holdFired = false
    private val holdRun = Runnable {
        if (!okDown) return@Runnable
        okDown = false
        holdFired = true
        if (!graph.onHold()) graph.onKey(Nav.OK)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        mediaOf(event.keyCode)?.let { return mediaKey(event, it) }
        val nav = navOf(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (nav == Nav.OK) {
            val first = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
            if (okDown || holdFired || (first && graph.canHold())) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                        okDown = true
                        holdFired = false
                        holdHandler.removeCallbacks(holdRun)
                        holdHandler.postDelayed(holdRun, LONG_PRESS_MS)
                    }
                    KeyEvent.ACTION_UP -> {
                        holdHandler.removeCallbacks(holdRun)
                        val plain = okDown
                        okDown = false
                        holdFired = false
                        if (plain) graph.onKey(Nav.OK)
                    }
                }
                return true
            }
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            // Back and Menu once per press; the arrows repeat while held
            if (event.repeatCount > 0 && (nav == Nav.BACK || nav == Nav.MENU || nav == Nav.OK)) return true
            if (nav in ARROWS) pressed()
            graph.onKey(nav)
        }
        return true
    }

    /** An arrow press: the frames after it are watched, and every 20th press writes the smoothness line in the log. */
    private fun pressed() {
        val hz = runCatching { display?.refreshRate }.getOrNull() ?: 60f
        if (hz > 1f) vsyncNs = (1_000_000_000.0 / hz).toLong()
        smooth.moved(System.nanoTime())
        val n = smooth.count()
        if (n > 0 && n % 20 == 0 && n != loggedAt) {
            loggedAt = n
            smoothLine()?.let { Log.i("PrismFrames", it) }
        }
    }

    private var loggedAt = 0

    private fun smoothLine(): String? {
        val hz = runCatching { display?.refreshRate }.getOrNull() ?: 0f
        val scale = runCatching { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
        return smooth.line(hz, scale)
    }

    /** Media keys Prism TV took when they went down: their key coming up is Prism TV's too. */
    private val mediaTaken = HashSet<Int>()

    /**
     * Fast-forward, Rewind and Stop: Prism TV's while a film or a trailer plays (they skip and stop, as the player's
     * own buttons do), otherwise Android's, which passes them on to the music's own session while music plays. Held,
     * Fast-forward and Rewind go on skipping as Left and Right do; Stop goes once.
     */
    private fun mediaKey(event: KeyEvent, key: MediaKey): Boolean {
        val code = event.keyCode
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) {
                    if (code !in mediaTaken) return super.dispatchKeyEvent(event)
                    if (key != MediaKey.STOP) graph.onMediaKey(key)
                    return true
                }
                if (graph.onMediaKey(key)) {
                    mediaTaken += code
                    return true
                }
                mediaTaken -= code
            }
            KeyEvent.ACTION_UP -> if (mediaTaken.remove(code)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun mediaOf(code: Int): MediaKey? = when (code) {
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> MediaKey.FORWARD
        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> MediaKey.REWIND
        KeyEvent.KEYCODE_MEDIA_STOP -> MediaKey.STOP
        else -> null
    }

    /** A key Prism TV moves and chooses with (arrows, OK, Back, Menu, Play/Pause). */
    fun isNavKey(code: Int): Boolean = navOf(code) != null

    private fun navOf(code: Int): Nav? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> Nav.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> Nav.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> Nav.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> Nav.RIGHT
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> Nav.OK
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> Nav.BACK
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_BUTTON_Y -> Nav.MENU
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> Nav.PLAY_PAUSE
        else -> null
    }

    /** What Prism TV asks of the box. */
    private inner class AndroidPlatform : Platform {
        override val play: Boolean = BuildConfig.PLAY
        // previews are named 1.0.0-preview.N (the workflow's Version step); a stable build has the plain VERSION
        override val stableBuild: Boolean = !BuildConfig.DEBUG && !BuildConfig.VERSION_NAME.contains("-preview")
        override val h24: Boolean get() = DateFormat.is24HourFormat(this@MainActivity)
        override fun smoothness(): String? = smoothLine()

        override fun noteTrouble(e: Throwable) {
            (application as PrismTvApp).noteTrouble(e)
            Log.w("PrismTV", "got over: ${e.javaClass.name}")
        }

        override fun logLine(line: String) {
            Log.i("PrismTV", line)
        }

        // Android hands an app only its own lines of the log (no permission needed): those still in the box's buffer,
        // this run's and the runs before it
        override fun takeCrash(): String? = (application as PrismTvApp).takeCrash()
        override fun keptNotes(): String = (application as PrismTvApp).keptNotes()
        override fun appLog(): String? = runCatching {
            val p = ProcessBuilder("logcat", "-d", "-v", "threadtime").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            text
        }.getOrNull()
        override val engine: Engine get() = this@MainActivity.engine
        override val trailerVideo: com.prismtv.tv.home.TrailerVideo get() = this@MainActivity.trailerVideo
        override val previewVideo: com.prismtv.tv.home.TrailerVideo get() = this@MainActivity.previewVideo

        private val cards by lazy { com.prismtv.tv.launcher.TvCards(applicationContext) }

        override val caps: BoxCaps get() = boxCaps ?: readCaps().also { boxCaps = it }
        override fun capsNow(): BoxCaps = readCaps().also { boxCaps = it }

        /**
         * Match frame rate and Match resolution: Prism TV's window asks the TV for the mode that suits the video. As it
         * ends the window's wish is dropped and the TV goes back to its own mode, unless Match frame rate says "When a
         * video starts" (the TV then stays as it is, as on Apple TV).
         */
        override fun screenFor(shape: Engine.Shape?, rate: RateMatch, size: Boolean): Boolean {
            if (shape == null) {
                if (modeChanged && rate != RateMatch.START) {
                    com.prismtv.player.PlaybackTrail.note("TV mode asked: back to its own")
                    preferMode(0)
                }
                askedMode = 0
                modeChanged = modeChanged && rate == RateMatch.START
                return false
            }
            if (rate == RateMatch.OFF && !size) return false
            val d = runCatching { display }.getOrNull() ?: return false
            val m = BoxCapsReader.modeFor(d, shape, rate != RateMatch.OFF, size) ?: return false
            com.prismtv.player.PlaybackTrail.note("TV mode asked: ${m.physicalWidth}x${m.physicalHeight} ${m.refreshRate} Hz (from ${d.mode.physicalWidth}x${d.mode.physicalHeight} ${d.mode.refreshRate} Hz)")
            askedMode = m.modeId
            preferMode(m.modeId)
            modeChanged = true
            return true
        }

        override fun screenWould(shape: Engine.Shape, rate: RateMatch, size: Boolean): Boolean {
            if (rate == RateMatch.OFF && !size) return false
            val d = runCatching { display }.getOrNull() ?: return false
            val would = runCatching { BoxCapsReader.modeFor(d, shape, rate != RateMatch.OFF, size) != null }.getOrDefault(false)
            if (!would) com.prismtv.player.PlaybackTrail.note("TV mode: nothing to ask for ${shape.fps ?: "an unknown"} fps (on ${d.mode.physicalWidth}x${d.mode.physicalHeight} ${d.mode.refreshRate} Hz)")
            return would
        }

        /**
         * Waits for Android's word that the display is on the mode [screenFor] asked for (DisplayManager's
         * onDisplayChanged, as Kodi and Nuvio wait), at most [ms].
         */
        override suspend fun screenShown(ms: Long): Boolean {
            val want = askedMode
            if (want == 0) return false
            val dm = getSystemService(android.hardware.display.DisplayManager::class.java) ?: return false
            fun on() = runCatching { display?.mode?.modeId == want }.getOrDefault(false)
            val start = android.os.SystemClock.elapsedRealtime()
            val shown = on() || kotlinx.coroutines.withTimeoutOrNull(ms) {
                kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { c ->
                    val l = object : android.hardware.display.DisplayManager.DisplayListener {
                        override fun onDisplayAdded(displayId: Int) = Unit
                        override fun onDisplayRemoved(displayId: Int) = Unit
                        override fun onDisplayChanged(displayId: Int) {
                            if (on() && c.isActive) {
                                dm.unregisterDisplayListener(this)
                                c.resumeWith(Result.success(true))
                            }
                        }
                    }
                    dm.registerDisplayListener(l, android.os.Handler(android.os.Looper.getMainLooper()))
                    c.invokeOnCancellation { dm.unregisterDisplayListener(l) }
                    if (on() && c.isActive) {
                        dm.unregisterDisplayListener(l)
                        c.resumeWith(Result.success(true))
                    }
                }
            } == true
            val took = android.os.SystemClock.elapsedRealtime() - start
            com.prismtv.player.PlaybackTrail.note(if (shown) "TV mode shown after $took ms" else "TV mode not confirmed after $took ms")
            return shown
        }

        /** The display mode last asked for the video (0: none). */
        private var askedMode = 0

        private fun preferMode(id: Int) {
            window.attributes = window.attributes.also { it.preferredDisplayModeId = id }
        }

        override fun publishCards(cards: com.prismtv.tv.LauncherCards) = this.cards.publish(cards)

        override fun openAndroidSettings(): Boolean = start(Intent(Settings.ACTION_SETTINGS))

        override val appId: String get() = packageName

        override val musicEngine: com.prismtv.core.music.MusicEngine get() = this@MainActivity.musicEngine
        override val lyricsEngine: com.prismtv.core.music.LyricsEngine? get() = com.prismtv.player.BoxLyrics.orNull()
        override val lyricsModels: java.io.File get() = java.io.File(noBackupFilesDir, "lyrics-models")
        override val lyricsModelsAddress: String get() = BuildConfig.MODELS_URL

        /**
         * The box's profiles. A switch opens this page again on the new profile's settings (Android's own way to start
         * an activity afresh): the film and the music of the profile before stop with the page, as Kodi's switch does.
         */
        override val profiles: com.prismtv.tv.profiles.ProfileHost by lazy {
            com.prismtv.tv.profiles.AndroidProfiles(application as PrismTvApp) { window.decorView.post { recreate() } }
        }

        /** What the side keyboard learns: its own preferences file, kept on the box (backups are off for the app). */
        override val keyboardStore: com.prismtv.core.keyboard.WordPredictor.Store by lazy {
            val sp = getSharedPreferences("prism_keyboard", MODE_PRIVATE)
            object : com.prismtv.core.keyboard.WordPredictor.Store {
                override fun strings(key: String): Set<String> = sp.getStringSet(key, null)?.toSet().orEmpty()
                override fun putStrings(key: String, value: Set<String>) = sp.edit().putStringSet(key, value).apply()
                override fun string(key: String): String? = sp.getString(key, null)
                override fun putString(key: String, value: String) = sp.edit().putString(key, value).apply()
            }
        }

        override fun dictate(on: Boolean, heard: (com.prismtv.tv.keyboard.Heard) -> Unit) = dictation.dictate(on, heard)

        override fun sound(cue: com.prismtv.core.sound.Cue, volume: Float) = (application as PrismTvApp).sounds.play(cue, volume)

        override fun hello(file: String, volume: Float) = (application as PrismTvApp).sounds.hello(file, volume)

        override fun stopHello() = (application as PrismTvApp).sounds.stopHello()

        /** A trailer in the box's YouTube app (Trailers from › YouTube app): the TV app first. */
        override fun openYoutube(key: String): Boolean {
            if (key.isBlank()) return false
            val web = android.net.Uri.parse("https://www.youtube.com/watch?v=$key")
            return start(Intent(Intent.ACTION_VIEW, web).setPackage("com.google.android.youtube.tv")) ||
                start(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("vnd.youtube:$key"))) ||
                start(Intent(Intent.ACTION_VIEW, web))
        }

        override val main: kotlin.coroutines.CoroutineContext get() = Dispatchers.Main.immediate

        /**
         * The box's address on its home network, for the phone app: the Wi-Fi's or the Ethernet's (a VPN's is passed
         * over, as are addresses outside the home ranges).
         */
        /** The phone's volume buttons: as the remote's own volume keys (the box's suggested stream, its volume panel shown). */
        override fun volume(step: Int): Boolean {
            val am = getSystemService(android.media.AudioManager::class.java) ?: return false
            val direction = when {
                step > 0 -> android.media.AudioManager.ADJUST_RAISE
                step < 0 -> android.media.AudioManager.ADJUST_LOWER
                else -> android.media.AudioManager.ADJUST_TOGGLE_MUTE
            }
            return runCatching {
                am.adjustSuggestedStreamVolume(direction, android.media.AudioManager.USE_DEFAULT_STREAM_TYPE, android.media.AudioManager.FLAG_SHOW_UI)
            }.isSuccess
        }

        private val audio by lazy { getSystemService(android.media.AudioManager::class.java) }

        // a box whose volume is fixed (sent whole over HDMI) has only its mute to go by
        override fun soundOff(): Boolean = runCatching {
            val am = audio ?: return false
            am.isStreamMute(android.media.AudioManager.STREAM_MUSIC) ||
                (!am.isVolumeFixed && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0)
        }.getOrDefault(false)

        override fun homeAddress(): java.net.InetAddress? {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return null
            @Suppress("DEPRECATION")
            val nets = (listOfNotNull(cm.activeNetwork) + cm.allNetworks).distinct()
            for (n in nets) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
                val found = cm.getLinkProperties(n)?.linkAddresses.orEmpty().map { it.address }
                    .firstOrNull { com.prismtv.core.phone.PhoneServer.isLocal(it) && !it.isLinkLocalAddress }
                if (found != null) return found
            }
            return null
        }

        override fun network(): NetState {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return NetState(NetState.Kind.NONE)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return NetState(NetState.Kind.NONE)
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetState(NetState.Kind.ETHERNET)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                    // the signal as the launcher's time pill draws it: 1 to 3 arcs (3 when Android doesn't say)
                    val rssi = caps.signalStrength
                    val bars = when {
                        rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED -> 3
                        rssi >= -60 -> 3
                        rssi >= -72 -> 2
                        else -> 1
                    }
                    NetState(NetState.Kind.WIFI, bars)
                }
                else -> NetState(NetState.Kind.ETHERNET)
            }
        }

        /**
         * Android's own file picker (the Documents app). Many TV boxes have none, or a stand-in that only says so and
         * comes back empty: then false, or a null answer, and Accounts points to the phone.
         */
        override fun pickTextFile(answer: (String?) -> Unit): Boolean {
            textFileAnswer = answer
            return try {
                pickText.launch(arrayOf("text/plain", "application/json", "application/octet-stream", "text/*"))
                true
            } catch (e: ActivityNotFoundException) {
                textFileAnswer = null
                false
            }
        }

        /** The music and photos on the box and its USB drives, as Android lists them (pick E4). */
        override val boxFiles: com.prismtv.core.files.BoxFiles by lazy { com.prismtv.tv.files.BoxFilesAndroid(applicationContext) }

        override fun askFiles(music: Boolean, done: (Boolean) -> Unit) {
            val permission = com.prismtv.tv.files.BoxFilesAndroid.permission(music)
            filesAnswer = done
            try {
                askMedia.launch(permission)
            } catch (e: ActivityNotFoundException) {
                filesAnswer = null
                done(false)
            }
        }

        /** The network panel (the launcher's): Android tells the details without a permission prompt. */
        override fun canReadNetwork(): Boolean = true

        override fun netDetails(): com.prismtv.core.net.NetDetails = com.prismtv.tv.cc.NetInfoAndroid.read(this@MainActivity)

        override fun openNetworkSettings(): Boolean =
            start(Intent(Settings.ACTION_WIFI_SETTINGS)) || start(Intent(Settings.ACTION_WIRELESS_SETTINGS))

        /** The launcher's power menu, asked for without bringing the launcher forward (its accessibility service). */
        override fun powerMenu(): Boolean = askLauncher(ACTION_POWER_MENU)

        override fun sleep(): Boolean = askLauncher(ACTION_SLEEP) || startScreensaver()

        /**
         * Android TV's "Start screensaver after" is the screen time-out (Settings › Device Preferences › Screen
         * saver); none when the screensaver is switched off or set to Never. Five minutes when Android won't say.
         */
        override fun screensaverMinutes(): Int? {
            val enabled = runCatching { Settings.Secure.getInt(contentResolver, "screensaver_enabled", 1) != 0 }.getOrDefault(true)
            val ms = runCatching { Settings.System.getLong(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) }.getOrDefault(5L * 60_000)
            return com.prismtv.core.music.MusicSaver.minutesOf(ms, enabled)
        }

        override fun keepAwake(on: Boolean) {
            if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        /** The launcher's screensaver (it takes `prism.action=screensaver`), else Android's own. */
        override fun startScreensaver(): Boolean = LAUNCHERS.any { pkg ->
            packageManager.getLaunchIntentForPackage(pkg) != null &&
                start(Intent().setComponent(ComponentName(pkg, "com.prismtv.launcher.MainActivity")).putExtra("prism.action", "screensaver"))
        } || start(Intent().setComponent(ComponentName("com.android.systemui", "com.android.systemui.Somnambulator")))

        /**
         * A broadcast to the launcher's receiver for [action], only to the Prism TV apps (signature permission
         * [PERMISSION], declared by both); false when no installed launcher has that receiver yet.
         */
        override fun phoneBehind(on: Boolean) = com.prismtv.tv.phone.PhoneService.keep(applicationContext, on)

        override fun freeStorageMb(): Long? = runCatching { android.os.StatFs(cacheDir.path).availableBytes / (1024L * 1024) }.getOrNull()

        override fun link(): com.prismtv.core.play.CapsCheck.Link? {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return null
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return com.prismtv.core.play.CapsCheck.Link(wired = true)
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
            // the band and the speed agreed with the router from Wi-Fi's own report (ACCESS_WIFI_STATE); the signal
            // from either
            @Suppress("DEPRECATION")
            val info = runCatching { applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.connectionInfo }.getOrNull()
            val rssi = caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED } ?: info?.rssi?.takeIf { it in -126..-1 }
            return com.prismtv.core.play.CapsCheck.Link(
                wired = false,
                signalDbm = rssi,
                linkMbps = info?.linkSpeed?.takeIf { it > 0 },
                mhz = info?.frequency?.takeIf { it > 0 },
            )
        }

        override val launcherLink: Boolean
            get() = LAUNCHERS.any { pkg ->
                runCatching { packageManager.queryBroadcastReceivers(Intent(ACTION_SHOW_PRISM_TV).setPackage(pkg), 0).isNotEmpty() }.getOrDefault(false)
            }

        // Prism TV Launcher ends its screensaver and opens Prism TV (an app behind others may not open its own screen
        // since Android 10); without it, Android is asked, which it may refuse
        override fun comeForward(): Boolean {
            if (askLauncher(ACTION_SHOW_PRISM_TV)) {
                Log.i("PrismTV", "phone app: asked the launcher to bring Prism TV forward")
                return true
            }
            val i = Intent(this@MainActivity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            val ok = start(i)
            Log.i("PrismTV", "phone app: no launcher link; Android ${if (ok) "was asked" else "refused"} to bring Prism TV forward")
            return ok
        }

        private fun askLauncher(action: String): Boolean = LAUNCHERS.any { pkg ->
            val i = Intent(action).setPackage(pkg)
            val there = runCatching { packageManager.queryBroadcastReceivers(i, 0).isNotEmpty() }.getOrDefault(false)
            there && runCatching { sendBroadcast(i, PERMISSION) }.isSuccess
        }

        private val isEmulator: Boolean = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish") ||
            Build.FINGERPRINT.startsWith("generic")

        override val versionName: String get() = BuildConfig.VERSION_NAME
        override val deviceLanguage: String get() = resources.configuration.locales.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag() ?: "en"

        /** Your own font files: the app's own folder, which nothing else reads and no backup copies. */
        override val fontsDir: java.io.File get() = java.io.File(filesDir, "fonts")
        override val watchDir: java.io.File get() = java.io.File(cacheDir, "watch")

        override fun useFont(drawWith: String, stamp: Int) = com.prismtv.tv.looks.AppFont.use(drawWith, fontsDir)

        override fun checkForUpdate(automatic: Boolean): Boolean {
            if (BuildConfig.PLAY) return false
            // CI's Android TV emulators never look on their own: an offer would cover the pictures
            if (automatic && isEmulator) return false
            lifecycleScope.launch {
                Updater.check(previews = graph.store.bool(com.prismtv.core.settings.AndroidCatalogue.UPDATE_PREVIEWS)).fold(
                    onSuccess = { info ->
                        pendingUpdate = info
                        graph.updateFound(info?.let { UpdateOffer(it.versionName, it.notes, it.versionCode) }, current = BuildConfig.VERSION_NAME)
                    },
                    onFailure = { graph.updateFound(null, failed = "Couldn’t reach GitHub. Check the box’s network and try again.") },
                )
            }
            return true
        }

        override fun installUpdate() {
            val info = pendingUpdate ?: return
            val ctx = this@MainActivity
            if (!Updater.canInstall(ctx)) {
                graph.show("Allow Prism TV to install apps, then choose Check for updates again (Settings › System).")
                start(Updater.permissionIntent(ctx))
                return
            }
            lifecycleScope.launch {
                runCatching {
                    val apk = Updater.download(ctx, info) {}
                    when (Updater.verify(ctx, apk)) {
                        Updater.Verdict.Ok -> Updater.install(ctx, apk)
                        Updater.Verdict.NotAnUpdate -> graph.show("This version is already installed.")
                        Updater.Verdict.DifferentSigner -> graph.show("This download isn’t signed like the installed Prism TV, so it wasn’t installed.")
                        Updater.Verdict.Unreadable -> graph.show("The download couldn’t be read. Try again.")
                    }
                }.onFailure {
                    Log.w("PrismUpdate", "Update failed", it)
                    graph.show("The update couldn’t be downloaded. Try again.")
                }
            }
        }

        override fun leave() {
            moveTaskToBack(true)
        }

        private fun start(i: Intent): Boolean = try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private companion object {
        /** The launcher's long press (MainActivity.handleSelect). */
        const val LONG_PRESS_MS = 550L
        /** After an HDMI plug change, how long until the screen's modes and HDR are read again. */
        const val TV_SETTLE_MS = 2_500L
        const val SET = "prism.set."
        val ARROWS = setOf(Nav.UP, Nav.DOWN, Nav.LEFT, Nav.RIGHT)
        val LAUNCHERS = listOf("com.prismtv.launcher", "com.prismtv.launcher.play")
        const val PERMISSION = "com.prismtv.permission.ACTIONS"
        const val ACTION_POWER_MENU = "com.prismtv.launcher.action.POWER_MENU"
        const val ACTION_SLEEP = "com.prismtv.launcher.action.SLEEP"
        /** The launcher ends its screensaver and opens Prism TV (the phone app needs the TV's screen). */
        const val ACTION_SHOW_PRISM_TV = "com.prismtv.launcher.action.SHOW_PRISM_TV"

        /** The start-up screen has shown in this run of the app (the activity can be made again, the app not). */
        var startedOnce = false
    }
}
