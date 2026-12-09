package com.prismtv.tv

import android.app.Application
import android.content.Context
import com.prismtv.core.settings.SettingsBackend
import com.prismtv.core.settings.SettingsStore

/** Prism TV's process: the settings and the screens' models live here, for as long as the app does. */
class PrismTvApp : Application() {
    lateinit var store: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        store = SettingsStore(PrefsBackend(this))
    }
}

/**
 * The settings in SharedPreferences, as text (the Kodi add-on's ids and values, so a backup reads the same on
 * both). Only values changed from their default are kept.
 */
class PrefsBackend(context: Context) : SettingsBackend {
    private val prefs = context.getSharedPreferences("prismtv_settings", Context.MODE_PRIVATE)

    override fun readAll(): Map<String, String> = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    override fun write(id: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(id) else putString(id, value) }.apply()
    }
}
