package com.prismtv.tv.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.keyboard.TextAsk

/** A card on the Accounts page: the service, what it is for, whether it keeps watch history, its letter tile. */
data class Service(val id: String, val name: String, val role: String, val tracker: Boolean, val letter: String, val colour: Long)

/** One of a card's actions (its pop-up menu). */
data class CardAction(val label: String, val run: () -> Unit)

/**
 * The Accounts page, as the Kodi add-on's (accounts.py, gen_accounts.py): the Sync row and All Accounts over twelve
 * cards, four to a row, each with its tile, its name, whether it is set up and what it is for; a tick on those set up.
 * OK on a card opens its actions. Every account and key belongs to the profile in use (Trung, 9 Dec 2026: "each
 * profile within prism tv get their own keys and accounts"); until profiles come, the one profile's.
 *
 * Build step 2: the keys (TMDb, Fanart.tv, OMDb, MDBList) are typed here; signing in to the others, the Sync page and
 * All Accounts come with the sync step, and their cards say so.
 */
class AccountsModel(
    private val store: SettingsStore,
    private val motion: FocusMotion,
    private val say: (String) -> Unit,
    private val type: (TextAsk) -> Unit,
    /** Asks TMDb whether the key works (off the main thread), then calls back with the answer. */
    private val checkTmdb: ((TmdbTrouble?) -> Unit) -> Unit,
    private val close: () -> Unit,
) {
    /** -2: the Sync row, -1: All Accounts, 0..11: a card. */
    var at by mutableIntStateOf(0)
        private set

    /** The focused card's actions, while its menu is open. */
    var menu by mutableStateOf<List<CardAction>?>(null)
        private set
    var menuAt by mutableIntStateOf(0)
        private set
    var menuTitle by mutableStateOf("")
        private set

    /** Bumped when a key changes, so the page reads the store again. */
    var changes by mutableIntStateOf(0)
        private set

    fun open() {
        at = 0
        menu = null
    }

    private fun has(id: String) = store[id].isNotBlank()

    /** Whether the service is set up, and its card's line (accounts.connected). */
    fun state(s: Service): Pair<Boolean, String> {
        @Suppress("UNUSED_EXPRESSION") changes
        return when (s.id) {
            "tmdb" -> if (has(AndroidCatalogue.TMDB_TOKEN) || has(AndroidCatalogue.TMDB_KEY)) true to "Key set" else false to "No key yet"
            "fanart", "omdb" -> if (has("${s.id}_api_key")) true to "Key set" else false to "No key (optional)"
            "mdblist" -> if (has("mdblist_api_key")) true to "Key set" else false to "No key yet"
            "addons" -> store["addon_links"].split(' ', '\n').count { it.isNotBlank() }.let { n ->
                if (n > 0) true to "$n add-on${if (n == 1) "" else "s"}" else false to "None yet"
            }
            else -> false to "Not signed in"
        }
    }

    /** The Sync row's line: where Continue Watching comes from. */
    val syncLine: String get() = "Main source: none yet"

    fun onKey(k: Nav): Boolean {
        menu?.let { return onMenu(k, it) }
        when (k) {
            Nav.UP -> when {
                at >= COLS -> move(at - COLS, 0f, -1f)
                at >= 0 -> move(if (at == COLS - 1) ALL else SYNC, 0f, -1f)
                else -> motion.bumped(0f, -1f)
            }
            Nav.DOWN -> when {
                at == SYNC -> move(0, 0f, 1f)
                at == ALL -> move(COLS - 1, 0f, 1f)
                at + COLS < SERVICES.size -> move(at + COLS, 0f, 1f)
                else -> motion.bumped(0f, 1f)
            }
            Nav.LEFT -> when {
                at == ALL -> move(SYNC, -1f, 0f)
                at > 0 && at % COLS != 0 -> move(at - 1, -1f, 0f)
                else -> motion.bumped(-1f, 0f)
            }
            Nav.RIGHT -> when {
                at == SYNC -> move(ALL, 1f, 0f)
                at >= 0 && at % COLS != COLS - 1 && at + 1 < SERVICES.size -> move(at + 1, 1f, 0f)
                else -> motion.bumped(1f, 0f)
            }
            Nav.OK -> activate()
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    private fun move(to: Int, dx: Float, dy: Float) {
        at = to
        motion.moved(dx, dy)
    }

    private fun onMenu(k: Nav, items: List<CardAction>): Boolean {
        when (k) {
            Nav.UP -> if (menuAt > 0) {
                menuAt--
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (menuAt < items.size - 1) {
                menuAt++
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> {
                menu = null
                items.getOrNull(menuAt)?.run?.invoke()
            }
            Nav.BACK -> menu = null
            else -> Unit
        }
        return true
    }

    private fun activate() {
        when (at) {
            SYNC -> say("The Sync page comes with the sign-ins (Trakt, Simkl, Stremio, Nuvio, MDBList).")
            ALL -> say("Checking every account comes with the sign-ins.")
            else -> {
                val s = SERVICES[at]
                val actions = actions(s)
                if (actions.isEmpty()) {
                    say("Signing in to ${s.name} comes in a later step.")
                } else {
                    menuTitle = s.name
                    menuAt = 0
                    menu = actions
                }
            }
        }
    }

    /** A card's actions: type, change or remove each of its keys, and for TMDb a check of the key. */
    fun actions(s: Service): List<CardAction> {
        val keys = KEYS[s.id] ?: return emptyList()
        val out = mutableListOf<CardAction>()
        for ((id, what, hint) in keys) {
            val set = has(id)
            out += CardAction(if (set) "Change the $what…" else "Type the $what…") {
                type(TextAsk("${s.name} $what", store[id], hint) { text -> saveKey(s, id, text) })
            }
        }
        for ((id, what, _) in keys) {
            if (has(id)) out += CardAction("Remove the $what") {
                store[id] = ""
                changes++
                say("${s.name}: the $what was removed.")
            }
        }
        if (s.id == "tmdb" && keys.any { has(it.first) }) out += CardAction("Check the key") { check() }
        return out
    }

    private fun saveKey(s: Service, id: String, text: String) {
        store[id] = text
        changes++
        if (text.isEmpty()) return
        if (s.id == "tmdb") {
            say("TMDb key saved. Checking it…")
            check()
        } else {
            say("${s.name} key saved.")
        }
    }

    private fun check() {
        checkTmdb { trouble ->
            say(
                when (trouble) {
                    null -> "TMDb accepted the key. Home fills in now."
                    TmdbTrouble.KEY_REFUSED -> "TMDb didn’t accept the key. Check it and type it again."
                    TmdbTrouble.OFFLINE -> "Couldn’t reach TMDb. Check the box’s network."
                    TmdbTrouble.NO_KEY -> "There’s no TMDb key yet."
                },
            )
        }
    }

    companion object {
        const val COLS = 4
        const val SYNC = -2
        const val ALL = -1

        /** The twelve cards, in the add-on's order, with gen_accounts.MARKS's letters and colours. */
        val SERVICES = listOf(
            Service("nuvio", "Nuvio", "Add-ons, collections, sync", true, "N", 0x5B6CF0),
            Service("stremio", "Stremio", "Add-ons · Sync", true, "S", 0x8A5CF0),
            Service("trakt", "Trakt", "Sync", true, "T", 0xD64541),
            Service("simkl", "Simkl", "Sync", true, "S", 0x3A3F4B),
            Service("mdblist", "MDBList", "Ratings · Sync", true, "M", 0x2F80ED),
            Service("tmdb", "TMDb", "Titles and artwork", false, "T", 0x12A594),
            Service("fanart", "Fanart.tv", "Title logos TMDb lacks", false, "F", 0x22B4E0),
            Service("omdb", "OMDb", "Awards on cards", false, "O", 0xF5C518),
            Service("plex", "Plex", "Your media server", false, "P", 0xD9930D),
            Service("jellyfin", "Jellyfin", "Your media server", false, "J", 0x7B5BD6),
            Service("emby", "Emby", "Your media server", false, "E", 0x43A047),
            Service("addons", "Add-ons", "Streams · Catalogues", false, "+", 0x6E7488),
        )

        /**
         * The keys typed at each card (accounts.KEYS): the setting, what it is called, the field's hint. TMDb's short
         * API key comes first here: 32 letters and digits are easy to type with the remote; the Read Access Token is
         * over 200.
         */
        val KEYS: Map<String, List<Triple<String, String, String>>> = mapOf(
            "tmdb" to listOf(
                Triple(AndroidCatalogue.TMDB_KEY, "API key", "Your own key from themoviedb.org › Settings › API"),
                Triple(AndroidCatalogue.TMDB_TOKEN, "Read Access Token", "The long token from the same page"),
            ),
            "fanart" to listOf(Triple("fanart_api_key", "API key", "Your own key from fanart.tv")),
            "omdb" to listOf(Triple("omdb_api_key", "API key", "Your own key from omdbapi.com")),
            "mdblist" to listOf(Triple("mdblist_api_key", "API key", "Your own key from mdblist.com › Preferences")),
        )
    }
}
