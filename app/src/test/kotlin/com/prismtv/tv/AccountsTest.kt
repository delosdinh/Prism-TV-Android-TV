package com.prismtv.tv

import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.tv.accounts.AccountsModel
import com.prismtv.tv.accounts.AccountsPage
import com.prismtv.tv.accounts.Worker
import com.prismtv.tv.keyboard.KeyboardModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountsTest {
    private val store = SettingsStore(MemoryBackend())
    private val said = mutableListOf<String>()
    private val motion = FocusMotion()
    private val keyboard = KeyboardModel(motion)
    private var answer: TmdbTrouble? = null
    private var closed = 0
    /** Trakt's answers, as its web service gives them (a made-up app ID and code). */
    private var approved = false
    private val web = object : Http {
        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")
        override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer = when {
            url.endsWith("/oauth/device/code") -> HttpAnswer(200, """{"device_code":"d","user_code":"CODE1234","verification_url":"https://trakt.tv/activate","expires_in":600,"interval":5}""")
            url.endsWith("/oauth/device/token") -> if (approved) HttpAnswer(200, """{"access_token":"a","refresh_token":"r","expires_in":7776000}""") else HttpAnswer(400, "")
            else -> HttpAnswer(404, "")
        }
    }
    private val pages = mutableListOf<String>()
    private var waits = 0
    private val accounts = Accounts(web, Keep({ store[it] }, { id, v -> store[id] = v }))
    private val worker = object : Worker {
        override fun launch(block: suspend Worker.() -> Unit) = kotlinx.coroutines.runBlocking { block() }
        override suspend fun <T> io(job: () -> T): T = job()
        override suspend fun pause(ms: Long) {
            // the page as it stands at each wait; the person approves on their phone after the second look
            model.signIn?.let { pages += "${it.code}|${it.status}" }
            if (++waits == 2) approved = true
        }
    }
    private val model: AccountsModel = AccountsModel(store, motion, { said += it }, { keyboard.open(it) }, { it(answer) }, { closed++ }, accounts, worker)

    private fun keys(vararg k: Nav) = k.forEach { if (keyboard.isOpen) keyboard.onKey(it) else model.onKey(it) }

    @Test
    fun keysComeFromAFileChosenOnTheBoxOrThePhoneIsSuggested() {
        var file: String? = "Trakt Client ID: 1111id1111id1111id\nFanart: fanart0123456789abcdef"
        val picking = AccountsModel(store, motion, { said += it }, { keyboard.open(it) }, { it(answer) }, { closed++ }, accounts, worker,
            pickTextFile = { answer -> answer(file); true })
        picking.importKeys()
        assertEquals("1111id1111id1111id", store["trakt_client_id"])
        assertEquals("fanart0123456789abcdef", store["fanart_api_key"])
        assertEquals("Imported: Trakt Client ID, Fanart.tv key. You can delete the file from the box now.", said.last())
        file = "nothing useful"
        picking.importKeys()
        assertEquals("No keys were recognised in that file.", said.last())
        file = null
        picking.importKeys()
        assertEquals(AccountsModel.NO_FILE, said.last())
        model.importKeys()
        assertEquals(AccountsModel.NO_PICKER, said.last())
    }

    @Test
    fun theCardsGoFourToARowUnderSyncAndAllAccounts() {
        model.open()
        keys(Nav.UP)
        assertEquals(AccountsModel.SYNC, model.at)
        keys(Nav.RIGHT)
        assertEquals(AccountsModel.ALL, model.at)
        keys(Nav.DOWN)
        assertEquals(3, model.at)
        keys(Nav.DOWN, Nav.DOWN, Nav.DOWN)
        assertEquals(11, model.at)
        keys(Nav.RIGHT)                 // the row goes round to its first card
        assertEquals(8, model.at)
        keys(Nav.LEFT)
        assertEquals(11, model.at)
        keys(Nav.BACK)
        assertEquals(1, closed)
    }

    @Test
    fun aTmdbKeyIsTypedSavedAndCheckedAndCanBeRemoved() {
        model.open()
        keys(Nav.DOWN, Nav.RIGHT)
        val tmdb = AccountsModel.SERVICES[model.at]
        assertEquals("tmdb", tmdb.id)
        assertEquals(false to "No key yet", model.state(tmdb))
        keys(Nav.OK)
        assertEquals(listOf("Type the API key…", "Type the Read Access Token…"), model.menu?.map { it.label })
        keys(Nav.OK)
        assertTrue(keyboard.isOpen)
        // the keyboard opens on g; type "gh", then Done
        keys(Nav.OK, Nav.RIGHT, Nav.OK)
        assertEquals("gh", keyboard.text)
        keys(Nav.DOWN, Nav.DOWN)
        while (keyboard.focused.label != "Done") keys(Nav.RIGHT)
        keys(Nav.OK)
        assertFalse(keyboard.isOpen)
        assertEquals("gh", store["tmdb_api_key"])
        assertEquals(true to "Key set", model.state(tmdb))
        assertEquals("TMDb accepted the key. Home fills in now.", said.last())
        keys(Nav.OK)
        assertEquals(listOf("Change the API key…", "Type the Read Access Token…", "Remove the API key", "Check the key"), model.menu?.map { it.label })
        keys(Nav.DOWN, Nav.DOWN, Nav.OK)
        assertEquals("", store["tmdb_api_key"])
        assertNull(model.menu)
    }

    @Test
    fun textTypedFromAPhoneGoesIntoTheOpenKeyboardAndDoneHandsItOver() {
        model.open()
        keys(Nav.DOWN, Nav.RIGHT, Nav.OK, Nav.OK)
        assertTrue(keyboard.isOpen)
        // Android's text box behind the keyboard: the phone's whole text, then its Done
        keyboard.replace("abc123")
        assertEquals("abc123", keyboard.text)
        keyboard.submit()
        assertFalse(keyboard.isOpen)
        assertEquals("abc123", store["tmdb_api_key"])
    }

    @Test
    fun traktAsksForTheirOwnAppIdThenSignsInWithACodeAndBecomesTheMainSource() {
        // a box whose main source was set to None (new installs read every account, combined)
        store["sync_main"] = "none"
        model.open()
        keys(Nav.RIGHT, Nav.RIGHT)
        val trakt = AccountsModel.SERVICES[model.at]
        assertEquals(false to "Needs its app ID", model.state(trakt))
        keys(Nav.OK)
        // (the add-on's 0.99.131) Sign In comes after the app ID
        assertEquals(listOf("Type its app ID (client ID)…", "Sign in to Trakt", "Check the connection"), model.menu?.map { it.label })
        keys(Nav.DOWN, Nav.OK)
        // no app of Prism TV's own: the page that walks through making one
        assertEquals(AccountsPage.SIGN_IN, model.page)
        assertEquals("Trakt needs your app ID once", model.signIn?.heading)
        assertTrue(model.signIn?.qr != null)
        keys(Nav.OK)
        assertTrue(keyboard.isOpen)
        keyboard.replace("my-own-app")
        keyboard.submit()
        // the app ID was what the sign-in waited for: the code, then approved on the phone
        assertEquals("my-own-app", store["trakt_client_id"])
        assertEquals(listOf("CODE1234|Waiting for approval…", "CODE1234|Waiting for approval…", "CODE1234|Connected."), pages)
        assertEquals("Trakt is connected.", said.last())
        assertEquals(AccountsPage.CARDS, model.page)
        assertEquals(true to "Signed in · Main source", model.state(trakt))
        assertEquals("Main source: Trakt", model.syncLine)
        // the Sync page: the main source, then a switch per account (Trakt's is always on as the main source)
        keys(Nav.UP, Nav.OK)
        assertEquals(AccountsPage.SYNC, model.page)
        assertEquals("Trakt", model.mainLabel())
        keys(Nav.OK)
        assertEquals(listOf("Trakt  ✓", "All accounts, combined", "None"), model.menu?.map { it.label })
        keys(Nav.DOWN, Nav.DOWN, Nav.OK)
        assertEquals("Main source: none · Also sent to: Trakt", model.syncLine)
        keys(Nav.BACK)
        assertEquals(AccountsPage.CARDS, model.page)
        // signing out: no longer read or sent to
        keys(Nav.DOWN, Nav.RIGHT, Nav.RIGHT, Nav.OK)
        // the app ID's rows first, then Sign Out (Sign In's place, after the app ID)
        val signOut = model.menu!!.indexOfFirst { it.label == "Sign out of Trakt" }
        assertTrue(signOut > 0)
        assertTrue(model.menu!!.take(signOut).all { "app ID" in it.label || "secret" in it.label })
        repeat(signOut) { keys(Nav.DOWN) }
        keys(Nav.OK)
        assertEquals("Trakt is disconnected.", said.last())
        assertEquals("Nothing is synced yet", model.syncLine)
    }

    @Test
    fun backOnTheKeyboardKeepsNothing() {
        model.open()
        keys(Nav.DOWN, Nav.RIGHT, Nav.RIGHT, Nav.OK, Nav.OK)
        assertTrue(keyboard.isOpen)
        keys(Nav.OK, Nav.BACK)
        assertFalse(keyboard.isOpen)
        assertEquals("", store["omdb_api_key"])
    }

    @Test
    fun theKeyboardGoesToTheNearestKeyAndShiftsOnce() {
        keyboard.open(com.prismtv.tv.keyboard.TextAsk("t") {})
        assertEquals("g", keyboard.focused.label)
        keyboard.onKey(Nav.DOWN)
        // under g (between f and g in the next row, set in half a key): v
        assertEquals("v", keyboard.focused.label)
        keyboard.onKey(Nav.DOWN)
        assertEquals("space", keyboard.focused.label)
        // back up the same column, though space is wide
        repeat(2) { keyboard.onKey(Nav.UP) }
        assertEquals("g", keyboard.focused.label)
        keyboard.onKey(Nav.UP)
        keyboard.onKey(Nav.UP)
        assertEquals(0, keyboard.row)
        keyboard.onKey(Nav.DOWN)
        keyboard.onKey(Nav.DOWN)
        keyboard.onKey(Nav.DOWN)
        while (keyboard.focused.label != "shift") keyboard.onKey(Nav.LEFT)
        keyboard.onKey(Nav.OK)
        keyboard.onKey(Nav.RIGHT)
        keyboard.onKey(Nav.OK)
        keyboard.onKey(Nav.OK)
        assertEquals("Zz", keyboard.text)
    }
}
