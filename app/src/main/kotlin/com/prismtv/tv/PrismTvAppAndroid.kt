package com.prismtv.tv

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import com.prismtv.core.diag.CrashNote
import com.prismtv.core.net.DiskCache
import com.prismtv.core.net.LayeredCache
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.UrlHttp
import com.prismtv.core.profiles.ProfileBook
import com.prismtv.core.profiles.Profiles
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.SettingsBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.pictures.WebPictures
import java.io.File
import kotlin.concurrent.thread

/**
 * Prism TV's process: the profile in use, its settings and its answers from the web live here, for as long as the app
 * does (the screens' models are the page's).
 */
class PrismTvApp : Application() {
    /** The profiles on this box and the one in use (the box's own file, in no profile). */
    lateinit var profiles: ProfileBook
        private set

    /** The settings of the profile in use. */
    lateinit var store: SettingsStore
        private set

    /** TMDb's and the add-ons' answers, kept in memory and in the app's cache (each profile its own). */
    lateinit var web: Web
        private set

    /** Pictures from the web, kept for the app's life. */
    lateinit var pictures: WebPictures
        private set

    /** The interface sounds, loaded once for the app's life. */
    val sounds by lazy { com.prismtv.tv.sound.UiSounds(this) }

    override fun onCreate() {
        super.onCreate()
        // debug builds say (in the log, tag StrictMode) whenever the main thread touches the disk or the network, and
        // when a stream, a registration or the activity is left open: CI keeps those lines (strictmode.txt)
        if (BuildConfig.DEBUG) {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
            )
            android.os.StrictMode.setVmPolicy(
                android.os.StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects().detectLeakedRegistrationObjects().detectActivityLeaks().penaltyLog().build(),
            )
        }
        // a crash is written down (its kinds and places, never its messages) for the next start and the shared log
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { File(filesDir, CRASH_NEW).writeText(CrashNote.of(e) + "(thread ${t.name}, version ${BuildConfig.VERSION_NAME})\n") }
            before?.uncaughtException(t, e)
        }
        profiles = ProfileBook(com.prismtv.tv.profiles.PrefsShelf(this))
        load(profiles.activeId)
        pictures = WebPictures(this)
        sounds.hashCode()  // loaded now, so the first move is heard
    }

    /** The crash of the run before, once (it is then kept as the last one for the shared log); null when none. */
    fun takeCrash(): String? = runCatching {
        val f = File(filesDir, CRASH_NEW)
        if (!f.isFile) return@runCatching null
        val text = f.readText()
        f.renameTo(File(filesDir, CRASH_KEPT))
        text
    }.getOrNull()

    /** The last crash written down (shown or not), and the last trouble in background work Prism TV got over. */
    fun keptNotes(): String = listOf(CRASH_NEW to "Last crash", CRASH_KEPT to "Last crash", TROUBLE to "Last trouble got over")
        .mapNotNull { (name, title) -> File(filesDir, name).takeIf { it.isFile }?.let { "$title (${java.util.Date(it.lastModified())}):\n${it.readText()}" } }
        .joinToString("\n")

    /** Background work that failed and was got over: written down as a crash is. */
    fun noteTrouble(e: Throwable) {
        runCatching { File(filesDir, TROUBLE).writeText(CrashNote.of(e) + "(version ${BuildConfig.VERSION_NAME})\n") }
    }

    /** Profile [id] is the one in use from now: its settings and answers (the page then opens again on them). */
    fun useProfile(id: String) {
        profiles.use(id)
        load(profiles.activeId)
    }

    /** The web answers kept in memory (the disk keeps them too): let go when Android asks for memory back. */
    private var answersInMemory: MemoryCache? = null

    /**
     * Android asks for memory back: a film playing, or Prism TV gone to the background. Pictures and web answers kept
     * in memory shrink or go; both are on disk and come back when they are shown again. Before, nothing let go, and the
     * picture memory (an eighth of the app's heap) stayed full under a 4K film and in the background.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::pictures.isInitialized) return
        @Suppress("DEPRECATION") // the RUNNING_ levels: Android 14 no longer sends them, Android 11 to 13 do
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
                pictures.shrink(0f)
                answersInMemory?.clear()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> pictures.shrink(0.5f)
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> pictures.shrink(0.25f)
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> pictures.shrink(0.5f)
        }
    }

    /**
     * Prism TV went behind another app or the screensaver while it stays running for the phone app: Android no longer
     * asks for memory back from a running service, so the pictures and answers in memory go now (both are on disk).
     */
    fun letGoBehind() {
        if (!::pictures.isInitialized) return
        pictures.shrink(0f)
        answersInMemory?.clear()
    }

    private fun load(id: String) {
        val maker = android.os.Build.MANUFACTURER.orEmpty()
        store = SettingsStore(PrefsBackend(this, Profiles.settingsFile(id)), AndroidCatalogue.defaultsFor(maker))
            .also { it.once(AndroidCatalogue.onceFor(maker)) }
        val answers = DiskCache(File(cacheDir, Profiles.answersFolder(id)))
        // at most about 8 MB of answers in memory; one over 200 000 letters (a show's full details) only on disk
        val inMemory = MemoryCache(limit = 400, maxChars = 4_000_000, maxBody = 200_000).also { answersInMemory = it }
        web = Web(UrlHttp(), LayeredCache(inMemory, answers))
        // answers gone stale over a week ago go, and the whole stays under 40 MB
        thread(name = "tidy", isDaemon = true) { runCatching { answers.tidy(System.currentTimeMillis(), 7L * 24 * 3_600_000, 40L * 1024 * 1024) } }
    }
}

private const val CRASH_NEW = "crash-new.txt"
private const val CRASH_KEPT = "crash-last.txt"
private const val TROUBLE = "trouble-last.txt"

/**
 * The settings in SharedPreferences, as text (the Kodi add-on's ids and values, so a backup reads the same on
 * both). Only values changed from their default are kept.
 */
class PrefsBackend(context: Context, file: String = Profiles.settingsFile(Profiles.MAIN)) : SettingsBackend {
    private val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    override fun readAll(): Map<String, String> = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    override fun write(id: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(id) else putString(id, value) }.apply()
    }
}
