package com.prismtv.tv

import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.settings.MemoryBackend
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.accounts.AccountsModel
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
    private val model = AccountsModel(store, motion, { said += it }, { keyboard.open(it) }, { it(answer) }, { closed++ })

    private fun keys(vararg k: Nav) = k.forEach { if (keyboard.isOpen) keyboard.onKey(it) else model.onKey(it) }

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
        keys(Nav.RIGHT)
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
    fun backOnTheKeyboardKeepsNothingAndSignInsSayTheyComeLater() {
        model.open()
        keys(Nav.RIGHT, Nav.RIGHT, Nav.OK)
        assertEquals("Signing in to Trakt comes in a later step.", said.last())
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
