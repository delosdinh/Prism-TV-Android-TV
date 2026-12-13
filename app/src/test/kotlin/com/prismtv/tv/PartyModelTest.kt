package com.prismtv.tv

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.play.Engine
import com.prismtv.core.play.Progress
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.party.Local
import com.prismtv.party.PartyClient
import com.prismtv.party.PartyTitle
import com.prismtv.party.Send
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.cc.CcItem
import com.prismtv.tv.cc.ControlCentreModel
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.party.PartyModel
import com.prismtv.tv.party.PartyPage
import com.prismtv.tv.player.PlayerModel
import com.prismtv.tv.sources.PlayItem
import com.prismtv.tv.sources.SampleSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Watch Party in the app: its buttons and pages, what the relay is asked, and what the player is told and tells. */
class PartyModelTest {
    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) = Unit
    }

    private val dune = PartyTitle("movie", 693134, "tt15239678", "Dune: Part Two", 2024)

    private fun roomJson(you: String, state: String = "playing", position: Double = 100.0, by: String = "m1", kind: String = "tick", title: Boolean = true, open: Boolean = true) =
        """{"v":1,"code":"KMTQXR","rev":5,"now":1000000,"status":"open","open_control":$open,""" +
            """"title":${if (title) dune.json().toString() else "null"},""" +
            """"play":{"state":"$state","position":$position,"at":1000000,"by":"${if (by == "m1") "Mia" else "Alex"}","by_id":"$by","kind":"$kind"},""" +
            """"members":[{"id":"m1","name":"Mia","host":true},{"id":"m2","name":"Alex","host":false}],"you":$you}"""

    private val mia = """{"id":"m1","name":"Mia","host":true}"""
    private val alex = """{"id":"m2","name":"Alex","host":false}"""

    /** The relay: what each call answers, and the calls made. */
    private inner class Relay : Http {
        val calls = mutableListOf<Pair<String, String>>()
        var answer: (String) -> HttpAnswer = { HttpAnswer(200, """{"token":"t","room":${roomJson(mia, title = false, state = "waiting")}}""") }

        override fun get(url: String, headers: Map<String, String>): HttpAnswer {
            calls += "GET" to url
            return answer(url)
        }

        override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
            calls += "POST" to url.substringAfter("/v1/")
            return answer(url)
        }
    }

    private val relay = Relay()
    private val store = SettingsStore(MemoryBackend())
    private val said = mutableListOf<String>()
    private var asked: TextAsk? = null
    private var local: Local? = null
    private val hands = mutableListOf<String>()
    private val pages = mutableListOf<PartyPage>()
    private var now = 100.0

    private val model = PartyModel(
        store, worker, say = { said += it }, type = { asked = it }, local = { local },
        hands = object : PartyModel.Hands {
            override fun pause() { hands += "pause" }
            override fun resume() { hands += "resume" }
            override fun seek(seconds: Double) { hands += "seek $seconds" }
            override fun open(title: PartyTitle) { hands += "open ${title.name}" }
        },
        showPage = { pages += it },
        clock = { now },
        clientFor = { r, c, t -> PartyClient(r, c, t, http = relay, poll = relay) },
        loops = false,
    )

    private fun sent(): List<Send> = generateSequence { model.outbox.tryReceive().getOrNull() }.toList()

    @Test
    fun withoutARelayTheButtonShowsHowToMakeOneAndTakesItsAddress() {
        model.start()
        assertEquals(PartyPage.NEEDS_RELAY, model.which)
        val page = model.page!!
        assertEquals("Watch Party needs a relay", page.heading)
        assertNotNull(page.qr)
        assertTrue(relay.calls.isEmpty())
        model.onKey(Nav.OK)                                     // Type the Relay Address…
        asked!!.done("not an address")
        assertEquals("", store[PartyModel.RELAY])
        asked!!.done("prism-watch-party.mia.workers.dev")
        assertEquals("https://prism-watch-party.mia.workers.dev", store[PartyModel.RELAY])
        assertEquals(PartyPage.NONE, model.which)               // saved: the page closes
    }

    @Test
    fun theHostsButtonMakesARoomAndTheRoomHearsOfWhatAlreadyPlays() {
        store[PartyModel.RELAY] = "https://relay.example"
        local = Local.of(dune, playing = true, position = 30.0)  // started from the player
        model.start()
        assertEquals("POST" to "rooms", relay.calls.single())
        assertTrue(model.on && model.host)
        assertEquals(PartyPage.PARTY, model.which)
        val page = model.page!!
        assertEquals("KMT QXR", page.code)
        assertEquals("2 watching: Mia, Alex", page.status)
        assertEquals(listOf("Everyone Can Pause: On", "End Party", "Done"), page.buttons.map { it.label })
        assertEquals(listOf(Send("playing", 30.0, "start", dune)), sent())
        assertEquals("KMT QXR  ·  2 watching", model.pillLine)
        // in a party, the button opens its page
        model.onKey(Nav.BACK)
        assertEquals(PartyPage.NONE, model.which)
        model.start()
        assertEquals(PartyPage.PARTY, model.which)
        assertEquals(1, relay.calls.size)
    }

    @Test
    fun anInvitationLinkJoinsKeepsItsRelayAndOpensWhatTheRoomWatches() {
        relay.answer = { HttpAnswer(200, """{"token":"t2","room":${roomJson(alex, position = 600.0, kind = "start")}}""") }
        model.join()
        asked!!.done("https://relay.example/j/kmtqxr")
        assertEquals("POST" to "rooms/KMTQXR/join", relay.calls.single())
        assertEquals("https://relay.example", store[PartyModel.RELAY])
        assertTrue(said.contains("Joined Mia’s Watch Party."))
        assertEquals(listOf("open Dune: Part Two"), hands)
        assertFalse(model.host)
        // the film runs on this box: lined up with the room
        local = Local.of(dune, playing = true, position = 0.0)
        now += 8.0
        model.event("started")
        assertEquals("seek 608.0", hands.last())
        assertEquals(listOf("Catch Up", "Leave Party", "Done"), run { model.join(); model.page!!.buttons.map { it.label } })
    }

    @Test
    fun aGuestFollowsTheHostsPauseAndLeavesWithTheRelayTold() {
        relay.answer = { HttpAnswer(200, """{"token":"t2","room":${roomJson(alex)}}""") }
        store[PartyModel.RELAY] = "https://relay.example"
        local = Local.of(dune, playing = true, position = 100.0)
        model.join()
        asked!!.done("KMT QXR")
        hands.clear()
        model.view(com.prismtv.party.Room.from(com.prismtv.core.net.parseJson(roomJson(alex, state = "paused", position = 130.2, kind = "pause")).let { it as kotlinx.serialization.json.JsonObject })!!.copy(rev = 6, play = com.prismtv.party.Play("paused", 130.2, 1_030_000, "Mia", "m1", "pause")))
        assertEquals(listOf("pause", "seek 130.2"), hands)
        assertTrue(said.contains("Paused by Mia"))
        model.join()                                            // the pill, in a party: its page
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)                                     // Leave Party
        assertFalse(model.on)
        assertEquals("POST" to "rooms/KMTQXR/leave", relay.calls.last())
        assertEquals(PartyPage.NONE, model.which)
    }

    @Test
    fun aRefusalIsSaidInPlainWords() {
        relay.answer = { HttpAnswer(404, """{"error":"no_room"}""") }
        store[PartyModel.RELAY] = "https://relay.example"
        model.join()
        asked!!.done("KMTQXR")
        assertFalse(model.on)
        assertEquals("There is no Watch Party with that code.", said.last())
        asked!!.done("KMTQX")
        assertEquals("A Watch Party code is six letters, such as KMT QXR.", said.last())
    }

    @Test
    fun settingsMenuKeepsTheAddressAndTheName() {
        model.setup()
        assertEquals(listOf("Type the relay address…", "Your name: Prism TV…", "How to make a relay (QR)…"), model.menu.map { it.label })
        model.onKey(Nav.DOWN)
        model.onKey(Nav.OK)
        asked!!.done("  Mia's TV  ")
        assertEquals("Mia's TV", model.myName())
        store[PartyModel.RELAY] = "https://relay.example"
        assertEquals("Remove the relay address", model.menu[1].label)
    }

    @Test
    fun theControlCentresPillJoinsAndCirclesGoDownToIt() {
        assertEquals(CcItem.PARTY, ControlCentreModel.next(CcItem.SAVER, Nav.DOWN))
        assertEquals(CcItem.REFRESH, ControlCentreModel.next(CcItem.PARTY, Nav.UP))
        assertEquals(CcItem.PARTY, ControlCentreModel.next(CcItem.PARTY, Nav.LEFT))
    }

    // ---- the player tells the party, and does what it says ----

    private class Video : Engine {
        override var listener: Engine.Listener? = null
        override var positionMs = 0L
        override var durationMs = 0L
        override val bufferedMs: Long get() = positionMs
        override fun open(url: String, headers: Map<String, String>, startMs: Long) {
            positionMs = startMs
            durationMs = 2_700_000
            listener?.state(playing = true, buffering = false, ended = false)
        }
        override fun play() = listener?.state(true, false, false) ?: Unit
        override fun pause() = listener?.state(false, false, false) ?: Unit
        override fun seekTo(ms: Long) {
            positionMs = ms
        }
        override fun stop() = Unit
    }

    @Test
    fun thePlayerTellsThePartyWhatTheViewerDoesAndNotWhatThePartyDoes() {
        val video = Video()
        val events = mutableListOf<String>()
        val keep = Keep({ store[it] }, { id, v -> store[id] = v })
        val progress = Progress(keep, Accounts(object : Http {
            override fun get(url: String, headers: Map<String, String>) = HttpAnswer(0, "")
        }, keep))
        var partyOn: String? = null
        var pressed = 0
        val player = PlayerModel(
            worker, engine = { video }, progress = { progress }, say = {}, failed = { _, _, _ -> }, close = {},
            events = { events += it }, party = { partyOn }, watchParty = { pressed++ },
        )
        val film = PlayItem(SampleFeed.title(1).copy(imdb = "tt0000001"))
        player.start(film, SampleSources.sources(), 0, fallBack = false)
        assertEquals(listOf("started"), events)
        assertTrue(player.running && !player.held)
        player.onKey(Nav.OK)                                    // the viewer pauses
        player.onKey(Nav.OK)                                    // and plays on
        player.onKey(Nav.RIGHT)                                 // and skips ten seconds
        assertEquals(listOf("started", "paused", "resumed", "seeked"), events)
        player.partyPause()
        assertTrue(player.held)
        player.partySeek(120.0)
        assertEquals(120_000L, video.positionMs)
        player.partyResume()
        assertFalse(player.held)
        // the party's own seek is not told back (its pause and resume are, and the rules leave them alone)
        assertFalse(events.drop(4).contains("seeked"))
        // the Watch Party button: last in the row, "Start a Watch Party" until a party is on
        player.onKey(Nav.UP)
        var guard = 0
        while (player.hint != "Start a Watch Party" && guard++ < 20) player.onKey(Nav.RIGHT)
        assertEquals("Start a Watch Party", player.hint)
        player.onKey(Nav.RIGHT)         // the row goes round
        player.onKey(Nav.LEFT)
        assertEquals("Start a Watch Party", player.hint)
        partyOn = "2 watching: Mia, Alex"
        assertEquals("Watch Party  ·  2 watching: Mia, Alex", player.hint)
        player.onKey(Nav.OK)
        assertEquals(1, pressed)
        player.stopAndClose()
        assertEquals("stopped", events.last())
        assertNull(player.item)
    }
}
