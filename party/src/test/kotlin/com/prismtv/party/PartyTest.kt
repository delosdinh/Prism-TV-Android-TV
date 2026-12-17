package com.prismtv.party

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.obj
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The Kodi add-on's tests/test_party.py, test for test: the same room, the same moments, the same steps, so a box
 * with Kodi and a box with this app behave alike in one party.
 */
class PartyTest {
    private val dune = PartyTitle("movie", 693134, "tt15239678", "Dune: Part Two", 2024)
    private val ep3 = PartyTitle("episode", 95396, "", "Severance", 2022, 2, 3)
    private val ep4 = ep3.copy(episode = 4)
    private val mia = Member("m1", "Mia", true)
    private val alex = Member("m2", "Alex", false)

    private fun room(
        you: Member?,
        state: String = "playing",
        position: Double = 100.0,
        at: Long = 1_000_000,
        now: Long = 1_000_000,
        rev: Long = 5,
        by: Member = mia,
        kind: String = "tick",
        title: PartyTitle? = dune,
        openControl: Boolean = true,
        members: List<Member> = listOf(mia, alex),
        status: String = "open",
    ) = Room("KMTQXR", rev, now, status, openControl, title, Play(state, position, at, by.name, by.id, kind), members, you)

    private fun local(position: Double, playing: Boolean = true, title: PartyTitle = dune) = Local.of(title, playing, position)

    private fun send(state: String, position: Double, kind: String, title: PartyTitle? = null) =
        Step.Out(Send(state, position, kind, title))

    private fun seek(s: Double) = Step.Seek(s)
    private fun banner(s: String) = Step.Banner(s)

    // ---- codes, addresses, titles ----

    @Test
    fun codesAsTyped() {
        assertEquals("KMTQXR", PartyText.cleanCode("kmt qxr"))
        assertEquals("KMTQXR", PartyText.cleanCode(" KMT-QXR "))
        assertEquals("", PartyText.cleanCode("KMTQX"))
        assertEquals("", PartyText.cleanCode("KMTQXO"))        // O is never in a code
        assertEquals("", PartyText.cleanCode(null))
        assertEquals("KMT QXR", PartyText.splitCode("KMTQXR"))
    }

    @Test
    fun relayAddressesAsTypedOrPasted() {
        assertEquals("https://prism-watch-party.mia.workers.dev", PartyText.cleanRelay("prism-watch-party.mia.workers.dev"))
        assertEquals("https://prism-watch-party.mia.workers.dev", PartyText.cleanRelay(" https://Prism-Watch-Party.mia.workers.dev/ "))
        assertEquals("https://relay.example", PartyText.cleanRelay("https://relay.example/j/KMTQXR"))
        assertEquals("https://relay.example", PartyText.cleanRelay("http://relay.example"))   // never plain http outside
        assertEquals("http://192.168.1.20:8787", PartyText.cleanRelay("http://192.168.1.20:8787"))
        assertEquals("", PartyText.cleanRelay("not an address"))
        assertEquals("", PartyText.cleanRelay(""))
        assertEquals("https://relay.example" to "KMTQXR", PartyText.parseInvite("https://relay.example/j/kmtqxr"))
        assertEquals("" to "KMTQXR", PartyText.parseInvite("KMT QXR"))
        assertEquals("" to "", PartyText.parseInvite("https://relay.example/j/short"))
        assertEquals("https://relay.example/j/KMTQXR", PartyText.inviteLink("https://relay.example/", "KMTQXR"))
    }

    @Test
    fun titlesHoldNumbersAndANameOnly() {
        assertEquals(dune, PartyTitle.make("movie", 693134, "tt15239678", "Dune: Part Two", 2024))
        assertEquals(3, PartyTitle.make("episode", 95396, "", "Severance", 2022, 2, 3)?.episode)
        assertNull(PartyTitle.make("movie", null))
        assertNull(PartyTitle.make("episode", 5, season = null, episode = 1))
        assertEquals("", PartyTitle.make("movie", 5, imdb = "http://x")?.imdb)
        assertTrue(ep3.key != ep4.key)
        assertEquals("1:02:33", PartyText.clockText(3753.0))
        assertEquals("1:15", PartyText.clockText(75.0))
        assertEquals("2 watching: Mia, Alex", PartyText.watchingText(room(alex)))
        // and back from the relay's JSON as it was sent
        assertEquals(ep3, PartyTitle.from(parseJson(ep3.json().toString()).obj))
    }

    // ---- where the film stands ----

    @Test
    fun expectedPositionUsesTheRelaysClockAndThisBoxsStopwatch() {
        val view = View(room(alex, position = 100.0, at = 1_000_000, now = 1_004_000), received = 50.0)
        assertEquals(104.0, view.expected(50.0), 1e-9)          // it had been playing 4 s on the relay's clock
        assertEquals(107.5, view.expected(53.5), 1e-9)          // and 3.5 s more since the answer arrived
        val paused = View(room(alex, state = "paused", position = 100.0, now = 1_009_000), received = 50.0)
        assertEquals(100.0, paused.expected(99.0), 1e-9)        // paused: it stands still
    }

    // ---- a guest follows ----

    @Test
    fun aGuestOpensTheTitleOnceThenLinesUpWhenItRuns() {
        val brain = Brain()
        assertEquals(listOf(Step.Open(dune)), brain.onView(room(alex, position = 600.0, kind = "start"), null, now = 10.0))
        assertEquals(emptyList<Step>(), brain.follow(null, 11.0))   // asked once: no second open while sources load
        assertEquals(listOf(seek(608.0)), brain.onLocal("started", local(0.0), now = 18.0))
    }

    @Test
    fun aGuestIsLeftAloneInsideTwoSecondsAndMovedBeyond() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0), local(100.0), now = 0.0)
        assertEquals(emptyList<Step>(), brain.follow(local(111.5), 10.0))
        assertEquals(emptyList<Step>(), brain.follow(local(108.5), 10.0))
        assertEquals(listOf(seek(110.0)), brain.follow(local(106.0), 10.0))
        assertEquals(emptyList<Step>(), brain.follow(local(106.5), 10.5))
        assertEquals(emptyList<Step>(), brain.follow(local(111.0), 13.0))
    }

    @Test
    fun aCorrectionThatLandsLateAimsFurtherAheadNextTime() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0), local(100.0), now = 0.0)
        assertEquals(listOf(seek(110.0)), brain.follow(local(104.0), 10.0))
        assertEquals(listOf(seek(119.0)), brain.follow(local(113.0), 16.0))   // 116 and the 3 s it lost
        assertEquals(3.0, brain.lead, 1e-9)
        brain.onView(room(alex, position = 900.0, at = 1_022_000, now = 1_022_000, rev = 6, kind = "seek"), local(122.0), now = 22.0)
        assertEquals(3.0, brain.lead, 1e-9)                // someone's jump is never mistaken for a late landing
    }

    @Test
    fun theHostsPausePausesTheGuestOnTheSameFrame() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0), local(100.0), now = 0.0)
        assertEquals(
            listOf(banner("Paused by Mia"), Step.Pause, seek(130.2)),
            brain.onView(room(alex, state = "paused", position = 130.2, at = 1_030_000, now = 1_030_100, rev = 6, kind = "pause"), local(131.4), now = 30.1),
        )
        assertEquals(emptyList<Step>(), brain.onLocal("paused", local(131.4, playing = false), 30.2))
        assertEquals(emptyList<Step>(), brain.onLocal("seeked", local(130.2, playing = false), 30.4))
        assertEquals(
            listOf(banner("Resumed by Mia"), Step.Resume),
            brain.onView(room(alex, state = "playing", position = 130.2, at = 1_090_000, now = 1_090_050, rev = 7, kind = "play"), local(130.2, playing = false), now = 90.0),
        )
    }

    @Test
    fun aGuestMayPauseForEveryoneWhenTheHostAllowsIt() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0), local(100.0), now = 0.0)
        assertEquals(listOf(send("paused", 140.0, "pause")), brain.onLocal("paused", local(140.0, playing = false), now = 40.0))
        assertEquals(emptyList<Step>(), brain.follow(local(140.0, playing = false), 40.5))
        assertEquals(
            emptyList<Step>(),
            brain.onView(room(alex, state = "paused", position = 140.0, at = 1_040_100, now = 1_040_100, rev = 6, by = alex, kind = "pause"), local(140.0, playing = false), now = 40.3),
        )
        assertEquals(listOf(send("paused", 300.0, "seek")), brain.onLocal("seeked", local(300.0, playing = false), now = 60.0))
    }

    @Test
    fun hostOnlyAGuestsPauseIsTheirOwnAndResumeCatchesUp() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0, openControl = false), local(100.0), now = 0.0)
        assertEquals(emptyList<Step>(), brain.onLocal("paused", local(120.0, playing = false), now = 20.0))
        assertEquals(emptyList<Step>(), brain.follow(local(120.0, playing = false), 50.0))
        assertEquals(listOf(seek(180.0)), brain.onLocal("resumed", local(120.0), now = 80.0))
        brain.guardUntil = 0.0
        assertEquals(listOf(banner("Only the host can skip")), brain.onLocal("seeked", local(500.0), now = 100.0))
        assertEquals(emptyList<Step>(), brain.onLocal("seeked", local(500.0), now = 101.0))
        brain.lastSeek = -1e9
        assertEquals(listOf(seek(201.0)), brain.follow(local(500.0), 101.0))
    }

    @Test
    fun aGuestWhoStopsIsNotDraggedBackUntilTheNextStart() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0, kind = "start"), null, now = 0.0)
        brain.onLocal("started", local(0.0), now = 5.0)
        assertEquals(emptyList<Step>(), brain.onLocal("stopped", local(200.0), now = 100.0))
        assertEquals(emptyList<Step>(), brain.follow(null, 101.0))
        assertEquals(
            listOf(banner("Mia started Severance"), Step.Open(ep4)),
            brain.onView(room(alex, position = 0.0, at = 1_200_000, now = 1_200_000, rev = 9, kind = "start", title = ep4), null, now = 200.0),
        )
    }

    @Test
    fun aGuestWhoPlaysSomethingElseLeavesAndATrailerChangesNothing() {
        val brain = Brain()
        brain.onView(room(alex, position = 100.0), local(100.0), now = 0.0)
        assertEquals(emptyList<Step>(), brain.onLocal("started", Local(null, null, true, 0.0), now = 5.0))
        assertEquals(listOf(Step.Leave, banner("You left the Watch Party")), brain.onLocal("started", local(0.0, title = ep3), now = 6.0))
    }

    // ---- the host leads ----

    @Test
    fun theHostSendsStartPauseResumeSeekStopAndATick() {
        val brain = Brain()
        brain.onView(room(mia, state = "waiting", position = 0.0, kind = "start", title = null, members = listOf(mia)), null, now = 0.0)
        assertEquals(listOf(send("playing", 12.0, "start", dune)), brain.onLocal("started", local(12.0), now = 10.0))
        brain.onView(room(mia, position = 12.0, at = 1_010_000, now = 1_010_000, rev = 6, kind = "start"), local(12.0), now = 10.2)
        assertEquals(emptyList<Step>(), brain.follow(local(13.0), 13.0))
        assertEquals(listOf(send("playing", 16.0, "tick")), brain.follow(local(16.0), 14.0))
        assertEquals(emptyList<Step>(), brain.follow(local(17.0), 15.0))
        assertEquals(listOf(send("playing", 21.0, "tick")), brain.follow(local(21.0), 20.0))
        assertEquals(emptyList<Step>(), brain.follow(local(22.0), 21.0))
        assertEquals(listOf(send("paused", 25.0, "pause")), brain.onLocal("paused", local(25.0, playing = false), now = 23.0))
        assertEquals(emptyList<Step>(), brain.follow(local(25.0, playing = false), 24.0))
        brain.onView(room(mia, state = "paused", position = 25.0, at = 1_023_000, now = 1_023_000, rev = 7, kind = "pause"), local(25.0, playing = false), now = 23.2)
        assertEquals(listOf(send("playing", 25.0, "play")), brain.onLocal("resumed", local(25.0), now = 60.0))
        brain.onView(room(mia, position = 25.0, at = 1_060_000, now = 1_060_000, rev = 8, kind = "play"), local(25.0), now = 60.2)
        assertEquals(listOf(send("playing", 40.0, "tick")), brain.follow(local(40.0), 80.0))
        assertEquals(emptyList<Step>(), brain.follow(local(41.0), 81.0))
        assertEquals(listOf(send("waiting", 90.0, "stop")), brain.onLocal("stopped", local(90.0), now = 130.0))
    }

    @Test
    fun aPauseAndASkipRightAfterItAreBothSent() {
        val brain = Brain()
        brain.onView(room(mia, position = 100.0), local(100.0), now = 0.0)
        assertTrue(brain.onLocal("paused", local(110.0, playing = false), now = 10.0).single() is Step.Out)
        assertEquals(listOf(send("paused", 600.0, "seek")), brain.onLocal("seeked", local(600.0, playing = false), now = 10.8))
    }

    @Test
    fun theHostFollowsAGuestsPauseAndSkip() {
        val brain = Brain()
        brain.onView(room(mia, position = 100.0, by = mia), local(100.0), now = 0.0)
        assertEquals(
            listOf(banner("Paused by Alex"), Step.Pause, seek(150.0)),
            brain.onView(room(mia, state = "paused", position = 150.0, at = 1_050_000, now = 1_050_000, rev = 6, by = alex, kind = "pause"), local(150.9), now = 50.0),
        )
        assertEquals(emptyList<Step>(), brain.onLocal("paused", local(150.9, playing = false), 50.1))
        assertEquals(
            listOf(banner("Alex skipped to 10:00"), seek(600.0), Step.Resume),
            brain.onView(room(mia, state = "playing", position = 600.0, at = 1_070_000, now = 1_070_000, rev = 7, by = alex, kind = "seek"), local(150.0, playing = false), now = 70.0),
        )
    }

    @Test
    fun theHostSaysWhereItReallyIsAFewSecondsAfterFollowingAJump() {
        val brain = Brain()
        brain.onView(room(mia, position = 100.0, by = mia), local(100.0), now = 0.0)
        brain.lastTick = 40.0
        assertEquals(
            listOf(banner("Alex skipped to 10:00"), seek(600.0)),
            brain.onView(room(mia, position = 600.0, at = 1_050_000, now = 1_050_000, rev = 6, by = alex, kind = "seek"), local(150.0), now = 50.0),
        )
        assertEquals(emptyList<Step>(), brain.follow(local(600.5), 53.0))
        assertEquals(listOf(send("playing", 601.0, "tick")), brain.follow(local(601.0), 54.0))
        assertEquals(emptyList<Step>(), brain.follow(local(602.0), 55.0))
        assertEquals(listOf(send("playing", 606.0, "tick")), brain.follow(local(606.0), 60.0))
        assertEquals(emptyList<Step>(), brain.follow(local(631.0), 85.0))
        assertEquals(listOf(send("playing", 636.0, "tick")), brain.follow(local(636.0), 90.0))
        // a guest never says where it is: only the host leads
        val guest = Brain()
        guest.onView(room(alex, position = 100.0), local(100.0), now = 0.0)
        guest.onView(room(alex, position = 600.0, at = 1_050_000, now = 1_050_000, rev = 6, by = mia, kind = "seek"), local(150.0), now = 50.0)
        val sent = listOf(54.0, 60.0, 90.0).flatMap { t -> guest.follow(local(600.0 + t - 50.0), t) }.filterIsInstance<Step.Out>()
        assertEquals(emptyList<Step>(), sent)
    }

    @Test
    fun nothingIsEverOpenedOnTheHostsBox() {
        val brain = Brain()
        assertEquals(emptyList<Step>(), brain.onView(room(mia, position = 100.0), null, now = 0.0))
        assertEquals(emptyList<Step>(), brain.follow(null, 5.0))
    }

    // ---- people come and go ----

    @Test
    fun bannersForPeopleAndTheEnd() {
        val brain = Brain()
        brain.onView(room(mia, members = listOf(mia)), local(100.0), now = 0.0)
        val sam = Member("m3", "Sam", false)
        assertTrue(banner("Sam joined") in brain.onView(room(mia, rev = 6, members = listOf(mia, sam)), local(101.0), now = 1.0))
        assertTrue(banner("Sam left") in brain.onView(room(mia, rev = 7, members = listOf(mia)), local(102.0), now = 2.0))
        assertEquals(listOf(Step.Ended), brain.onView(room(mia, rev = 8, status = "ended"), local(103.0), now = 3.0))
        assertEquals(emptyList<Step>(), brain.onLocal("paused", local(103.0, playing = false), now = 4.0))
    }

    @Test
    fun aGuestWhoBecomesHostIsToldAndOneWhoWasDroppedJoinsAgain() {
        val brain = Brain()
        brain.onView(room(alex), local(100.0), now = 0.0)
        val promoted = alex.copy(host = true)
        val steps = brain.onView(room(promoted, rev = 6, members = listOf(promoted)), local(101.0), now = 1.0)
        assertTrue(banner("Mia left") in steps && banner("You are the host now") in steps)
        assertEquals(listOf(Step.Rejoin), brain.onView(room(null, rev = 7), local(102.0), now = 2.0))
    }

    @Test
    fun theHostSwitchIsToldToGuests() {
        val brain = Brain()
        brain.onView(room(alex), local(100.0), now = 0.0)
        assertTrue(banner("Only the host can pause") in brain.onView(room(alex, rev = 6, openControl = false), local(101.0), now = 1.0))
    }

    // ---- the relay's calls ----

    private class FakeRelay : Http {
        val calls = mutableListOf<List<String>>()     // method, url, authorization, body
        var answer = HttpAnswer(200, "{}")

        override fun get(url: String, headers: Map<String, String>): HttpAnswer {
            calls += listOf("GET", url, headers["Authorization"] ?: "", "")
            return answer
        }

        override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
            calls += listOf("POST", url, headers["Authorization"] ?: "", body)
            return answer
        }
    }

    private fun roomJson(you: String, rev: Int = 5) =
        """{"v":1,"code":"KMTQXR","rev":$rev,"now":1000000,"status":"open","open_control":true,"title":${dune.json()},""" +
            """"play":{"state":"playing","position":3.0,"at":1000000,"by":"Mia","by_id":"m1","kind":"start"},""" +
            """"members":[{"id":"m1","name":"Mia","host":true}],"you":$you}"""

    @Test
    fun clientCallsAndTheTokenOnlyInTheHeader() {
        val relay = FakeRelay()
        val polls = FakeRelay()
        val client = PartyClient("https://relay.example/", http = relay, poll = polls)
        relay.answer = HttpAnswer(201, """{"token":"secret-token","room":${roomJson("""{"id":"m1","name":"Mia","host":true}""")}}""")
        val made = client.create("Mia", dune, "playing" to 3.0)
        assertEquals("KMTQXR", made.code)
        assertEquals("KMTQXR", client.code)
        assertEquals("secret-token", client.token)
        assertEquals(dune, made.title)
        assertEquals("m1", made.you?.id)
        assertEquals(listOf("POST", "https://relay.example/v1/rooms"), relay.calls.last().take(2))
        assertEquals("", relay.calls.last()[2])                               // no token yet
        assertEquals("693134", parseJson(relay.calls.last()[3]).obj?.get("title").obj?.get("tmdb").str)
        polls.answer = HttpAnswer(200, """{"room":${roomJson("""{"id":"m1","name":"Mia","host":true}""", 6)}}""")
        client.wait(5)
        val (method, url, auth) = polls.calls.last()
        assertEquals("GET" to "https://relay.example/v1/rooms/KMTQXR?rev=5&wait=20", method to url)
        assertEquals("Bearer secret-token", auth)
        assertTrue("secret-token" !in url)
        relay.answer = HttpAnswer(200, """{"room":${roomJson("""{"id":"m1","name":"Mia","host":true}""")}}""")
        client.wait(0, 0)                                                     // the first look: at once, not held
        assertTrue(relay.calls.last()[1].endsWith("?rev=0&wait=0"))
        client.play(Send("paused", 9.0, "pause"))
        assertTrue(relay.calls.last()[1].endsWith("/v1/rooms/KMTQXR/play"))
        assertEquals("pause", parseJson(relay.calls.last()[3]).obj?.get("kind").str)
        client.settings(false)
        assertEquals("""{"open_control":false}""", relay.calls.last()[3])
        client.leave()
        client.end()
        assertEquals(listOf("leave", "end"), relay.calls.takeLast(2).map { it[1].substringAfterLast('/') })
    }

    @Test
    fun clientSaysWhyACallFailed() {
        val relay = FakeRelay()
        val client = PartyClient("https://relay.example", code = "KMTQXR", http = relay, poll = relay)
        fun reason(block: () -> Unit): Pair<String, Int> = try {
            block()
            fail("no error")
            "" to 0
        } catch (e: PartyError) {
            e.reason to e.status
        }
        relay.answer = HttpAnswer(404, """{"error":"no_room"}""")
        assertEquals("no_room" to 404, reason { client.join("Alex") })
        relay.answer = HttpAnswer(403, """{"error":"host_only"}""")
        assertEquals("host_only" to 403, reason { client.play(Send("paused", 1.0, "pause")) })
        relay.answer = HttpAnswer(0, "")
        assertEquals("offline" to 0, reason { client.join("Alex") })
        relay.answer = HttpAnswer(502, "<html>")
        assertEquals("failed" to 502, reason { client.join("Alex") })
    }
}
