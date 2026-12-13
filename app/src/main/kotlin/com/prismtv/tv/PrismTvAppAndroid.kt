package com.prismtv.tv

import android.app.Application
import android.content.Context
import com.prismtv.core.net.DiskCache
import com.prismtv.core.net.LayeredCache
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.UrlHttp
import com.prismtv.core.profiles.ProfileBook
import com.prismtv.core.profiles.Profiles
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
        profiles = ProfileBook(com.prismtv.tv.profiles.PrefsShelf(this))
        load(profiles.activeId)
        pictures = WebPictures(this)
        sounds.hashCode()  // loaded now, so the first move is heard
    }

    /** Profile [id] is the one in use from now: its settings and answers (the page then opens again on them). */
    fun useProfile(id: String) {
        profiles.use(id)
        load(profiles.activeId)
    }

    private fun load(id: String) {
        store = SettingsStore(PrefsBackend(this, Profiles.settingsFile(id)))
        val answers = DiskCache(File(cacheDir, Profiles.answersFolder(id)))
        web = Web(UrlHttp(), LayeredCache(MemoryCache(), answers))
        // answers gone stale over a week ago go, and the whole stays under 40 MB
        thread(name = "tidy", isDaemon = true) { runCatching { answers.tidy(System.currentTimeMillis(), 7L * 24 * 3_600_000, 40L * 1024 * 1024) } }
    }
}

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
