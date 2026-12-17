package com.prismtv.tv.party

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.accounts.QrCode
import com.prismtv.core.settings.SettingsStore
import com.prismtv.party.Brain
import com.prismtv.party.Local
import com.prismtv.party.Member
import com.prismtv.party.PartyClient
import com.prismtv.party.PartyError
import com.prismtv.party.PartyText
import com.prismtv.party.PartyTitle
import com.prismtv.party.Play
import com.prismtv.party.Room
import com.prismtv.party.Send
import com.prismtv.party.Step
import com.prismtv.tv.Nav
import com.prismtv.tv.accounts.CardAction
import com.prismtv.tv.accounts.SignInPage
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.coroutines.channels.Channel

/** Which of Watch Party's pages is showing. */
enum class PartyPage { NONE, PARTY, NEEDS_RELAY, SETUP }

/**
 * Watch Party in the app (the Kodi add-on's party.py, both halves). The party itself: while this box is in one, three
 * loops keep it (one waits on the relay for changes, one sends, one looks at the player once a second), and the
 * player's own events come in through [event]; [Brain] decides, this carries it out. The buttons: Watch Party on a
 * title's page or in the player ([start]: a new room with this box as the host, or the party's page), the Control
 * Centre's Watch Party pill ([join]: six letters or an invitation link), and Settings › Accounts › Watch Party relay
 * ([setup]). Never logged or said: the relay's address, the code (except on the party's own page), a token.
 */
class PartyModel(
    private val store: SettingsStore,
    private val worker: Worker,
    private val say: (String) -> Unit,
    /** Asks for text with the keyboard. */
    private val type: (TextAsk) -> Unit,
    /** What this box's player plays now (null: nothing of Prism TV's is running). */
    private val local: () -> Local?,
    private val hands: Hands,
    /** A page of Watch Party's opens ([PartyPage.NONE]: it closes, back where it was opened). */
    private val showPage: (PartyPage) -> Unit,
    /** A steady clock in seconds (never the time of day: two boxes need not agree on it). */
    private val clock: () -> Double = { System.nanoTime() / 1e9 },
    private val clientFor: (relay: String, code: String, token: String) -> PartyClient = { r, c, t -> PartyClient(r, c, t) },
    /** Off in tests: the loops are not started, and [event], [view] and [tick] are called by hand. */
    private val loops: Boolean = true,
) {
    /** What Watch Party asks of the rest of the app. */
    interface Hands {
        fun pause()
        fun resume()
        fun seek(seconds: Double)

        /** Opens the room's title (its page's Play: the source list, or its first source). */
        fun open(title: PartyTitle)
    }

    /** The party this box is in, as the relay last told it; null in none. */
    var room by mutableStateOf<Room?>(null)
        private set

    val on: Boolean get() = room != null
    val host: Boolean get() = room?.you?.host == true

    /** "KMT QXR  ·  3 watching" for the Control Centre's pill; null in no party. */
    val pillLine: String? get() = room?.let { "${PartyText.splitCode(it.code)}  ·  ${it.members.size} watching" }

    /** "3 watching: Mia, Alex, Sam" (the player's button); null in no party. */
    val people: String? get() = room?.let { PartyText.watchingText(it) }

    var which by mutableStateOf(PartyPage.NONE)
        private set
    var at by mutableIntStateOf(0)
        private set

    /** The host's switch shows its new word at once; the relay's answer follows a moment later. */
    private var shownOpen: Boolean? = null
    private var holdUntil by mutableLongStateOf(0L)

    private var client: PartyClient? = null
    private var brain = Brain()
    private var gen = 0
    private var rev = 0L
    private var lastLocal: Local? = null
    private var rejoining = false

    /** What waits to go to the relay's play call (read in order by the sender). */
    var outbox = Channel<Send>(Channel.UNLIMITED)
        private set

    fun relay(): String = PartyText.cleanRelay(store[RELAY])

    /** The name friends see: Settings' "Name in a Watch Party", else "Prism TV" (24 letters at most). */
    fun myName(): String = store[NAME].trim().ifEmpty { "Prism TV" }.take(24)

    // ---- the buttons ------------------------------------------------------------------------------------------------

    /**
     * Watch Party on a title's page or in the player. In a party: its page. Otherwise a new room with this box as the
     * host: whatever it plays next (or is playing now) is what the room watches.
     */
    fun start() {
        if (on) return openPage(PartyPage.PARTY)
        val where = relay()
        if (where.isEmpty()) return openPage(PartyPage.NEEDS_RELAY)
        say("Starting a Watch Party…")
        worker.launch {
            val c = clientFor(where, "", "")
            val made = try {
                io { c.create(myName(), null, null, store[OPEN] != "false") }
            } catch (e: PartyError) {
                say(PartyText.why(e.reason))
                return@launch
            }
            begin(c, made)
            openPage(PartyPage.PARTY)
        }
    }

    /**
     * The Control Centre's Watch Party pill. In a party: its page. Otherwise asks for the six letters (a whole
     * invitation link works too, and brings its relay with it).
     */
    fun join(done: () -> Unit = {}) {
        if (on) return openPage(PartyPage.PARTY)
        type(TextAsk("Watch Party code", hint = "Six letters, such as KMT QXR", done = { text -> joinWith(text, done) }))
    }

    private fun joinWith(text: String, done: () -> Unit) {
        val (fromLink, code) = PartyText.parseInvite(text)
        if (code.isEmpty()) {
            if (text.isNotBlank()) say("A Watch Party code is six letters, such as KMT QXR.")
            return
        }
        val where = fromLink.ifEmpty { relay() }
        if (where.isEmpty()) return openPage(PartyPage.NEEDS_RELAY)
        worker.launch {
            val c = clientFor(where, code, "")
            val r = try {
                io { c.join(myName()) }
            } catch (e: PartyError) {
                say(PartyText.why(e.reason))
                return@launch
            }
            if (fromLink.isNotEmpty() && relay().isEmpty()) store[RELAY] = fromLink
            done()
            val hostName = r.host?.name?.ifEmpty { null } ?: "the host"
            if (r.title == null || r.play?.state == "waiting") say("Joined. Waiting for $hostName to press Play.")
            else say("Joined $hostName’s Watch Party.")
            begin(c, r)
        }
    }

    /** Settings › Accounts › Watch Party relay: the relay's address and the name friends see, and how to make a relay. */
    fun setup() = openPage(PartyPage.SETUP)

    private fun openPage(p: PartyPage) {
        which = p
        at = 0
        showPage(p)
    }

    private fun closePage() {
        which = PartyPage.NONE
        showPage(PartyPage.NONE)
    }

    /** The page showing, its words and buttons. */
    val page: SignInPage?
        get() = when (which) {
            PartyPage.PARTY -> room?.let(::partyPage)
            PartyPage.NEEDS_RELAY -> SignInPage(
                "Watch Party needs a relay",
                "A Watch Party keeps everyone in step through a small relay of your own. It is free and takes about five " +
                    "minutes to make.\n\nScan the code for the steps. Then enter the relay’s address here or in " +
                    "Settings › Accounts › Watch Party relay.",
                qr = qrOf(PartyText.SETUP_URL),
                buttons = listOf(CardAction("Type the Relay Address…") { askRelay() }, CardAction("Done") { closePage() }),
            )
            else -> null
        }

    /** Settings' Watch Party menu: its rows. */
    val menu: List<CardAction>
        get() {
            val where = relay()
            return listOfNotNull(
                CardAction(if (where.isNotEmpty()) "Change the relay address…" else "Type the relay address…") { askRelay() },
                CardAction("Remove the relay address") { store[RELAY] = "" }.takeIf { where.isNotEmpty() },
                CardAction("Your name: ${myName()}…") { askName() },
                CardAction("How to make a relay (QR)…") { openPage(PartyPage.NEEDS_RELAY) },
            )
        }

    private fun partyPage(r: Room): SignInPage {
        val open = if (clockMs() < holdUntil) shownOpen ?: r.openControl else r.openControl
        val buttons = if (host) {
            listOf(
                CardAction("Everyone Can Pause: ${if (open) "On" else "Off"}") { switchOpen(!open) },
                CardAction("End Party") { end() },
            )
        } else {
            listOf(
                CardAction("Catch Up") {
                    brain.catchUp()
                    closePage()
                },
                CardAction("Leave Party") {
                    stop(tellRelay = true)
                    say("You left the Watch Party.")
                },
            )
        }
        val c = client
        return SignInPage(
            "Watch Party",
            "Scan the code with your phone and send the link to your friends. On their TV they open the Control Centre, " +
                "choose Watch Party and type these six letters.",
            code = PartyText.splitCode(r.code),
            qr = c?.let { qrOf(PartyText.inviteLink(it.relay, r.code)) },
            status = PartyText.watchingText(r),
            buttons = buttons + CardAction("Done") { closePage() },
        )
    }

    private var qrFor = "" to (null as QrCode?)

    private fun qrOf(text: String): QrCode? {
        if (qrFor.first != text) qrFor = text to runCatching { QrCode.of(text) }.getOrNull()
        return qrFor.second
    }

    fun onKey(k: Nav): Boolean {
        if (which == PartyPage.SETUP) {
            val rows = menu
            when (k) {
                Nav.UP -> at = (at - 1 + rows.size) % rows.size
                Nav.DOWN -> at = (at + 1) % rows.size
                Nav.OK -> rows.getOrNull(at)?.run?.invoke()
                Nav.BACK, Nav.MENU -> closePage()
                else -> Unit
            }
            at = at.coerceIn(0, (menu.size - 1).coerceAtLeast(0))
            return true
        }
        val p = page
        if (p == null) {
            closePage()
            return true
        }
        when (k) {
            Nav.UP -> at = (at - 1).coerceAtLeast(0)
            Nav.DOWN -> at = (at + 1).coerceAtMost(p.buttons.size - 1)
            Nav.OK -> p.buttons.getOrNull(at)?.run?.invoke()
            Nav.BACK, Nav.MENU -> closePage()
            else -> Unit
        }
        return true
    }

    private fun askRelay() {
        type(
            TextAsk("Relay address (ends in workers.dev)", relay().removePrefix("https://")) { text ->
                val where = PartyText.parseInvite(text).first.ifEmpty { PartyText.cleanRelay(text) }
                if (text.isBlank()) {
                    Unit
                } else if (where.isEmpty()) {
                    say("That is not a relay address. One looks like prism-watch-party.your-name.workers.dev")
                } else {
                    store[RELAY] = where
                    say("Watch Party relay saved.")
                    if (which == PartyPage.NEEDS_RELAY) closePage()
                }
            },
        )
    }

    private fun askName() {
        type(TextAsk("Your name in a Watch Party", store[NAME]) { text -> if (text.isNotBlank()) store[NAME] = text.trim().take(24) })
    }

    private fun switchOpen(to: Boolean) {
        val c = client ?: return
        shownOpen = to
        holdUntil = clockMs() + HOLD_MS
        worker.launch {
            try {
                view(io { c.settings(to) })
            } catch (e: PartyError) {
                holdUntil = 0
                say(PartyText.why(e.reason))
            }
        }
    }

    private fun end() {
        val c = client ?: return
        worker.launch {
            try {
                io { c.end() }
                say("The Watch Party has ended.")
                stop()
            } catch (e: PartyError) {
                say(PartyText.why(e.reason))
            }
        }
    }

    private fun clockMs(): Long = (clock() * 1000).toLong()

    // ---- the party itself -------------------------------------------------------------------------------------------

    /** In a room: the first answer acted on at once, then the three loops. */
    private fun begin(c: PartyClient, first: Room) {
        if (client != null) stop(tellRelay = client?.code != c.code)
        client = c
        brain = Brain()
        rev = 0
        lastLocal = null
        rejoining = false
        outbox = Channel(Channel.UNLIMITED)
        val g = ++gen
        view(first)
        // a party started from the player: the host is already watching, so the room hears of the title at once (a
        // guest's box instead opens what the room watches, in view())
        val now = local()
        if (now != null && brain.me.host && alive(g)) run(brain.onLocal("started", now, clock()))
        if (!loops) return
        val box = outbox
        worker.launch { waiter(g, c) }
        worker.launch { sender(g, c, box) }
        worker.launch {
            while (alive(g)) {
                pause(1_000)
                if (alive(g)) tick()
            }
        }
    }

    private fun alive(g: Int) = g == gen && client != null

    /** Waits on the relay: it answers the moment something changes, else after 20 seconds. */
    private suspend fun Worker.waiter(g: Int, c: PartyClient) {
        var failures = 0
        while (alive(g)) {
            try {
                val r = io { c.wait(rev) }
                if (!alive(g)) return
                failures = 0
                view(r)
            } catch (e: PartyError) {
                if (!alive(g)) return
                when (e.reason) {
                    "not_a_member" -> rejoin()
                    "no_room", "ended" -> {
                        say("The Watch Party has ended.")
                        stop()
                        return
                    }
                    else -> {
                        failures++
                        if (failures == 3) say("Watch Party: the relay cannot be reached.")
                        pause(minOf(30, 2 * failures) * 1000L)
                    }
                }
            }
        }
    }

    private suspend fun Worker.sender(g: Int, c: PartyClient, box: Channel<Send>) {
        for (body in box) {
            if (!alive(g)) return
            try {
                val r = io { c.play(body) }
                if (alive(g)) view(r)
            } catch (e: PartyError) {
                // host_only: the host's switch went off on the way; anything else is mended by the next tick
            }
        }
    }

    /** The relay sent the room. */
    fun view(r: Room) {
        if (client == null) return
        rev = maxOf(rev, r.rev)
        if (r.status == "open" && r.you != null) room = r
        run(brain.onView(r, local(), clock()))
    }

    /** The player's own events: "started", "paused", "resumed", "seeked", "stopped", "ended". */
    fun event(name: String) {
        if (client == null) return
        var now = local()
        if ((name == "stopped" || name == "ended") && now == null) now = lastLocal
        run(brain.onLocal(name, now, clock()))
    }

    /** A second went by. */
    fun tick() {
        if (client == null) return
        val now = local()
        if (now != null) lastLocal = now
        run(brain.follow(now, clock()))
    }

    private fun run(steps: List<Step>) {
        for (s in steps) {
            try {
                when (s) {
                    is Step.Banner -> say(s.text)
                    is Step.Out -> outbox.trySend(s.body)
                    Step.Pause -> hands.pause()
                    Step.Resume -> hands.resume()
                    is Step.Seek -> hands.seek(maxOf(0.0, s.seconds))
                    is Step.Open -> hands.open(s.title)
                    Step.Leave -> stop(tellRelay = true)
                    Step.Ended -> {
                        say("The Watch Party has ended.")
                        stop()
                    }
                    Step.Rejoin -> rejoin()
                }
            } catch (e: RuntimeException) {
                // one step that could not be done does not stop the rest (the player went away meanwhile)
            }
            if (client == null) return
        }
    }

    /** The relay dropped this box (it was asleep, or the network was away): in again with the same code. */
    private fun rejoin() {
        val c = client ?: return
        if (rejoining) return
        rejoining = true
        val g = gen
        worker.launch {
            try {
                c.token = ""
                val r = io { c.join(myName()) }
                rejoining = false
                if (alive(g)) view(r)
            } catch (e: PartyError) {
                rejoining = false
                if (alive(g)) {
                    say("The Watch Party has ended.")
                    stop()
                }
            }
        }
    }

    /** Out of the party ([tellRelay]: the relay hears of it; it drops a box it no longer hears from anyway). */
    fun stop(tellRelay: Boolean = false) {
        val c = client ?: return
        client = null
        gen++
        room = null
        outbox.close()
        if (which == PartyPage.PARTY) closePage()
        if (tellRelay) worker.launch { runCatching { io { c.leave() } } }
    }

    /** Debug builds (CI's pictures): the party's page with a made-up room of three, this box the host. */
    fun showSample() {
        val me = Member("m1", "Mia", true)
        room = Room(
            "KMTQXR", 5, 0, "open", true, PartyTitle("movie", 1, name = "Made-up film"),
            Play("playing", 600.0, 0, "Mia", "m1", "tick"),
            listOf(me, Member("m2", "Alex", false), Member("m3", "Sam", false)), me,
        )
        client = clientFor("https://relay.example", "KMTQXR", "")
        gen++
        openPage(PartyPage.PARTY)
    }

    companion object {
        const val RELAY = "party_relay"
        const val NAME = "party_name"
        const val OPEN = "party_open"

        /** How long the host's switch keeps its new word before the relay's answer shows. */
        const val HOLD_MS = 4_000L
    }
}
