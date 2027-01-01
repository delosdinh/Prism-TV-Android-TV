package com.prismtv.tv.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Check
import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Poll
import com.prismtv.core.accounts.QrCode
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.SignIn
import com.prismtv.core.accounts.Sync
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.KeysFile
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.keyboard.TextAsk

/** A card on the Accounts page: the service, what it is for, whether it keeps watch history, its letter tile. */
data class Service(val id: String, val name: String, val role: String, val tracker: Boolean, val letter: String, val colour: Long)

/** One of a card's actions (its pop-up menu). */
data class CardAction(val label: String, val run: () -> Unit)

/** Work off the main thread for the Accounts page: network calls, and the waits between a sign-in's looks. */
interface Worker {
    /** Runs [block] on the main thread's side (its waits do not hold the screen up). */
    fun launch(block: suspend Worker.() -> Unit)

    /** Runs a blocking [job] (the network) away from the main thread and hands back its answer. */
    suspend fun <T> io(job: () -> T): T

    suspend fun pause(ms: Long)
}

/** The page a sign-in shows (the add-on's prismtv-link.xml): the words, the code, the QR code's link and its buttons. */
data class SignInPage(
    val heading: String,
    val steps: String,
    val code: String = "",
    /** The page a phone opens (the QR code); null: none. */
    val qr: QrCode? = null,
    val status: String = "",
    /** The status is a failure (said in red). */
    val trouble: Boolean = false,
    val buttons: List<CardAction> = emptyList(),
)

enum class AccountsPage { CARDS, SYNC, SIGN_IN }

/**
 * The Accounts page, as the Kodi add-on's (accounts.py, gen_accounts.py): the Sync row and All Accounts over twelve
 * cards, four to a row, each with its tile, its name, whether it is set up and what it is for; a tick on those set up.
 * OK on a card opens its actions: sign in or out, its keys, its part in sync, a check. Signing in shows a code and a
 * QR code to approve on a phone (the Sync page and the sign-in page are pages of their own). Every account and key
 * belongs to the profile in use (Trung, 9 Dec 2026: "each profile within prism tv get their own keys and accounts");
 * until profiles come, the one profile's. No key or app ID is built in: each person adds their own.
 */
class AccountsModel(
    private val store: SettingsStore,
    private val motion: FocusMotion,
    private val say: (String) -> Unit,
    private val type: (TextAsk) -> Unit,
    /** Asks TMDb whether the key works (off the main thread), then calls back with the answer. */
    private val checkTmdb: ((TmdbTrouble?) -> Unit) -> Unit,
    private val close: () -> Unit,
    val accounts: Accounts,
    private val worker: Worker,
    /** Something a sign-in changed that Home reads (rows that follow an account). */
    private val changed: () -> Unit = {},
    /** The Add-ons card's list of add-on links, one by one (the Kodi add-on's 0.99.131); null: its keys as typed rows. */
    private val addonLinks: (() -> Unit)? = null,
    /**
     * The box's own file picker for a text file, its text handed back (null: none chosen, or unreadable); false when
     * the box has none (Import keys from a file then points to the phone).
     */
    private val pickTextFile: ((String?) -> Unit) -> Boolean = { false },
) {
    var page by mutableStateOf(AccountsPage.CARDS)
        private set

    /** -2: the Sync row, -1: All Accounts, 0..11: a card. */
    var at by mutableIntStateOf(0)
        private set

    /** The open menu's actions (a card's, the main source's choice, the connections), while it is open. */
    var menu by mutableStateOf<List<CardAction>?>(null)
        private set
    var menuAt by mutableIntStateOf(0)
        private set
    var menuTitle by mutableStateOf("")
        private set

    /** A few words over the menu's rows (the warning before "All accounts, combined"). */
    var menuNote by mutableStateOf("")
        private set

    /** Bumped when a key or a sign-in changes, so the page reads them again. */
    var changes by mutableIntStateOf(0)
        private set

    /** The Sync page's focused row: 0 the main source, 1.. a service's switch. */
    var syncAt by mutableIntStateOf(0)
        private set

    var signIn by mutableStateOf<SignInPage?>(null)
        private set
    var signInAt by mutableIntStateOf(0)
        private set

    /** The sign-in being waited on: a new one (or Back) makes the one before stop looking. */
    private var flow = 0

    fun open() {
        at = 0
        menu = null
        page = AccountsPage.CARDS
    }

    /** The page with a card's list open (Settings › Sources › Add-on and collection links: the Add-ons card's). */
    fun openCard(id: String) {
        open()
        val i = SERVICES.indexOfFirst { it.id == id }
        if (i < 0) return
        at = i
        showMenu(SERVICES[i].name, actions(SERVICES[i]))
    }

    private fun has(id: String) = store[id].isNotBlank()

    private fun bump() {
        changes++
        changed()
    }

    /** A key, a sign-in or a sync choice changed somewhere else (the phone app): the cards say it again. */
    fun refresh() = bump()

    /** Whether the service is set up, and its card's line (accounts.connected and status_line). */
    fun state(s: Service): Pair<Boolean, String> {
        @Suppress("UNUSED_EXPRESSION") changes
        val (on, word) = when (s.id) {
            "tmdb" -> if (has(AndroidCatalogue.TMDB_TOKEN) || has(AndroidCatalogue.TMDB_KEY)) true to "Key set" else false to "No key yet"
            "fanart", "omdb" -> if (has("${s.id}_api_key")) true to "Key set" else false to "No key (optional)"
            "mdblist" -> if (has("mdblist_api_key")) true to "Key set" else false to "No key yet"
            "addons" -> links().size.let { n -> if (n > 0) true to "$n add-on${if (n == 1) "" else "s"}" else false to "None yet" }
            "trakt", "simkl" -> when {
                !has(if (s.id == "trakt") Trakt.CLIENT_ID else Simkl.CLIENT_ID) -> false to "Needs its app ID"
                accounts.signedIn(s.id) -> true to "Signed in"
                else -> false to "Not signed in"
            }
            "jellyfin", "emby" -> accounts.server(s.id).let { srv ->
                if (srv.ready()) true to ("Signed in" + if (srv.user.isNotEmpty()) " as ${srv.user}" else "") else false to "Not signed in"
            }
            "nuvio" -> when {
                accounts.signedIn("nuvio") -> true to "Signed in"
                !accounts.nuvio.usable() -> false to "Coming soon"
                else -> false to "Not signed in"
            }
            else -> if (accounts.signedIn(s.id)) true to "Signed in" else false to "Not signed in"
        }
        val part = accounts.sync.part(s.id)
        return on to if (part != null) "$word · $part" else word
    }

    private fun links(): List<String> = store["addon_links"].split(' ', '\n').filter { it.isNotBlank() }

    /** The Sync row's line: where Continue Watching comes from, and where progress goes. */
    val syncLine: String
        get() {
            @Suppress("UNUSED_EXPRESSION") changes
            return accounts.sync.line()
        }

    fun onKey(k: Nav): Boolean {
        menu?.let { return onMenu(k, it) }
        when (page) {
            AccountsPage.SYNC -> return onSync(k)
            AccountsPage.SIGN_IN -> return onSignIn(k)
            AccountsPage.CARDS -> Unit
        }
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
            // every row goes round at its ends (Trung, 13 Dec 2026: "Most menus should be a rail")
            Nav.LEFT -> when {
                at == ALL -> move(SYNC, -1f, 0f)
                at == SYNC -> move(ALL, -1f, 0f)
                at > 0 && at % COLS != 0 -> move(at - 1, -1f, 0f)
                at >= 0 -> {
                    val end = minOf(at + COLS - 1, SERVICES.size - 1)
                    if (end != at) move(end, -1f, 0f) else motion.bumped(-1f, 0f)
                }
                else -> motion.bumped(-1f, 0f)
            }
            Nav.RIGHT -> when {
                at == SYNC -> move(ALL, 1f, 0f)
                at == ALL -> move(SYNC, 1f, 0f)
                at >= 0 && at % COLS != COLS - 1 && at + 1 < SERVICES.size -> move(at + 1, 1f, 0f)
                at >= 0 && at - at % COLS != at -> move(at - at % COLS, 1f, 0f)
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

    private fun showMenu(title: String, items: List<CardAction>, note: String = "") {
        menuTitle = title
        menuNote = note
        menuAt = 0
        menu = items
    }

    private fun activate() {
        when (at) {
            SYNC -> openSync()
            ALL -> showMenu("All Accounts", listOf(CardAction("Check all connections") { checkAll() }, CardAction("Import keys from a file…") { importKeys() }))
            else -> {
                val s = SERVICES[at]
                showMenu(s.name, actions(s))
            }
        }
    }

    // -- a card's actions (accounts.actions_for) -------------------------------------------------------------------

    /** A card's actions, as things stand now. */
    fun actions(s: Service): List<CardAction> {
        val out = mutableListOf<CardAction>()
        val on = state(s).first
        val account = if (s.id !in SIGN_INS) null
        else if (accounts.signedIn(s.id)) CardAction("Sign out of ${s.name}") { signOut(s) } else CardAction("Sign in to ${s.name}") { signInTo(s) }
        // Trakt and Simkl: the app's client ID and its Save first, then Sign in under it, in the order it is done (the
        // Kodi add-on's 0.99.131, Trung's notes of 27 Dec 2026); the others sign in first
        val after = s.id == "trakt" || s.id == "simkl"
        if (account != null && !after) out += account
        val list = addonLinks
        if (s.id == "addons" && list != null) out += CardAction("Add-on and collection links…") { list() }
        else if (s.id != "nuvio") out += keyActions(s)
        if (account != null && after) out += account
        if (s.id in setOf("nuvio", "stremio") && accounts.signedIn(s.id)) {
            val using = store["${s.id}_addons"].ifEmpty { "true" } == "true"
            out += CardAction("Use its add-ons: ${if (using) "On" else "Off"}") {
                store["${s.id}_addons"] = (!using).toString()
                bump()
            }
        }
        if (s.tracker && accounts.signedIn(s.id)) {
            if (accounts.sync.mainId == s.id) {
                out += CardAction("Main source: this account  ✓") {
                    accounts.sync.noMain()
                    bump()
                }
            } else {
                out += CardAction("Make this the main source") {
                    accounts.sync.makeMain(s.id)
                    bump()
                    say("${s.name} is the main source now.")
                }
                val sending = store["send_${s.id}"] == "true"
                out += CardAction("Send my progress here: ${if (sending) "On" else "Off"}") {
                    accounts.sync.setSend(s.id, !sending)
                    bump()
                }
            }
        }
        if (s.id == "nuvio") out += keyActions(s)       // a self-hosted server: rare, so last
        if (s.id == "tmdb") {
            if (on) out += CardAction("Check the key") { check() }
        } else if (s.id in setOf("fanart", "omdb", "mdblist")) {
            if (on) out += CardAction("Check the key") { checkOne(s) }
        } else {
            out += CardAction("Check the connection") { checkOne(s) }
        }
        return out
    }

    /** Type, change or remove each of a card's keys (accounts._key_actions): typing first, then removing. */
    private fun keyActions(s: Service): List<CardAction> {
        val keys = KEYS[s.id] ?: return emptyList()
        val shown = keys.filter { k ->
            when (k.id) {
                Trakt.CLIENT_SECRET -> has(k.id) || has(Trakt.CLIENT_ID)     // only an older app of their own has one
                "nuvio_anon" -> has(k.id) || has("nuvio_url")                 // only a self-hosted server has one
                else -> true
            }
        }
        val out = mutableListOf<CardAction>()
        for (k in shown) {
            out += CardAction(if (has(k.id)) k.change else k.type) {
                type(TextAsk(k.heading, store[k.id], k.hint) { text -> saveKey(s, k, text) })
            }
        }
        for (k in shown) {
            if (has(k.id)) out += CardAction(k.remove) {
                store[k.id] = ""
                bump()
                say("${s.name}: ${k.what} was removed.")
            }
        }
        return out
    }

    /**
     * All Accounts › Import keys from a file (the Kodi add-on's actions.import_keys): a text or JSON file with the keys
     * named beside them ([KeysFile]), chosen with the box's file picker; a box with none is pointed to the phone, whose
     * Accounts take the same file.
     */
    fun importKeys() {
        menu = null
        val asked = pickTextFile { text ->
            if (text == null) {
                say(NO_FILE)
                return@pickTextFile
            }
            val found = importKeysText(text)
            say(if (found.isEmpty()) "No keys were recognised in that file." else "Imported: ${KeysFile.said(found)}. You can delete the file from the box now.")
            if (found.keys.any { it == AndroidCatalogue.TMDB_KEY || it == AndroidCatalogue.TMDB_TOKEN }) check()
        }
        if (!asked) say(NO_PICKER)
    }

    /** The keys in a file's [text], kept as if typed (the phone sends the same file): what was found. */
    fun importKeysText(text: String): Map<String, String> {
        val found = KeysFile.parse(text)
        for ((id, value) in found) {
            val before = store[id]
            store[id] = value
            accounts.keySaved(id, before, value)
        }
        if (found.isNotEmpty()) bump()
        return found
    }

    private fun saveKey(s: Service, k: Key, typed: String) {
        val text = typed.trim()
        val before = store[k.id]
        store[k.id] = text
        accounts.keySaved(k.id, before, text)
        bump()
        if (text.isEmpty()) return
        when {
            s.id == "tmdb" -> {
                say("TMDb key saved. Checking it…")
                check()
            }
            k.id == Trakt.CLIENT_ID || k.id == Simkl.CLIENT_ID -> {
                // the app ID is what the sign-in waited for: it starts at once
                if (accounts.signedIn(s.id)) say("${s.name} app ID saved.") else startSignIn(s)
            }
            s.id in setOf("fanart", "omdb", "mdblist") -> {
                say("${s.name} key saved. Checking it…")
                checkOne(s)
            }
            else -> say("${s.name}: ${k.what} saved.")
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

    /** One card's check, said in a line (accounts._check). */
    private fun checkOne(s: Service) {
        say("Checking ${s.name}…")
        worker.launch {
            val c = io { runCatching { accounts.check(s.id) { Check(true, "Working") } }.getOrElse { Check(false, "No answer (network)") } }
            say("${s.name}: ${c.text.ifEmpty { if (c.ok) "Working" else "Not set up" }}")
        }
    }

    /** All Accounts › Check all connections: every card's answer in a list (status.check_now). */
    private fun checkAll() {
        say("Checking every account…")
        val tmdbOk = has(AndroidCatalogue.TMDB_TOKEN) || has(AndroidCatalogue.TMDB_KEY)
        worker.launch {
            val answers = io {
                SERVICES.map { s ->
                    s to runCatching { accounts.check(s.id) { if (tmdbOk) Check(true, "Key set") else Check(false, "No key yet (its card)") } }
                        .getOrElse { Check(false, "No answer (network)") }
                }
            }
            showMenu("Connections", answers.map { (s, c) -> CardAction("${if (c.ok) "✓" else "×"}  ${s.name}  ·  ${c.text}") {} })
        }
    }

    // -- signing in and out ---------------------------------------------------------------------------------------

    private fun signOut(s: Service) {
        worker.launch {
            io { runCatching { accounts.signOut(s.id) } }
            bump()
            say("${s.name} is disconnected.")
        }
    }

    private fun signInTo(s: Service) {
        when (s.id) {
            "trakt", "simkl" -> if (!has(if (s.id == "trakt") Trakt.CLIENT_ID else Simkl.CLIENT_ID)) appIdFirst(s) else startSignIn(s)
            "jellyfin", "emby" -> serverAddress(s)
            "nuvio" -> if (accounts.nuvio.usable()) startSignIn(s) else say("Nuvio sign-in isn’t ready in this version yet.")
            else -> startSignIn(s)
        }
    }

    /** Trakt and Simkl have no app of Prism TV's own: the page that walks through making one, with its QR code. */
    private fun appIdFirst(s: Service) {
        val trakt = s.id == "trakt"
        val key = KEYS.getValue(s.id).first()
        flow++
        signInAt = 0
        signIn = SignInPage(
            heading = "${s.name} needs your app ID once",
            steps = if (trakt) Trakt.APP_STEPS else Simkl.APP_STEPS,
            qr = QrCode.of(if (trakt) Trakt.APP_PAGE else Simkl.APP_PAGE),
            buttons = listOf(
                CardAction("Type the client ID") { type(TextAsk(key.heading, store[key.id], key.hint) { text -> saveKey(s, key, text) }) },
                CardAction("Cancel") { leaveSignIn() },
            ),
        )
        page = AccountsPage.SIGN_IN
    }

    /** Asks for a code, shows the sign-in page, and looks every few seconds until it is approved or runs out. */
    private fun startSignIn(s: Service) {
        val mine = ++flow
        signInAt = 0
        signIn = SignInPage("Sign in to ${s.name}", "", status = "Getting a code…", buttons = listOf(CardAction("Cancel") { leaveSignIn() }))
        page = AccountsPage.SIGN_IN
        worker.launch {
            val started = io { runCatching { accounts.start(s.id) } }
            if (mine != flow) return@launch
            val sign = started.getOrNull()
            if (sign != null) {
                follow(s, sign, mine)
            } else {
                leaveSignIn()
                say(started.exceptionOrNull()?.message ?: "Couldn’t start ${s.name} sign-in.")
            }
        }
    }

    private suspend fun Worker.follow(s: Service, sign: SignIn, mine: Int, extra: List<CardAction> = emptyList(), done: () -> Unit = { signedIn(s) }) {
        signIn = SignInPage(
            heading = "Sign in to ${s.name}",
            steps = sign.steps,
            code = sign.code,
            qr = sign.url.takeIf { it.isNotEmpty() }?.let { QrCode.of(it) },
            status = "Waiting for approval…",
            buttons = listOf(CardAction("Cancel") { leaveSignIn() }) + extra,
        )
        var step = sign.intervalS.coerceAtLeast(1) * 1000L
        var waited = 0L
        while (true) {
            pause(step)
            waited += step
            if (mine != flow) return
            if (waited >= sign.expiresInS * 1000L) return fail(mine, "The code expired. Please try again.")
            when (io { runCatching { sign.poll() }.getOrDefault(Poll.WAIT) }) {
                Poll.OK -> {
                    if (mine != flow) return
                    signIn = signIn?.copy(status = "Connected.")
                    done()
                    pause(1_200)
                    if (mine == flow) leaveSignIn()
                    return
                }
                Poll.SLOW_DOWN -> step += 1_000
                Poll.EXPIRED -> return fail(mine, "The code expired. Please try again.")
                Poll.FAILED -> return fail(mine, "Sign-in didn’t complete. Please try again.")
                Poll.WAIT -> Unit
            }
        }
    }

    private suspend fun Worker.fail(mine: Int, why: String) {
        if (mine != flow) return
        signIn = signIn?.copy(status = why, trouble = true)
        pause(2_500)
        if (mine == flow) {
            leaveSignIn()
            say(why)
        }
    }

    /** A sign-in went through: sync starts with it (signin.auto_sync), and the card says so. */
    private fun signedIn(s: Service) {
        accounts.sync.signedIn(s.id)
        bump()
        say("${s.name} is connected.")
    }

    private fun leaveSignIn() {
        flow++
        signIn = null
        page = AccountsPage.CARDS
    }

    // -- Jellyfin and Emby (mediaserver.sign_in) --------------------------------------------------------------------

    private fun serverAddress(s: Service) {
        val srv = accounts.server(s.id)
        type(
            TextAsk("${s.name} server address", srv.url, "For example 192.168.1.10:8096") { typed ->
                val address = MediaServer.cleanUrl(typed)
                if (address.isEmpty() || address == "http:") return@TextAsk
                say("Looking for ${s.name} at ${address.substringAfter("//")}…")
                worker.launch {
                    val found = io { runCatching { srv.find(address) }.getOrNull() }
                    if (found == null) {
                        say("No ${s.name} server answered at that address.")
                        return@launch
                    }
                    val quick = io { runCatching { srv.quickConnect(address) }.getOrNull() }
                    if (quick == null) {
                        password(s, address)
                        return@launch
                    }
                    val mine = ++flow
                    signInAt = 0
                    page = AccountsPage.SIGN_IN
                    follow(
                        s, quick, mine,
                        extra = listOf(CardAction("Use a user name and password instead") {
                            leaveSignIn()
                            password(s, address)
                        }),
                        done = {
                            bump()
                            say("${s.name} is connected.")
                        },
                    )
                }
            },
        )
    }

    private fun password(s: Service, address: String) {
        val srv = accounts.server(s.id)
        type(
            TextAsk("${s.name} user name", srv.user) { user ->
                if (user.isBlank()) return@TextAsk
                type(
                    TextAsk("${s.name} password (not kept)", "", secret = true) { pass ->
                        worker.launch {
                            val ok = io { runCatching { srv.signIn(address, user.trim(), pass) }.getOrDefault(false) }
                            bump()
                            say(if (ok) "${s.name} is connected." else "Sign-in didn’t work. Check the user name and password.")
                        }
                    },
                )
            },
        )
    }

    private fun onSignIn(k: Nav): Boolean {
        val p = signIn ?: run {
            page = AccountsPage.CARDS
            return true
        }
        when (k) {
            Nav.UP -> if (signInAt > 0) {
                signInAt--
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (signInAt < p.buttons.size - 1) {
                signInAt++
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> p.buttons.getOrNull(signInAt)?.run?.invoke()
            Nav.BACK -> leaveSignIn()
            else -> Unit
        }
        return true
    }

    // -- the Sync page (accounts.SyncWindow) ------------------------------------------------------------------------

    fun syncRows(): List<Sync.Row> {
        @Suppress("UNUSED_EXPRESSION") changes
        return accounts.sync.rows()
    }

    fun mainLabel(): String {
        @Suppress("UNUSED_EXPRESSION") changes
        return accounts.sync.mainLabel()
    }

    private fun openSync() {
        syncAt = 0
        page = AccountsPage.SYNC
    }

    private fun onSync(k: Nav): Boolean {
        val rows = syncRows()
        when (k) {
            Nav.UP -> if (syncAt > 0) {
                syncAt--
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (syncAt < rows.size) {
                syncAt++
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> if (syncAt == 0) {
                pickMain()
            } else {
                val r = rows[syncAt - 1]
                if (r.on && !r.main) {
                    accounts.sync.setSend(r.id, !r.send)
                    bump()
                } else {
                    motion.bumped(0f, 0f)
                }
            }
            Nav.BACK -> page = AccountsPage.CARDS
            else -> Unit
        }
        return true
    }

    /** The main source: one signed-in account, every one combined, or none (accounts._pick_main). */
    private fun pickMain() {
        val rows = syncRows().filter { it.on }
        if (rows.isEmpty()) {
            say("Sign in to Nuvio, Stremio, Trakt, Simkl or MDBList first (their cards).")
            return
        }
        val combined = accounts.sync.combined
        val items = rows.map { r ->
            CardAction(r.name + if (r.main) "  ✓" else "") {
                accounts.sync.makeMain(r.id)
                bump()
            }
        } + CardAction("All accounts, combined" + if (combined) "  ✓" else "") {
            if (combined) return@CardAction
            showMenu(
                "All accounts, combined",
                listOf(
                    CardAction("Use It") {
                        accounts.sync.combine()
                        bump()
                    },
                    CardAction("Cancel") {},
                ),
                note = Sync.COMBINED_WARNING,
            )
        } + CardAction("None") {
            accounts.sync.noMain()
            bump()
        }
        showMenu("Main source", items)
    }

    /** A key typed at a card: its setting, what it is called, the keyboard's title and hint, and the menu's words. */
    data class Key(val id: String, val what: String, val heading: String, val hint: String, val type: String, val change: String, val remove: String)

    companion object {
        const val COLS = 4
        const val SYNC = -2
        const val ALL = -1

        /** The cards that sign in (the others take keys or links). */
        val SIGN_INS = setOf("nuvio", "stremio", "trakt", "simkl", "plex", "jellyfin", "emby")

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

        private fun apiKey(id: String, name: String, hint: String) =
            Key(id, "the API key", "$name API key", hint, "Type the API key…", "Change the API key…", "Remove the API key")

        private fun appId(id: String, name: String, hint: String) =
            Key(id, "its app ID", "$name client ID", hint, "Type its app ID (client ID)…", "Change its app ID…", "Remove its app ID")

        /**
         * The keys typed at each card (accounts.KEYS). TMDb's short API key comes first here: 32 letters and digits
         * are easy to type with the remote; the Read Access Token is over 200 (a phone can paste either).
         */
        /** Import keys from a file when no file came back (none chosen, or the box's stand-in picker). */
        const val NO_FILE = "No file was read. You can also send it from your phone: in the phone app, Settings › Accounts › Import Keys From a File."

        /** Import keys from a file on a box with no file picker. */
        const val NO_PICKER = "This box has no file picker. Send the file from your phone instead: in the phone app, Settings › Accounts › Import Keys From a File."

        val KEYS: Map<String, List<Key>> = mapOf(
            "tmdb" to listOf(
                apiKey(AndroidCatalogue.TMDB_KEY, "TMDb", "Your own key from themoviedb.org › Settings › API"),
                Key(AndroidCatalogue.TMDB_TOKEN, "the Read Access Token", "TMDb Read Access Token", "The long token from the same page", "Type the Read Access Token…", "Change the Read Access Token…", "Remove the Read Access Token"),
            ),
            "fanart" to listOf(apiKey("fanart_api_key", "Fanart.tv", "Your own key from fanart.tv › Profile › API key")),
            "omdb" to listOf(apiKey("omdb_api_key", "OMDb", "Your own key from omdbapi.com (free)")),
            "mdblist" to listOf(apiKey("mdblist_api_key", "MDBList", "Your own key from mdblist.com › Preferences › API")),
            "trakt" to listOf(
                appId(Trakt.CLIENT_ID, "Trakt", "Paste the Client ID of your own Trakt app"),
                Key(Trakt.CLIENT_SECRET, "the client secret", "Trakt client secret", "Older apps only; new ones have none", "Type the client secret (older apps only)…", "Change the client secret…", "Remove the client secret"),
            ),
            "simkl" to listOf(appId(Simkl.CLIENT_ID, "Simkl", "Paste the Client ID of your own Simkl app")),
            "addons" to listOf(
                Key("addon_links", "the extra add-on links", "Extra add-on links", "Manifest links (…/manifest.json), separated by spaces", "Type extra add-on links…", "Change the extra add-on links…", "Remove the extra add-on links"),
                // Home rows from collections (Edit Home › Add a row › Collections): links only, the box has no handy files
                Key("collections_url", "the collections link", "Collections link", "Empty = Kaptain’s Mega Collection", "Use a collections link…", "Change the collections link…", "Go back to the default collections"),
                Key("aiometa_config", "the AIOMetadata config", "AIOMetadata config link", "The link AIOMetadata’s export gives you", "Use an AIOMetadata config…", "Change the AIOMetadata config…", "Remove the AIOMetadata config"),
            ),
            "nuvio" to listOf(
                Key("nuvio_url", "the self-hosted server", "Nuvio server address (a self-hosted one)", "https://…", "Use a self-hosted Nuvio server…", "Change the self-hosted server…", "Go back to Nuvio’s own server"),
                Key("nuvio_anon", "the server’s public key", "Nuvio server public key (self-hosted only)", "", "Type the server’s public key…", "Change the server’s public key…", "Remove the server’s public key"),
            ),
        )
    }
}
