package com.prismtv.tv.phone

import com.prismtv.core.phone.PhoneAnswer
import com.prismtv.core.phone.PhoneServer
import com.prismtv.core.settings.SettingsStore
import java.net.InetAddress
import java.util.concurrent.Executors

/**
 * Runs the phone app's server while Prism TV is on the screen and Settings › Accounts › Phone app is on (the add-on's
 * phone.follow; Kodi's runs as long as Kodi does, but Prism TV can't come forward by itself from behind another app,
 * so here it runs while it is open, and while the phone plays a film from the box). It listens on the box's home-network address; the address's key is kept in the
 * settings, so a phone that scanned the code once finds the box again. Starting and stopping happen on a thread of
 * their own.
 */
class PhoneHost(
    private val store: SettingsStore,
    /** The box's address on its home network (Wi-Fi or Ethernet), null when it has none. */
    private val homeAddress: () -> InetAddress?,
    private val api: PhoneApi,
    private val log: (String) -> Unit = {},
    /** Watch here's films, fetched by the phone's own player (GET /watch/<token>/…; core WatchHere.answer). */
    private val watch: ((path: String, range: String?) -> Pair<PhoneAnswer, List<Pair<String, String>>>?)? = null,
    /** Called on the host's thread when the address changed (started, stopped or moved). */
    private val changed: () -> Unit = {},
    /** True while the phone plays a film from the box (Watch here): the server stays on when Prism TV goes behind. */
    private val keepRunning: () -> Boolean = { false },
) {
    private val key: String
        get() = store[KEY]

    private val server = PhoneServer({ key }, api::handle, log = log, media = watch)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "PrismPhoneHost").apply { isDaemon = true } }

    /** The address for the code ("http://ip:port/#k=secret"), "" when it isn't running. */
    val link: String get() = server.link

    val running: Boolean get() = server.running

    private var wanted: Boolean? = null

    /**
     * Runs or stops as the setting and [shown] say (call on the main thread: the key is made there). Nothing is done
     * when neither changed, unless [recheck] (the box's address may have changed: a new one restarts it there).
     */
    fun follow(shown: Boolean, recheck: Boolean = false) {
        val want = (shown || keepRunning()) && store.bool(SETTING)
        if (!recheck && want == wanted) return
        wanted = want
        // (a secret from before the requests were sealed is replaced: phones scan the code once more)
        if (want && PhoneServer.isOld(key)) store[KEY] = PhoneServer.newKey()
        worker.execute {
            val before = server.link
            if (want) {
                val at = runCatching { homeAddress() }.getOrNull()
                if (at == null) server.stop() else server.start(at)
            } else {
                server.stop()
            }
            if (before != server.link) changed()
        }
    }

    companion object {
        const val SETTING = "phone_app"
        /** Keeps the phone app on behind other apps and the screensaver (Prism TV stays running for it). */
        const val BEHIND = "phone_behind"
        /** The address's key (never shown in Settings, never logged). */
        const val KEY = "phone_key"
    }
}
