package com.prismtv.tv

import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.phone.PhoneAnswer
import com.prismtv.core.phone.PhoneRequest
import com.prismtv.core.phone.PhoneServer
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.tv.cc.NetState
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** The phone app on the TV's side: it runs while Prism TV is shown, its code page, and typing from the phone. */
class PhoneAppTest {
    private class FakePlatform : Platform {
        override val play = false
        override val versionName = "0.1.40"
        override fun checkForUpdate(automatic: Boolean) = false
        override fun installUpdate() = Unit
        override fun leave() = Unit
        override fun network() = NetState(NetState.Kind.ETHERNET)
        override fun openNetworkSettings() = true
        override fun openAndroidSettings() = true
        override fun powerMenu() = true
        override fun startScreensaver() = true
        override fun sleep() = true

        // the tests' own machine stands in for the box's home network
        override fun homeAddress(): InetAddress = InetAddress.getLoopbackAddress()
        var forward: () -> Boolean = { false }
        override fun comeForward(): Boolean = forward()

        override fun appLog(): String = "12-13 10:00 I Prism: asked https://addon.example/abc/manifest.json with my-own-key-123\n"

        // your own font files: a folder of the test's own; what the TV would draw in, as it is told
        val fonts: java.io.File = java.nio.file.Files.createTempDirectory("fonts").toFile().also { it.deleteOnExit() }
        var drawn = ""
        override val fontsDir get() = fonts
        override fun useFont(drawWith: String, stamp: Int) {
            drawn = drawWith
        }
    }

    private val store = SettingsStore(MemoryBackend())
    private val platform = FakePlatform()
    // pause: the music waits take no time here
    private val graph = AppGraph(store, platform, minutesNow = { 12 * 60 }, measureNet = { null }, pause = {})

    private fun waitFor(what: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!what() && System.currentTimeMillis() < until) Thread.sleep(20)
    }

    private fun ask(method: String, route: String, body: String = ""): JsonObject = send(method, route, emptyMap(), body.toByteArray())

    private fun send(method: String, route: String, query: Map<String, String>, body: ByteArray): JsonObject {
        val a: PhoneAnswer = graph.phoneApi.handle(PhoneRequest(method, route, query, emptyMap(), body))
        assertEquals(200, a.status)
        return parseJson(String(a.body)) as JsonObject
    }

    @Test
    fun yourOwnFontsComeFromThePhoneAndTheFontFollows() {
        assertEquals("Default", platform.drawn)
        val font = ByteArray(200).also { "OTTO".toByteArray().copyInto(it) }
        // not a font: refused with words, nothing kept
        val bad = send("POST", "api/font", mapOf("name" to "SF-Pro-Text-Regular.otf"), "hello".toByteArray() + ByteArray(20))
        assertFalse(bad["ok"].bool == true)
        assertTrue(platform.fonts.list()!!.isEmpty())
        // the bold one alone can't draw: the setting stays
        assertTrue(send("POST", "api/font", mapOf("name" to "SF-Pro-Display-Bold.otf"), font)["ok"].bool == true)
        assertEquals("Default", store["font_family"])
        // the regular text font: the set is chosen once, and drawn
        val got = send("POST", "api/font", mapOf("name" to "SF-Pro-Text-Regular.otf"), font)
        assertEquals("text_regular", got["slot"].str)
        assertEquals("Custom", store["font_family"])
        assertEquals("Custom", platform.drawn)
        val listed = ask("GET", "api/fonts")
        assertEquals("Custom", listed["drawn"].str)
        // taken off: back to Inter
        ask("POST", "api/fonts_clear", "{}")
        assertEquals("Default", store["font_family"])
        assertEquals("Default", platform.drawn)
        assertTrue(platform.fonts.list()!!.isEmpty())
    }

    @Test
    fun itRunsWhileShownAndTheCodePageTurnsToAccounts() {
        graph.shown(true)
        waitFor { graph.phoneRunning }
        assertTrue(graph.phoneRunning)
        graph.openSettings()
        graph.openPhone(withSwitch = false)
        assertEquals(Screen.PHONE, graph.screen)
        val page = graph.phone.page!!
        val key = store["phone_key"]
        // the secret goes after "#": a browser never sends it, the page seals every request with it
        assertEquals(PhoneServer.KEY_LENGTH, key.length)
        assertTrue(page.steps, Regex("http://127\\.0\\.0\\.1:4714\\d/#k=$key$").containsMatchIn(page.steps))
        assertEquals(listOf("Done", "Accounts on the phone"), page.buttons.map { it.label })
        graph.onKey(Nav.UP)                     // round to the last button
        graph.onKey(Nav.OK)
        assertTrue(graph.phone.page!!.steps.endsWith("/#k=$key&setup"))
        assertEquals("Phone app home", graph.phone.page!!.buttons.last().label)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.SETTINGS, graph.screen)
        // behind other apps and the screensaver it stays on (Keep it on behind other apps, on by default)...
        graph.shown(false)
        Thread.sleep(300)
        assertTrue(graph.phoneRunning)
        // ...and with that off, it stops when Prism TV leaves the screen
        store["phone_behind"] = "false"
        graph.shown(true)
        graph.shown(false)
        waitFor { !graph.phoneRunning }
        assertFalse(graph.phoneRunning)
    }

    @Test
    fun behindTheScreensaverWhatChangesTheScreenBringsPrismTvForwardFirst() {
        var asked = 0
        platform.forward = { asked++; graph.shown(true); true }
        graph.shown(true)
        graph.shown(false)
        // looking needs no screen; the remote does: Prism TV is brought forward, then the key goes to it
        assertEquals(0, asked.also { ask("GET", "api/now") })
        assertTrue(ask("POST", "api/remote", """{"key":"home"}""")["ok"].bool == true)
        assertEquals(1, asked)
        assertEquals(Screen.HOME, graph.screen)
        // when it can't come forward, the phone is told why
        graph.shown(false)
        platform.forward = { false }
        val no = ask("POST", "api/remote", """{"key":"home"}""")
        assertFalse(no["ok"].bool == true)
        assertTrue(no["error"].str, no["error"].str.startsWith("Prism TV couldn’t come forward"))
        graph.shown(true)
    }

    @Test
    fun theControlCentresPillTurnsItOnAndOff() {
        store["phone_app"] = "false"
        graph.shown(true)
        graph.openControlCentre()
        graph.openPhone(withSwitch = true)
        assertEquals("true", store["phone_app"])
        waitFor { graph.phoneRunning }
        assertEquals(listOf("Done", "Turn Off", "Accounts on the phone"), graph.phone.page!!.buttons.map { it.label })
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.OK)
        assertEquals("false", store["phone_app"])
        assertEquals(Screen.CONTROL_CENTRE, graph.screen)
        waitFor { !graph.phoneRunning }
        assertFalse(graph.phoneRunning)
    }

    @Test
    fun shareTheLogShowsTheMaskedLogsCodeAndThePhoneGetsItMasked() {
        store["phone_app"] = "false"
        store["tmdb_api_key"] = "my-own-key-123"
        graph.shown(true)
        graph.openSettings()
        graph.shareLog()
        assertEquals("true", store["phone_app"])                 // turned on for it, Turn Off offered
        waitFor { graph.phoneRunning }
        graph.phone.refresh()
        val page = graph.phone.page!!
        assertEquals("Your log, private parts masked", page.heading)
        assertTrue(page.steps, page.steps.endsWith("&log"))
        assertEquals(listOf("Done", "Turn Off"), page.buttons.map { it.label })
        val log = String(graph.phoneApi.handle(PhoneRequest("GET", "log", emptyMap(), emptyMap(), ByteArray(0))).body)
        assertTrue(log, log.startsWith("Prism TV: the app's log"))
        assertFalse(log, "my-own-key-123" in log || "addon.example" in log)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.SETTINGS, graph.screen)
        graph.shown(false)
        waitFor { !graph.phoneRunning }
    }

    @Test
    fun theFirstStartChecksTheTvAndBoxThenWelcomes() {
        graph.shown(true)
        waitFor { graph.phoneRunning }
        graph.welcomeAtStart()
        // the first time: Check this TV and box first, its last row leading on
        assertEquals(Screen.HOME, graph.screen)
        assertTrue(graph.pop.isOpen)
        assertEquals("This TV and box", graph.pop.heading)
        assertEquals("Next", graph.pop.rows.last().words)
        graph.onKey(Nav.OK)
        // then the welcome
        assertEquals(Screen.PHONE, graph.screen)
        graph.phone.refresh()
        assertEquals("Welcome to Prism TV", graph.phone.page!!.heading)
        assertEquals("true", store["first_caps_check"])
        graph.shown(false)
        waitFor { !graph.phoneRunning }
    }

    @Test
    fun theFirstStartsCheckLeadsOnWithBackToo() {
        graph.welcomeAtStart()
        assertEquals("This TV and box", graph.pop.heading)
        graph.onKey(Nav.BACK)
        assertEquals(Screen.PHONE, graph.screen)
    }

    @Test
    fun theWelcomeComesOnceAStartWithoutATmdbKeyAndSaysWhatWasSaved() {
        // no watch history source picked (new installs start on all accounts combined, Trung 21 Dec 2026)
        store["sync_main"] = "none"
        // Check this TV and box came at the first start already
        store["first_caps_check"] = "true"
        graph.shown(true)
        waitFor { graph.phoneRunning }
        graph.welcomeAtStart()
        assertEquals(Screen.PHONE, graph.screen)
        graph.phone.refresh()
        val page = graph.phone.page!!
        assertEquals("Welcome to Prism TV", page.heading)
        assertTrue(page.steps, page.steps.endsWith("&setup"))
        assertEquals(listOf("Done", "Type a key"), page.buttons.map { it.label })
        // pasted on the phone: the page says so
        store["mdblist_api_key"] = "abc"
        graph.settingsChanged()
        assertEquals("Saved: MDBList", graph.phone.page!!.status)
        // Type a key with the remote: TMDb's short key goes in its own setting
        graph.onKey(Nav.DOWN)
        graph.onKey(Nav.OK)
        assertTrue(graph.pop.isOpen)
        graph.onKey(Nav.OK)
        assertTrue(graph.keyboard.isOpen)
        graph.keyboard.type("0123456789abcdef0123456789abcdef")
        graph.keyboard.submit()
        assertEquals("0123456789abcdef0123456789abcdef", store["tmdb_api_key"])
        assertEquals("Saved: TMDb, MDBList", graph.phone.page!!.status)
        // Done: no source for the watch history yet, so the add-on's question
        graph.onKey(Nav.UP)
        graph.onKey(Nav.OK)
        assertEquals(Screen.HOME, graph.screen)
        assertTrue(graph.pop.isOpen)
        assertEquals(listOf("Open", "Later"), graph.pop.rows.map { it.words })
        graph.onKey(Nav.BACK)
        // once a start
        store["tmdb_api_key"] = ""
        graph.welcomeAtStart()
        assertEquals(Screen.HOME, graph.screen)
        graph.shown(false)
        waitFor { !graph.phoneRunning }
    }

    @Test
    fun aBackupSavedOnThePhoneComesBackWhole() {
        store["appearance"] = "dark"
        store["tmdb_api_key"] = "my-key"
        store["phone_key"] = "boxkey000000"
        val file = graph.phoneApi.handle(PhoneRequest("GET", "backup", emptyMap(), emptyMap(), ByteArray(0)))
        assertTrue(file.fileName.startsWith("prismtv-backup-"))
        val text = String(file.body)
        assertFalse(text.contains("boxkey000000"))          // the box's own key stays with the box
        store["appearance"] = "light"
        store["mdblist_api_key"] = "later"
        val r = ask("POST", "api/restore", text)
        assertTrue(r["ok"].bool == true)
        assertEquals("dark", store["appearance"])
        assertEquals("my-key", store["tmdb_api_key"])
        assertEquals("", store["mdblist_api_key"])
        assertEquals("boxkey000000", store["phone_key"])
        assertFalse(ask("POST", "api/restore", "{\"settings\": {}}")["ok"].bool == true)
    }

    @Test
    fun thePhoneTypesIntoTheKeyboardButNeverReadsAPassword() {
        var typed = ""
        graph.keyboard.open(TextAsk("Server address", "http://", done = { typed = it }))
        val k = ask("GET", "api/keyboard")
        assertTrue(k["open"].bool == true)
        assertEquals("http://", k["text"].str)
        assertEquals("Server address", k["title"].str)
        ask("POST", "api/type", """{"text":"http://jelly.local","done":true}""")
        assertEquals("http://jelly.local", typed)
        assertFalse(ask("GET", "api/keyboard")["open"].bool == true)

        graph.keyboard.open(TextAsk("Password", "hunter2", secret = true, done = {}))
        assertEquals("", ask("GET", "api/keyboard")["text"].str)
    }

    @Test
    fun thePhoneIsTheRemoteAndSaysWhatThePlayerPlays() {
        graph.openSettings()
        assertEquals("settings", ask("GET", "api/now")["screen"].str)
        assertEquals("none", ask("GET", "api/now")["kind"].str)
        // only the remote's own buttons are taken
        assertFalse(ask("POST", "api/remote", """{"key":"power"}""")["ok"].bool == true)
        assertTrue(ask("POST", "api/remote", """{"key":"home"}""")["ok"].bool == true)
        assertEquals(Screen.HOME, graph.screen)
        // a box that can't change its volume says so
        assertFalse(ask("POST", "api/volume", """{"step":1}""")["ok"].bool == true)
        // a song: the phone's Now Playing, and its buttons
        graph.openSampleMusic("home")
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.RIGHT)
        graph.onKey(Nav.OK)
        val now = ask("GET", "api/now")
        assertEquals("music", now["kind"].str)
        assertEquals(graph.music.player.now!!.title, now["title"].str)
        val after = ask("POST", "api/control", """{"do":"next"}""")
        assertEquals(graph.music.player.now!!.title, after["title"].str)
        assertFalse(now["title"].str == after["title"].str)
        assertFalse(ask("POST", "api/control", """{"do":"explode"}""")["ok"].bool == true)
        ask("POST", "api/control", """{"do":"stop"}""")
        assertEquals("none", ask("GET", "api/now")["kind"].str)
    }

    @Test
    fun thePhonesMusicTabPlaysOnTheTvAndChangesUpNext() {
        graph.openSampleMusic("home")
        // Listen Now as the TV's, its songs with what plays them (never the stream they played from)
        val home = ask("GET", "api/music/home")
        val rows = home["rows"].arr.map { it as JsonObject }
        assertEquals(graph.music.page.rows.first().title, rows.first()["title"].str)
        val albums = rows.first { r -> r["items"].arr.any { (it as JsonObject)["kind"].str == "album" } }["items"].arr
        val album = albums.first() as JsonObject
        val opened = ask("POST", "api/music/open", """{"item":$album}""")
        val songs = opened["songs"].arr
        assertTrue(songs.size > 3)
        assertTrue(songs.none { (it as JsonObject).containsKey("stream_url") })
        // a song tapped plays on the TV from there, and Now Playing opens on it
        val played = ask("POST", "api/music/play", """{"items":$songs,"at":1}""")
        assertTrue(played["ok"].bool == true)
        assertEquals((songs[1] as JsonObject)["id"].str, graph.music.player.now!!.id)
        assertEquals(Screen.NOW_PLAYING, graph.screen)
        // Up Next from the phone: swipe left takes a song out, swipe right likes it
        val q = ask("GET", "api/music/queue")
        val up = q["up"].arr.map { it as JsonObject }
        val first = up[0]
        val after = ask("POST", "api/music/queue", """{"do":"remove","i":0,"key":${first["key"]}}""")
        assertFalse(after["up"].arr.any { (it as JsonObject)["key"] == first["key"] })
        val second = after["up"].arr[0] as JsonObject
        val liked = ask("POST", "api/music/queue", """{"do":"like","i":0,"key":${second["key"]}}""")
        assertTrue((liked["up"].arr[0] as JsonObject)["liked"].bool == true)
        assertTrue(graph.music.library.load().songs.any { it.key == second["key"].str })
        // a place that changed meanwhile: the song is found by its key
        val third = liked["up"].arr[2] as JsonObject
        ask("POST", "api/music/queue", """{"do":"jump","i":0,"key":${third["key"]}}""")
        assertEquals(third["id"].str, graph.music.player.now!!.id)
        // a link that is no playlist: the TV says so
        assertTrue(ask("POST", "api/music/import", """{"link":"https://example.com/nothing"}""")["ok"].bool == true)
        assertEquals("That is not a Spotify, YouTube or Deezer playlist link.", ask("GET", "api/music/import")["note"].str)
        // the library's playlists
        assertTrue(send("GET", "api/music/shelf", mapOf("what" to "playlists"), ByteArray(0)).containsKey("items"))
    }
}
