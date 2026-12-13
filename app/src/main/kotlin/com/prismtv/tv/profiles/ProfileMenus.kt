package com.prismtv.tv.profiles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.profiles.Profile
import com.prismtv.core.profiles.Profiles
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.menu.PopMenuModel
import com.prismtv.tv.menu.PopRow

/**
 * Who is watching (the add-on's actions.profiles, with Kodi's own Profiles page brought into Prism TV): the profiles
 * with their pictures, the one in use marked Current, then Add a profile and Change profiles (a name, a picture, or
 * removing one). Picking another profile opens Prism TV again as that profile, with its own sign-ins, history, Home
 * rows and settings. [askAtStart] is the add-on's question once Home is up after a start (setting profile_ask).
 */
class ProfileMenus(
    private val host: ProfileHost,
    private val store: SettingsStore,
    private val pop: PopMenuModel,
    private val type: (TextAsk) -> Unit,
    private val say: (String) -> Unit,
    /** This profile's restrictions: leaving it, adding or changing profiles ask for its PIN while they are on. */
    private val lock: ProfileLock? = null,
    /** The profiles of the Nuvio account signed in here (which one this profile syncs with). */
    private val nuvio: NuvioProfiles? = null,
) {
    /** The Nuvio account's profiles, for the row "Nuvio profile" (the add-on's _nuvio_profile). */
    interface NuvioProfiles {
        /** The account's profiles as last read: (index, name); empty when not read yet or not signed in. */
        val known: List<Pair<Int, String>>

        /** The one this profile syncs with. */
        val current: Int

        /** Read them again in the background (signed in only; not more than every few minutes). */
        fun look()

        /** This profile syncs with [index] from now: what was read from the other one is read again. */
        fun choose(index: Int)
    }

    /** Changes whenever a profile does (a name, a picture, one added or removed), for what draws them. */
    var version by mutableIntStateOf(0)
        private set

    /** The profile in use. */
    val active: Profile
        get() {
            version
            return host.book.active
        }

    /** The picture of the profile in use ("preset:<n>", or empty for the plain one). */
    val avatar: String get() = active.avatar

    private var asked = false

    /** Once Home is up after a start: with more than one profile (and Ask who's watching on), who is watching? */
    fun askAtStart(): Boolean {
        if (asked) return false
        asked = true
        if (!host.book.many || !store.bool(ASK)) return false
        open(ask = true)
        return true
    }

    /** The Control Centre's profile picture, and Settings › Accounts › Profiles. */
    fun open(ask: Boolean = false) {
        val book = host.book
        val list = book.all
        // (the add-on: "restricted profiles should get a lock too when trying to switch profile") the way out of a
        // restricted profile asks for its PIN, and the row says so before it is pressed
        val limited = lock?.limits?.active == true
        val rows = list.map { p ->
            val note = when {
                p.id == book.activeId -> "Current"
                limited -> "Asks for this profile’s PIN"
                else -> ""
            }
            PopRow(p.shownName, note = note, avatar = p.avatar) { switchTo(p) }
        }.toMutableList()
        if (!ask) {
            nuvio?.let { n ->
                n.look()
                val known = n.known
                if (known.size > 1) {
                    val name = known.firstOrNull { it.first == n.current }?.second.orEmpty().ifEmpty { "Profile ${n.current}" }
                    rows += PopRow("Nuvio profile: $name…", "sync", note = "Your Nuvio account’s") { guarded { nuvioProfile(n) } }
                }
            }
            lock?.let { l ->
                val (words, note) = l.menuWords
                rows += PopRow(words, "visibility_off", note = note) { l.openMenu() }
            }
            rows += PopRow("Add a profile…", "person_add") { guarded { add() } }
            rows += PopRow("Change profiles…", "manage_accounts") { guarded { change() } }
        }
        pop.show(rows, heading = if (ask) "Who’s watching?" else "Profile", at = list.indexOfFirst { it.id == book.activeId }.coerceAtLeast(0), wide = true)
    }

    /** [run] at once, or after this profile's PIN while it is restricted. */
    private fun guarded(heading: String = "Profile PIN", run: () -> Unit) {
        val l = lock
        if (l != null && l.limits.active) l.pinThen(heading, run) else run()
    }

    private fun switchTo(p: Profile) {
        pop.close()
        if (p.id == host.book.activeId) return
        guarded("PIN to leave this profile") { switchNow(p) }
    }

    private fun switchNow(p: Profile) {
        say("Switching to ${p.shownName}…")
        host.switchTo(p.id)
        version++
    }

    /** Which profile of the Nuvio account this one syncs with (kept with this profile's settings). */
    private fun nuvioProfile(n: NuvioProfiles) {
        val known = n.known
        pop.show(
            known.map { (index, name) ->
                PopRow(name.ifEmpty { "Profile $index" }, note = if (index == n.current) "Current" else "") {
                    pop.close()
                    if (index != n.current) n.choose(index)
                }
            },
            heading = "Nuvio profile",
            at = known.indexOfFirst { it.first == n.current }.coerceAtLeast(0),
            wide = true,
        )
    }

    /** A new profile: its name, then it starts with this profile's look and playback, and nothing else. */
    fun add() {
        pop.close()
        type(TextAsk("New profile’s name", hint = "Each profile has its own sign-ins, history and Home rows") { typed ->
            val p = host.book.add(typed)
            if (p == null) {
                say("A profile needs a name")
                return@TextAsk
            }
            host.seed(p.id, Profiles.startWith(store.values.value))
            version++
            val now = host.book.active.shownName
            pop.show(
                listOf(
                    PopRow("Switch to ${p.shownName}", avatar = p.avatar) { pop.close(); switchNow(p) },
                    PopRow("Stay as $now", "check_circle") { pop.close() },
                ),
                heading = "${p.shownName} is ready",
                note = "It starts with this profile’s look and playback settings. Its sign-ins, history, Home rows and sources are its own: sign in there under Settings › Accounts.",
            )
        })
    }

    /** Change profiles: pick one, then its name, its picture, or removing it. */
    fun change() {
        val book = host.book
        val list = book.all
        pop.show(
            list.map { p -> PopRow(p.shownName, note = if (p.id == book.activeId) "Current" else "", avatar = p.avatar) { changeOne(p.id) } },
            heading = "Change profiles",
            at = list.indexOfFirst { it.id == book.activeId }.coerceAtLeast(0),
            wide = true,
        )
    }

    private fun changeOne(id: String) {
        val book = host.book
        val p = book.all.firstOrNull { it.id == id } ?: return change()
        val rows = mutableListOf(
            PopRow("Rename…", "edit") { rename(p) },
            PopRow("Picture…", "face") { pictures(p) },
        )
        if (book.canRemove(p.id)) rows += PopRow("Remove ${p.shownName}…", "delete", red = true) { askRemove(p) }
        pop.show(rows, heading = p.shownName)
    }

    private fun rename(p: Profile) {
        pop.close()
        type(TextAsk("Profile name", text = p.name) { typed ->
            if (host.book.rename(p.id, typed)) {
                version++
                say("Now called ${Profiles.cleanName(typed)}")
            } else say("A profile needs a name")
        })
    }

    /** The picture list of profile [id] (debug builds' pictures of it). */
    fun pictures(id: String) {
        host.book.all.firstOrNull { it.id == id }?.let { pictures(it) }
    }

    /**
     * Debug builds (CI's pictures): two made-up profiles beside the first, Alex (Cinema) and Kids (Smile), when the
     * box has only the one, and the first given the Pet. Their settings start as a new profile's.
     */
    fun addSamples(): List<Profile> {
        val book = host.book
        if (!book.many) {
            if (book.active.avatar.isEmpty()) book.setAvatar(book.activeId, "preset:3")
            listOf("Alex" to "preset:6", "Kids" to "preset:2").forEach { (name, avatar) ->
                book.add(name)?.let { p ->
                    book.setAvatar(p.id, avatar)
                    host.seed(p.id, Profiles.startWith(store.values.value))
                }
            }
            version++
        }
        return book.all
    }

    /** The launcher's Prism avatars (the same twelve), or the plain picture. */
    private fun pictures(p: Profile) {
        val choices = listOf("" to "Plain picture") + Profiles.PRESETS.mapIndexed { i, a -> "preset:$i" to a.name }
        pop.show(
            choices.map { (avatar, name) ->
                PopRow(name, note = if (avatar == p.avatar) "Current" else "", avatar = avatar) {
                    host.book.setAvatar(p.id, avatar)
                    version++
                    pop.close()
                }
            },
            heading = "Picture for ${p.shownName}",
            at = choices.indexOfFirst { it.first == p.avatar }.coerceAtLeast(0),
            wide = true,
        )
    }

    private fun askRemove(p: Profile) {
        pop.show(
            listOf(
                PopRow("Remove ${p.shownName}", "delete", red = true) {
                    pop.close()
                    host.forget(p.id)
                    if (host.book.remove(p.id)) {
                        version++
                        say("${p.shownName} removed")
                    }
                },
                PopRow("Keep it", "check_circle") { changeOne(p.id) },
            ),
            heading = "Remove ${p.shownName}?",
            note = "Its sign-ins, history, Home rows and settings on this box go with it. Accounts themselves stay as they are.",
        )
    }

    companion object {
        const val ASK = "profile_ask"
    }
}
