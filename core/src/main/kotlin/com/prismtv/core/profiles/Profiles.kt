package com.prismtv.core.profiles

import com.prismtv.core.looks.DesignChoice
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Row
import com.prismtv.core.settings.SubMenuItem

/**
 * A person watching (the add-on's profiles are Kodi's: each has its own folder for Prism TV, so its own sign-ins,
 * history and settings; here each has its own settings file and its own copy of the web's answers). [avatar] is
 * "preset:<n>" (one of [Profiles.PRESETS], the launcher's Prism avatars) or empty for the plain picture.
 */
data class Profile(val id: String, val name: String, val avatar: String = "") {
    /** The name to show: the first profile is "Main" until it is given one. */
    val shownName: String get() = name.ifBlank { if (id == Profiles.MAIN) "Main" else "Profile" }
}

/** One of the launcher's Prism avatars: a symbol (Material Symbols' name) on a gradient from [top] to [bottom]. */
data class AvatarPreset(val name: String, val symbol: String, val top: Int, val bottom: Int)

/** Where the list of profiles and the one in use are kept: the box's, in no profile and no backup. */
interface ProfileShelf {
    operator fun get(key: String): String?
    operator fun set(key: String, value: String?)
}

class MemoryShelf(initial: Map<String, String> = emptyMap()) : ProfileShelf {
    private val values = initial.toMutableMap()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

object Profiles {
    /** The profile everyone starts with (its settings are the ones kept before profiles came; the launcher's too). */
    const val MAIN = "main"

    /** The longest name kept. */
    const val NAME_MAX = 24

    /** The launcher's Prism avatars, in its order (ui/components/Primitives.kt AvatarPresets). */
    val PRESETS = listOf(
        AvatarPreset("Classic", "person", 0xFFB340, 0xFF5E62),
        AvatarPreset("Prism", "diamond", 0x8E8BFF, 0x4B48D6),
        AvatarPreset("Smile", "emoji_emotions", 0xFFD60A, 0xFF9F0A),
        AvatarPreset("Pet", "pets", 0x64D2FF, 0x0A84FF),
        AvatarPreset("Gamer", "sports_esports", 0x4CD964, 0x1E9E48),
        AvatarPreset("Music", "music_note", 0xFF6482, 0xD62C5A),
        AvatarPreset("Cinema", "movie", 0xBF5AF2, 0x7D2AD1),
        AvatarPreset("Rocket", "rocket_launch", 0x5E5CE6, 0x26248F),
        AvatarPreset("Flower", "local_florist", 0xFF9FD2, 0xE0569B),
        AvatarPreset("Star", "star", 0xFFC94D, 0xE08A00),
        AvatarPreset("Coffee", "local_cafe", 0xC69C6D, 0x7A5230),
        AvatarPreset("Bolt", "bolt", 0x9C9CA3, 0x3A3A40),
    )

    /** The preset an avatar names, or null for the plain picture (or a photo, which the app does not have). */
    fun preset(avatar: String): AvatarPreset? =
        avatar.removePrefix("preset:").takeIf { avatar.startsWith("preset:") }?.toIntOrNull()?.let { PRESETS.getOrNull(it) }

    /** The settings file of profile [id] (the first profile keeps the file used before profiles came). */
    fun settingsFile(id: String): String = if (id == MAIN) "prismtv_settings" else "prismtv_settings_" + safe(id)

    /** The folder of profile [id]'s answers from the web (sign-ins make some answers its own). */
    fun answersFolder(id: String): String = if (id == MAIN) "answers" else "answers-" + safe(id)

    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "x" }

    /** A new profile's id, as the launcher makes them. */
    fun newId(nowMs: Long): String = "p" + nowMs.toString(36)

    /** A typed name made fit to keep: one line, trimmed, at most [NAME_MAX] letters. */
    fun cleanName(typed: String): String = typed.replace(Regex("\\s+"), " ").trim().take(NAME_MAX).trim()

    /** The first avatar no profile has yet (the launcher's way), else the next in turn. */
    fun nextAvatar(list: List<Profile>): String {
        val used = list.map { it.avatar }.toSet()
        val i = PRESETS.indices.firstOrNull { "preset:$it" !in used } ?: (list.size % PRESETS.size)
        return "preset:$i"
    }

    /** One line a profile: id, name, avatar, tab between (the launcher's first three fields, in its order). */
    fun encode(list: List<Profile>): String = list.joinToString("\n") { p ->
        listOf(p.id, p.name, p.avatar).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    }

    fun decode(raw: String?): List<Profile> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        return raw.split('\n').mapNotNull { line ->
            val f = line.split('\t')
            val id = f[0].trim()
            if (id.isEmpty() || !seen.add(id)) null else Profile(id, f.getOrNull(1).orEmpty(), f.getOrNull(2).orEmpty())
        }
    }

    /**
     * The settings a new profile starts with from the one in use: the box's look and playback (Appearance, Playback,
     * the design choices, the text size) and the phone app's key, so the box keeps one address. Its sign-ins, keys,
     * Home rows, sources and history start empty, as a new Kodi profile's.
     */
    val CARRIED: Set<String> by lazy {
        val ids = HashSet<String>()
        AndroidCatalogue.tabs.filter { it.name == "Appearance" || it.name == "Playback" }.forEach { tab ->
            tab.groups.forEach { g ->
                g.rows.forEach { row ->
                    when (row) {
                        is Row.Stored -> ids += row.id
                        is Row.SwitchMenu -> AndroidCatalogue.switchMenus[row.menu]?.switches?.forEach { ids += it.id }
                        is Row.SubMenu -> AndroidCatalogue.subMenus[row.menu]?.items?.forEach {
                            when (it) {
                                is SubMenuItem.Pick -> ids += it.id
                                is SubMenuItem.Switch -> ids += it.id
                                is SubMenuItem.Action -> Unit
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
        ids += DesignChoice.entries.map { it.id }
        ids += AndroidCatalogue.TEXT_SIZE.id
        ids += listOf("phone_key", "phone_app", AndroidCatalogue.VERSION_SEEN, AndroidCatalogue.UPDATE_AUTO, AndroidCatalogue.UPDATE_PREVIEWS, AndroidCatalogue.UPDATE_SKIPPED)
        // never a sign-in, a key or a connection's status, whatever tab it sits on
        ids.filterNot { it.startsWith("status_") || personal(it) }.toSet()
    }

    private fun personal(id: String) =
        id.endsWith("_token") || id.endsWith("_login") || id.endsWith("_client_id") || (id.endsWith("_key") && id != "phone_key")

    /** What a new profile is given from the stored settings of the one in use. */
    fun startWith(stored: Map<String, String>): Map<String, String> = stored.filterKeys { it in CARRIED }
}

/**
 * The profiles on this box and the one in use, kept on [shelf]. With none kept there is one: [Profiles.MAIN], with the
 * plain picture. The first profile cannot be removed (Kodi's master profile), nor the one in use.
 */
class ProfileBook(private val shelf: ProfileShelf, private val clockMs: () -> Long = System::currentTimeMillis) {
    val all: List<Profile>
        get() = Profiles.decode(shelf[LIST]).let { list ->
            if (list.none { it.id == Profiles.MAIN }) listOf(Profile(Profiles.MAIN, "")) + list else list
        }

    val activeId: String
        get() = shelf[ACTIVE]?.takeIf { id -> all.any { it.id == id } } ?: Profiles.MAIN

    val active: Profile get() = all.first { it.id == activeId }

    /** More than one: Prism TV may ask who is watching, and shows the profile's picture. */
    val many: Boolean get() = all.size > 1

    fun use(id: String) {
        if (all.any { it.id == id }) shelf[ACTIVE] = id
    }

    /** A new profile named [typed] with the next free avatar; null when the name is empty. */
    fun add(typed: String): Profile? {
        val name = Profiles.cleanName(typed).ifEmpty { return null }
        val list = all
        var id = Profiles.newId(clockMs())
        while (list.any { it.id == id }) id += "x"
        val p = Profile(id, name, Profiles.nextAvatar(list))
        save(list + p)
        return p
    }

    fun rename(id: String, typed: String): Boolean {
        val name = Profiles.cleanName(typed).ifEmpty { return false }
        return change(id) { it.copy(name = name) }
    }

    fun setAvatar(id: String, avatar: String): Boolean = change(id) { it.copy(avatar = avatar) }

    fun canRemove(id: String): Boolean = id != Profiles.MAIN && id != activeId && all.any { it.id == id }

    fun remove(id: String): Boolean {
        if (!canRemove(id)) return false
        save(all.filter { it.id != id })
        return true
    }

    private fun change(id: String, f: (Profile) -> Profile): Boolean {
        val list = all
        if (list.none { it.id == id }) return false
        save(list.map { if (it.id == id) f(it) else it })
        return true
    }

    private fun save(list: List<Profile>) {
        shelf[LIST] = Profiles.encode(list)
    }

    companion object {
        const val LIST = "profiles"
        const val ACTIVE = "active"
    }
}
