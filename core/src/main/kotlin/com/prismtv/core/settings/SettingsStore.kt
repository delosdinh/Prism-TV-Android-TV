package com.prismtv.core.settings

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.sources.SourceFilters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Where the settings are kept (SharedPreferences on the box, a map in tests). Values are text, as Kodi keeps them. */
interface SettingsBackend {
    fun readAll(): Map<String, String>
    fun write(id: String, value: String?)
}

class MemoryBackend(initial: Map<String, String> = emptyMap()) : SettingsBackend {
    private val values = initial.toMutableMap()
    override fun readAll(): Map<String, String> = values.toMap()
    override fun write(id: String, value: String?) {
        if (value == null) values.remove(id) else values[id] = value
    }
}

/**
 * One typed store for every setting, with the Kodi add-on's ids and defaults ([AndroidCatalogue.defaults]). Only
 * values changed from their default are stored. [values] changes whenever a setting does.
 */
class SettingsStore(
    private val backend: SettingsBackend,
    private val defaults: Map<String, String> = AndroidCatalogue.defaults,
) {
    private val state = MutableStateFlow(backend.readAll())

    init {
        tidy()
    }

    /**
     * Mends what older versions stored wrongly; run when a store opens (each profile's) and after a backup is put
     * back. Up to 305 Home layout's choice was kept under Edit Home's rows key ([HomeLayout.ID]): a choice found
     * there (not the rows' JSON) moves to [AndroidCatalogue.HOME_LAYOUT], and the rows key goes back to the defaults
     * (the rows it held were overwritten then). Hide Dolby Vision sources › Without HDR10 moves to its switch in Hide
     * sources by format. An older Home layout is brought up to date once ([HomeLayout.migrate]: Discover's Top 10 rows
     * as they were set up become normal rows; Watch Now gains Channels Watched Lately).
     */
    fun tidy() {
        // Hide Dolby Vision sources › Without HDR10 became Hide sources by format › profile 5 (27 Dec 2026)
        if (state.value[SourceFilters.HIDE_DV] == SourceFilters.DV_ALONE) {
            set(SourceFilters.HIDE_DV5, "true")
            set(SourceFilters.HIDE_DV, "false")
        }
        val old = state.value[HomeLayout.ID] ?: return
        // Discover's rows are normal rows now (27 Dec 2026): a layout set up before changes once (the layout it gives
        // back carries the new version, so a Top 10 made after this stays)
        if (old.trimStart().startsWith("{")) HomeLayout.migrate(old)?.let { set(HomeLayout.ID, it) }
        if (old.trimStart().startsWith("{")) return
        if (old == AndroidCatalogue.HOME_MORE_ROWS && AndroidCatalogue.HOME_LAYOUT !in state.value) set(AndroidCatalogue.HOME_LAYOUT, old)
        backend.write(HomeLayout.ID, null)
        state.update { it - HomeLayout.ID }
    }

    /** The stored values (not the defaults). */
    val values: StateFlow<Map<String, String>> = state.asStateFlow()

    fun default(id: String): String = defaults[id] ?: ""

    /** The setting's stored value, or its default. */
    operator fun get(id: String): String = state.value[id] ?: default(id)

    /** A reader over a given snapshot of [values], for code that resolves many settings at once. */
    fun reader(snapshot: Map<String, String> = state.value): (String) -> String = { id -> snapshot[id] ?: default(id) }

    fun bool(id: String): Boolean = get(id) == "true"

    fun int(id: String): Int = get(id).toIntOrNull() ?: default(id).toIntOrNull() ?: 0

    operator fun set(id: String, value: String) {
        val stored = if (value == default(id)) null else value
        if (state.value[id] == stored) return
        backend.write(id, stored)
        state.update { if (stored == null) it - id else it + (id to stored) }
    }

    fun set(id: String, value: Boolean) = set(id, value.toString())

    fun set(id: String, value: Int) = set(id, value.toString())

    /** Puts a setting back to its default. */
    fun reset(id: String) = set(id, default(id))

    /**
     * Makes each change of [changes] that this store hasn't made yet and remembers it under its key, so it is made
     * once in each profile and can be undone by hand afterwards ([AndroidCatalogue.onceFor]).
     */
    fun once(changes: List<Once>) = changes.forEach { c ->
        if (c.key in state.value) return@forEach
        set(c.id, c.value)
        set(c.key, Once.DONE)
    }

    /**
     * Settings › Appearance › Settings background keeps the older two settings in step, as the add-on's
     * prismtv/merged.py does, so a backup read by Kodi means the same thing.
     */
    fun setSettingsBackground(stored: String) {
        set("settings_bg", stored)
        if (stored == "plain") {
            set("glass_blur", false)
        } else {
            set("glass_blur", true)
            set("blur_level", stored)
        }
    }
}

/** A one-time change: setting [id] to [value], remembered as made under [key] (a stored value with no default). */
data class Once(val key: String, val id: String, val value: String) {
    companion object {
        const val DONE = "done"
    }
}
