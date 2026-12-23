package com.prismtv.tv.profiles

import com.prismtv.core.profiles.Limits
import com.prismtv.core.profiles.Restrictions
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.menu.PopMenuModel
import com.prismtv.tv.menu.PopRow

/**
 * This profile's restrictions (the add-on's kids.py): set up with a PIN, up to which age rating titles show, and what
 * else the profile hides. While they are on, leaving the profile, changing them and opening any settings ask for the
 * PIN; a right PIN keeps the settings open for ten minutes. Kept in the profile's own settings ([Restrictions.ID]),
 * in the add-on's shape, so a PIN set in Kodi works here. The PIN itself is kept nowhere and never logged.
 */
class ProfileLock(
    private val store: SettingsStore,
    private val pop: PopMenuModel,
    private val type: (TextAsk) -> Unit,
    private val say: (String) -> Unit,
    private val clockMs: () -> Long,
    /** The restrictions changed: Home's rows load again (the kept rows hold every card; they are sifted as listed). */
    private val changed: () -> Unit,
) {
    private var readText: String? = null
    private var read = Limits()

    val limits: Limits
        get() {
            val text = store[Restrictions.ID]
            if (text != readText) {
                readText = text
                read = Restrictions.read(text)
            }
            return read
        }

    private var openUntil = 0L

    /** A right PIN was given less than ten minutes ago (or restrictions are off). */
    val unlocked: Boolean get() = !limits.active || clockMs() < openUntil

    /** [run] at once while restrictions are off or the settings are open; else once the PIN is given. */
    fun unlockThen(heading: String = "PIN to open settings", run: () -> Unit) {
        if (unlocked) return run()
        pinThen(heading) {
            openUntil = clockMs() + Restrictions.UNLOCK_S * 1000L
            run()
        }
    }

    /** The PIN, asked once whatever (one try): [run] when it is right; a wrong one says so. */
    fun pinThen(heading: String = "Profile PIN", run: () -> Unit) {
        pop.close()
        type(TextAsk(heading, hint = "Digits only", secret = true) { typed ->
            if (Restrictions.check(limits, typed.trim())) run() else say("Wrong PIN")
        })
    }

    /** A hub or page may open in this profile; when it may not, it says why. */
    fun page(hub: String): Boolean {
        val l = limits
        if (!l.hubHidden(hub)) return true
        val what = Restrictions.HIDES.firstOrNull { (k, _, _) -> l.hide[k] == true && hub in Restrictions.HUBS[k].orEmpty() }
        say(if (what != null) "${what.second.substringBefore(" (")} is off in this profile" else "Not in this profile")
        return false
    }

    /** The profile menu's row: what it says and its note. */
    val menuWords: Pair<String, String>
        get() {
            val l = limits
            if (!l.isSet) return "Restrict this profile…" to ""
            val age = Restrictions.AGES.firstOrNull { it.first == l.maxAge }?.second?.substringBefore(":").orEmpty()
            return "Restrictions: ${if (l.active) "on" else "off"}…" to (if (l.active && l.maxAge != null) "$age · " else "") + "Asks for the PIN"
        }

    /** The profile menu's row pressed: set it up the first time, else the PIN and the restrictions' own menu. */
    fun openMenu() = if (limits.isSet) settings() else setup()

    /** The first time: what it does, a PIN (twice), up to which rating, what else it hides. */
    fun setup() {
        pop.show(
            listOf(
                PopRow("Set it up", "check_circle") {
                    newPin { pin ->
                        chooseAge(1) { age ->
                            chooseHides(Restrictions.startHides) { hide ->
                                save(Restrictions.withPin(Limits(on = true, hide = hide, maxAge = age), pin))
                                pop.show(
                                    listOf(PopRow("Done", "check_circle") { pop.close() }),
                                    heading = "Restrict this profile",
                                    note = "Done: this profile is restricted from now on. Keep the PIN: without it the profile cannot be left or changed.",
                                )
                            }
                        }
                    }
                },
                PopRow("Not now", "do_not_disturb_on") { pop.close() },
            ),
            heading = "Restrict this profile",
            note = "You choose up to which age rating titles show in this profile, and what else it hides. Leaving the profile, changing this, and opening any settings ask for a PIN.",
        )
    }

    /** This profile's restrictions, the PIN first, always. */
    fun settings() {
        pinThen {
            val l = limits
            pop.show(
                listOf(
                    PopRow("Age rating…", "star") {
                        chooseAge(Restrictions.AGES.indexOfFirst { it.first == l.maxAge }.coerceAtLeast(0)) { age -> save(limits.copy(maxAge = age)) }
                    },
                    PopRow("What else it hides…", "visibility_off") { chooseHides(l.hide) { hide -> save(limits.copy(hide = hide)) } },
                    PopRow("Change the PIN…", "vpn_key") {
                        newPin { pin ->
                            save(Restrictions.withPin(limits, pin), quiet = true)
                            say("The PIN is changed")
                        }
                    },
                    PopRow(if (l.on) "Turn restrictions off" else "Turn restrictions on", if (l.on) "do_not_disturb_on" else "check_circle") {
                        pop.close()
                        openUntil = 0L
                        save(limits.copy(on = !l.on))
                        say(if (l.on) "Restrictions are off" else "Restrictions are on")
                    },
                    PopRow("Remove the restrictions and the PIN", "delete", red = true) {
                        pop.show(
                            listOf(
                                PopRow("Remove them", "delete", red = true) {
                                    pop.close()
                                    openUntil = 0L
                                    save(Limits())
                                    say("Restrictions removed")
                                },
                                PopRow("Keep them", "check_circle") { pop.close() },
                            ),
                            heading = "Remove this profile’s restrictions and its PIN?",
                        )
                    },
                ),
                heading = "Restrictions",
            )
        }
    }

    private fun newPin(done: (String) -> Unit) {
        pop.close()
        type(TextAsk("Choose a PIN for this profile (4 digits or more)", secret = true) { first ->
            val pin = first.trim()
            if (!Restrictions.goodPin(pin)) {
                say("The PIN needs at least 4 digits, and digits only")
                return@TextAsk
            }
            type(TextAsk("The same PIN once more", secret = true) { again ->
                if (again.trim() != pin) say("The two PINs were not the same") else done(pin)
            })
        })
    }

    private fun chooseAge(at: Int, done: (Int?) -> Unit) {
        pop.show(
            Restrictions.AGES.map { (age, words) -> PopRow(words, if (age == null) "movie" else "star") { pop.close(); done(age) } },
            heading = "Titles shown in this profile",
            at = at,
            wide = true,
        )
    }

    /** The list of switches (Kodi's multiselect): OK ticks or unticks; Done keeps them. */
    private fun chooseHides(now: Map<String, Boolean>, at: Int = 0, done: (Map<String, Boolean>) -> Unit) {
        val rows = Restrictions.HIDES.mapIndexed { i, (key, words, _) ->
            PopRow(words, if (now[key] == true) "check_circle" else "radio_button_unchecked") {
                chooseHides(now + (key to (now[key] != true)), i, done)
            }
        } + PopRow("Done", "done_all") { pop.close(); done(now) }
        pop.show(rows, heading = "Also hidden in this profile", at = at, wide = true)
    }

    private fun save(l: Limits, quiet: Boolean = false) {
        store[Restrictions.ID] = Restrictions.write(l)
        if (!quiet) changed()
    }
}
