package com.prismtv.tv.phone

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.accounts.QrCode
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.accounts.CardAction
import com.prismtv.tv.accounts.SignInPage

/**
 * "Prism TV on your phone" (the add-on's phone.show_qr): the code to scan and the address, on the sign-in page's
 * layout. Its button turns the code to the phone app's Accounts page and back; from the Control Centre it also has
 * Turn Off. Done (focused first, as the skin's) or Back closes it.
 */
class PhoneModel(
    private val motion: FocusMotion,
    /** The phone app's address now ("http://ip:port/key/"), "" when it isn't running. */
    private val address: () -> String,
    private val turnOff: () -> Unit,
    private val close: () -> Unit,
    /** A setting's value (the welcome says what has been saved). */
    private val read: (String) -> String = { "" },
    /** The welcome's Type a key (link.type_keys). */
    private val typeKey: () -> Unit = {},
) {
    var page by mutableStateOf<SignInPage?>(null)
        private set

    var at by mutableIntStateOf(0)
        private set

    private var setup = false
    private var switch = false
    private var log = false

    /** The welcome (actions.first_run): open while no TMDb key is set at a start. */
    var welcome = false
        private set
    private var before: Map<String, String> = emptyMap()

    /** [withSwitch]: from the Control Centre's Phone pill, with Turn Off. */
    fun open(withSwitch: Boolean) {
        setup = false
        log = false
        welcome = false
        switch = withSwitch
        at = 0
        build()
    }

    /**
     * Share the log (Settings › System › Help and diagnostics): the QR code of the app's log, masked, on the phone app's
     * server (the add-on's sharelog.share). [withSwitch]: the phone app was turned on for it (Turn Off is offered).
     */
    fun openLog(withSwitch: Boolean) {
        setup = false
        log = true
        welcome = false
        switch = withSwitch
        at = 0
        build()
    }

    /**
     * The welcome (link.phone_setup "Welcome to Prism TV"): the code to the phone app's Accounts page, what has been
     * saved since it opened, and Type a key for the remote. Done or Back closes it.
     */
    fun openWelcome() {
        setup = true
        log = false
        switch = false
        welcome = true
        before = com.prismtv.core.settings.FirstRun.snapshot(read)
        at = 0
        build()
    }

    /** What was saved since the welcome opened (its status line). */
    fun saved(): List<String> = if (welcome) com.prismtv.core.settings.FirstRun.saved(before, read) else emptyList()

    /** The address may come a moment after the phone app was switched on: the page follows. */
    fun refresh() {
        if (page != null) build()
    }

    private fun build() {
        val where = address()
        if (welcome) {
            val names = saved()
            val status = if (names.isEmpty()) "" else "Saved: " + names.joinToString(", ")
            val buttons = listOf(CardAction("Done") { close() }, CardAction("Type a key") { typeKey() })
            page = if (where.isEmpty()) {
                SignInPage(com.prismtv.core.settings.FirstRun.HEADING, WELCOME_OFF, status = status, buttons = buttons)
            } else {
                val link = "$where#setup"
                SignInPage(com.prismtv.core.settings.FirstRun.HEADING, WELCOME_STEPS + link, qr = runCatching { QrCode.of(link) }.getOrNull(), status = status, buttons = buttons)
            }
            at = at.coerceIn(0, buttons.size - 1)
            return
        }
        if (where.isEmpty()) {
            page = SignInPage(HEADING, NOT_RUNNING, buttons = listOf(CardAction("Done") { close() }))
            at = 0
            return
        }
        if (log) {
            val url = where + "log"
            val buttons = buildList {
                add(CardAction("Done") { close() })
                if (switch) add(CardAction("Turn Off") { turnOff() })
            }
            page = SignInPage(LOG_HEADING, LOG_STEPS + url, qr = runCatching { QrCode.of(url) }.getOrNull(), buttons = buttons)
            at = at.coerceIn(0, buttons.size - 1)
            return
        }
        val link = if (setup) "$where#setup" else where
        val buttons = buildList {
            add(CardAction("Done") { close() })
            if (switch) add(CardAction("Turn Off") { turnOff() })
            add(CardAction(if (setup) "Phone app home" else "Accounts on the phone") { turn() })
        }
        page = SignInPage(HEADING, (if (setup) SETUP_STEPS else HOME_STEPS) + link, qr = runCatching { QrCode.of(link) }.getOrNull(), buttons = buttons)
        at = at.coerceIn(0, buttons.size - 1)
    }

    private fun turn() {
        setup = !setup
        build()
    }

    /** Up and Down go round the buttons; OK presses; Back closes. */
    fun onKey(k: Nav): Boolean {
        val p = page ?: return false
        val n = p.buttons.size
        when (k) {
            Nav.UP -> {
                at = (at - 1 + n) % n
                motion.moved(0f, -1f)
            }
            Nav.DOWN -> {
                at = (at + 1) % n
                motion.moved(0f, 1f)
            }
            Nav.OK -> p.buttons.getOrNull(at)?.run?.invoke()
            Nav.BACK -> close()
            else -> Unit
        }
        return true
    }

    companion object {
        const val HEADING = "Prism TV on your phone"
        const val HOME_STEPS = "Scan with a phone on the same Wi-Fi. Arrange rows, paste keys, browse and play on the TV, and " +
            "see your viewing stats. It works while Prism TV is open.\n\nOr open "
        const val SETUP_STEPS = "Scan with a phone on the same Wi-Fi. The phone app opens on its Accounts page: paste your keys " +
            "and links, and tap Sign In for Nuvio, Trakt and Simkl.\n\nOr open "
        const val LOG_HEADING = "Your log, private parts masked"
        const val LOG_STEPS = "Scan with a phone on the same Wi-Fi: the log opens with links, keys and places already masked. " +
            "Save it or send it on from there.\n\nOr open "
        const val WELCOME_STEPS = "Scan with a phone on the same Wi-Fi. The Prism TV app opens on your phone: paste your keys " +
            "and links, and tap Sign In for Nuvio, Trakt and Simkl.\n\nKeep it: it is always in Settings › Accounts › Open the " +
            "phone app, for arranging rows, browsing and playing, and your viewing stats.\n\nOr open "
        const val WELCOME_OFF = "Titles, pictures and rows come from TMDb: add your own key. Type it with the remote, or switch " +
            "on Settings › Accounts › Phone app to paste it from your phone (on the same Wi-Fi)."
        const val NOT_RUNNING = "The phone app isn’t running: the box has no address on a home network (Wi-Fi or Ethernet)."
    }
}
