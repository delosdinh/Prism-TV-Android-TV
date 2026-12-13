package com.prismtv.tv.profiles

import android.content.Context
import com.prismtv.core.profiles.ProfileBook
import com.prismtv.core.profiles.ProfileShelf
import com.prismtv.core.profiles.Profiles
import com.prismtv.tv.PrismTvApp
import java.io.File

/** The list of profiles and the one in use, in the box's own preferences file (in no profile, in no backup). */
class PrefsShelf(context: Context) : ProfileShelf {
    private val prefs = context.getSharedPreferences("prismtv_profiles", Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun set(key: String, value: String?) {
        // written at once: the switch that follows opens the activity again and reads it
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.commit()
    }
}

/**
 * The box's profiles: each has its own settings file ([Profiles.settingsFile]) and its own folder of answers from the
 * web ([Profiles.answersFolder]). A switch gives the app the profile's settings and answers, then [restart] opens the
 * page again on them (the film and the music of the profile before stop, as Kodi's own switch closes everything).
 */
class AndroidProfiles(private val app: PrismTvApp, private val restart: () -> Unit) : ProfileHost {
    override val book: ProfileBook get() = app.profiles

    override fun switchTo(id: String) {
        if (id == book.activeId) return
        app.useProfile(id)
        restart()
    }

    override fun seed(id: String, values: Map<String, String>) {
        if (id == Profiles.MAIN) return
        val prefs = app.getSharedPreferences(Profiles.settingsFile(id), Context.MODE_PRIVATE)
        prefs.edit().apply { values.forEach { (k, v) -> putString(k, v) } }.commit()
    }

    override fun forget(id: String) {
        if (id == Profiles.MAIN || id == book.activeId) return
        app.deleteSharedPreferences(Profiles.settingsFile(id))
        File(app.cacheDir, Profiles.answersFolder(id)).deleteRecursively()
    }
}
