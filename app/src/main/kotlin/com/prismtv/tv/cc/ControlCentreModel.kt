package com.prismtv.tv.cc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.music.MusicItem
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.weather.Weather
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/** What the network pill shows: wired, Wi-Fi with its signal (1 to 3 arcs), or nothing. */
data class NetState(val kind: Kind, val bars: Int = 3) {
    enum class Kind { ETHERNET, WIFI, NONE }

    val connected: Boolean get() = kind != Kind.NONE
    val title: String get() = when (kind) {
        Kind.ETHERNET -> "Ethernet"
        Kind.WIFI -> "Wi-Fi"
        Kind.NONE -> "Network"
    }
    val subtitle: String get() = if (connected) "Connected" else "Not Connected"
}

/** The Control Centre's controls, as the Kodi skin lays them out (gen_skin.control_centre). */
enum class CcItem {
    /** The line above: Prism TV's Settings (the small round button) and the profile picture. */
    SETTINGS, PROFILE,

    /** Power, two pills tall, beside the network pill over Do Not Disturb. */
    POWER, NETWORK, DND,

    /** Phone beside Sleep Timer. */
    PHONE, SLEEP,

    /** The four circles: refresh, interface sounds, the screensaver, Android's settings. */
    REFRESH, SOUNDS, SAVER, ANDROID,

    /**
     * Now Playing's card under the circles while something plays (the skin's CC_PLAYING): [NP_ART] is the whole card,
     * in focus first (OK opens Now Playing, or the film); then Previous, Play / Pause, Stop and Next in a row under the
     * song's words and its bar (the Kodi add-on's 0.99.124, Trung's ask of 25 Dec 2026: "the whole card should be
     * focused ... Navigation down from the focus card puts you on the first control button ... rail style").
     */
    NP_ART, NP_PREV, NP_PLAY, NP_STOP, NP_NEXT,

    /**
     * The weather's card under the circles (or Now Playing), over Watch Party (the skin's 9245: the weather now, its
     * place and the next days; 9246, the short card, while there is none yet). Not there with the weather off.
     */
    WEATHER,

    /** Watch Party, a wide pill under the circles (the skin's 9247: join with a code, or the party's page). */
    PARTY,

    /**
     * The notifications under Watch Party (the skin's 9280..9299): Clear All (the small x beside their heading that
     * opens into a pill in focus), a notification's card ([ControlCentreModel.noteAt] says which), and its Clear box
     * (Left or Right on the card slides it aside and shows it).
     */
    CLEAR_ALL, NOTE, NOTE_CLEAR;

    val circle: Boolean get() = this == REFRESH || this == SOUNDS || this == SAVER || this == ANDROID

    /** Part of Now Playing's card. */
    val onCard: Boolean get() = this == NP_ART || this == NP_PREV || this == NP_PLAY || this == NP_STOP || this == NP_NEXT
}

/** A notification's row: "Show  ·  S1 E2", when (Today, Out now, Sat 19 Dec), its picture; [key] says which. */
data class CcNote(val key: String, val title: String, val whenText: String, val picture: String)

/** What the Control Centre's Now Playing card shows and does: the music playing, or a film playing on behind the pages. */
interface CcNowPlaying {
    /** The song playing; null: nothing plays and no card shows. */
    val song: MusicItem?
    val playing: Boolean
    val positionMs: Long
    val durationMs: Long
    fun previous()
    fun toggle()
    fun stop()
    fun next()

    /** OK on the cover: the Control Centre closes and Now Playing opens. */
    fun open()

    /** A film or an episode plays behind the pages (not a song): the side buttons go back and forward 10 seconds. */
    val film: Boolean get() = false

    /** A live channel plays behind the pages: no bar or length (it has none), a TV for its picture. */
    val live: Boolean get() = false
}

/**
 * Prism TV's own Control Centre, over Home (Trung, 9 Dec 2026: "it should open within the app", not the launcher's).
 * The Kodi skin's (his sketch at Apple TV's sizes, HANDOFF section 7): every row goes round on Left and Right, Up and
 * Down go to what stands above and below, Back closes it. What only the launcher can do (Power's menu, putting the
 * TV to sleep) it asks of the launcher through [ask].
 */
class ControlCentreModel(
    private val store: SettingsStore,
    private val motion: FocusMotion,
    private val ask: Asks,
    private val say: (String) -> Unit,
    private val close: () -> Unit,
    private val openSettings: () -> Unit,
    /** The Watch Party pill: join a party with its six letters, or the party's page while in one. */
    private val watchParty: () -> Unit = {},
    /** In a Watch Party: its code and how many watch ("KMT QXR  ·  3 watching"); null in none. */
    private val partyLine: () -> String? = { null },
    /** The first circle: every row loads again now (actions.refresh_rows). */
    private val refreshRows: () -> Unit = {},
    /** The music playing, for Now Playing's card (null: no card). */
    private val music: CcNowPlaying? = null,
    /** The Phone pill: the phone app's code (turning it on first), with Turn Off. */
    private val phone: () -> Unit = {},
    /** The phone app is running (the pill says On, its icon blue). */
    private val phoneOn: () -> Boolean = { false },
    /** The profile picture: who is watching (switch, add, change). */
    private val profiles: () -> Unit = {},
    /** The picture of the profile in use ("preset:<n>"; empty: the plain one). */
    private val avatar: () -> String = { "" },
    /** The weather's card: false with the weather off (Settings › System › Weather). */
    private val weatherShown: () -> Boolean = { false },
    /** OK on the weather's card (the skin's Weather page; the place where there is no weather yet). */
    private val openWeather: () -> Unit = {},
    /** The weather now and the next days; null while there is none yet (the short card). */
    private val weatherNow: () -> Weather? = { null },
    /** Temperatures in Fahrenheit (Settings › System › Temperature). */
    private val fahrenheitNow: () -> Boolean = { false },
    /** The notifications (new and coming-this-week episodes of the shows you watch), all of them. */
    private val notesNow: () -> List<CcNote> = { emptyList() },
    /** OK on a notification: its show's page. */
    private val openNote: (CcNote) -> Unit = {},
    /** OK on its Clear box: it goes, and stays away. */
    private val clearNote: (CcNote) -> Unit = {},
    /** OK on Clear All. */
    private val clearAll: () -> Unit = {},
    /**
     * OK on Sleep Timer while it is off: the times to pick from (the skin's sleep_timer: 5 minutes to 2 hours, then
     * Custom…); the one picked comes back through [startSleep].
     */
    private val sleepMenu: () -> Unit = {},
    /**
     * The network panel (the launcher's, Trung's pick of 1 Jan 2027): OK on the Network pill opens it over the column;
     * null, or a box that cannot read its network: Android's network settings as before.
     */
    val netPanel: NetPanel? = null,
) {
    /** Every notification (the bell counts them all); the first [ROWS] stand under Watch Party. */
    val notes: List<CcNote> get() = notesNow()

    /** The rows there are (the skin's nine at most). */
    val noteRows: Int get() = minOf(notes.size, ROWS)

    /** The notification in focus, or whose Clear box is (0 = the first). */
    var noteAt by mutableIntStateOf(0)
        private set

    /** The weather's card stands under the circles (or Now Playing). */
    val weatherCard: Boolean get() = weatherShown()

    val weather: Weather? get() = weatherNow()
    val fahrenheit: Boolean get() = fahrenheitNow()

    /** The picture of the profile in use, for the line above. */
    val face: String get() = avatar()

    /** The phone app is running: the Phone pill says On. */
    val phoneRunning: Boolean get() = phoneOn()

    /** What the Control Centre asks of the box. */
    interface Asks {
        fun network(): NetState
        fun openNetworkSettings(): Boolean

        /** The network panel's details (signal, band, addresses); false: the box cannot read them, the panel stays shut. */
        fun canReadNetwork(): Boolean = false

        /** The network as Android tells it (blocking: called away from the main thread). */
        fun netDetails(): com.prismtv.core.net.NetDetails = com.prismtv.core.net.NetDetails.Offline
        fun openAndroidSettings(): Boolean

        /** The launcher's power menu; false when the launcher cannot show it from here. */
        fun powerMenu(): Boolean

        /** The screensaver (the launcher's, else Android's own). */
        fun startScreensaver(): Boolean

        /** The TV to sleep (the launcher's), else the screensaver. */
        fun sleep(): Boolean
    }

    var focus by mutableStateOf(CcItem.POWER)
        private set

    var net by mutableStateOf(NetState(NetState.Kind.NONE))
        private set

    /** The network panel is open over the column (its two buttons take the keys). */
    var netOpen by mutableStateOf(false)
        private set

    /** The panel's button in focus: Test Speed (0) or Network Settings (1). */
    var netButton by mutableIntStateOf(0)
        private set

    /** Sleep Timer: minutes chosen (0: off) and when it ends ([FocusMotion.now] ms; 0: not running). */
    var sleepMinutes by mutableIntStateOf(0)
        private set
    var sleepEnds by mutableLongStateOf(0L)
        private set

    val dnd: Boolean get() = store.bool(DND_ID)

    /** The Watch Party pill's second line, and whether a party is on (its symbol blue). */
    val party: String? get() = partyLine()
    val sounds: Boolean get() = store.bool(SOUNDS_ID)

    /** Now Playing's card: what plays, or null while nothing does. */
    val nowPlaying: CcNowPlaying? get() = music?.takeIf { it.song != null }

    /** The card's button last in focus (the skin's grouplist 9260 keeps it); Previous at first. */
    private var lastButton = CcItem.NP_PREV

    /**
     * Opened from the bar or the capsule: Power in focus ([at]: the profile's ring when Up from the content beside the
     * side menu opens it, the skin's 9241), the network looked at afresh.
     */
    fun open(at: CcItem = CcItem.POWER) {
        if (netOpen) closeNet()
        focus = at
        noteAt = 0
        lastButton = CcItem.NP_PREV
        refreshNetwork()
    }

    /** The music stopped while the card was in focus: the first circle, the control above it, takes the focus. */
    fun cardGone() {
        if (focus.onCard && nowPlaying == null) focus = CcItem.REFRESH
        if (focus == CcItem.WEATHER && !weatherCard) focus = CcItem.PARTY
        val rows = noteRows
        if ((focus == CcItem.NOTE || focus == CcItem.NOTE_CLEAR) && noteAt >= rows) {
            if (rows > 0) {
                focus = CcItem.NOTE
                noteAt = rows - 1
            } else focus = CcItem.POWER
        }
        if (focus == CcItem.CLEAR_ALL && rows == 0) focus = CcItem.POWER
    }

    fun refreshNetwork() {
        net = runCatching { ask.network() }.getOrDefault(NetState(NetState.Kind.NONE))
    }

    /** Minutes left on the Sleep Timer, rounded up (0: off). */
    fun sleepLeft(now: Long = FocusMotion.now()): Int =
        if (sleepEnds == 0L) 0 else (((sleepEnds - now).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()

    /** The circles' caption under them (the skin's PTCCHint), for the circle in focus. */
    val hint: String?
        get() = when (focus) {
            CcItem.REFRESH -> "Refresh the rows"
            CcItem.SOUNDS -> if (sounds) "Interface sounds: On" else "Interface sounds: Off"
            CcItem.SAVER -> "Screensaver"
            CcItem.ANDROID -> "Android settings"
            else -> null
        }

    /** OK on the Network pill: the panel unfolds out of it, Test Speed in focus, the network read afresh. */
    fun openNet() {
        val panel = netPanel ?: return
        netOpen = true
        netButton = 0
        panel.open()
    }

    /** Back on the panel, or the Control Centre gone: it folds into the pill again, a speed test stops. */
    fun closeNet() {
        netOpen = false
        netPanel?.closed()
    }

    /**
     * The panel's keys (the launcher's): Left and Right move between Test Speed and Network Settings, OK presses, Back
     * folds it away, Menu closes the Control Centre too.
     */
    private fun netKey(k: Nav) {
        val panel = netPanel ?: return
        when (k) {
            Nav.BACK -> closeNet()
            Nav.MENU -> {
                closeNet()
                close()
            }
            Nav.LEFT, Nav.RIGHT -> {
                val to = if (k == Nav.LEFT) 0 else 1
                if (to == netButton) motion.bumped(if (k == Nav.LEFT) -1f else 1f, 0f) else {
                    netButton = to
                    motion.moved(if (k == Nav.LEFT) -1f else 1f, 0f)
                }
            }
            Nav.UP, Nav.DOWN -> motion.bumped(0f, if (k == Nav.UP) -1f else 1f)
            Nav.OK -> if (netButton == 0) panel.toggleSpeedTest() else if (!ask.openNetworkSettings()) say("Android’s network settings didn’t open.")
            else -> Unit
        }
    }

    fun onKey(k: Nav): Boolean {
        if (netOpen) {
            netKey(k)
            return true
        }
        when (k) {
            // Back on a Clear box: back to its card (the skin's onback); elsewhere the Control Centre closes
            Nav.BACK -> if (focus == CcItem.NOTE_CLEAR) focus = CcItem.NOTE else close()
            Nav.MENU -> close()
            Nav.OK -> {
                cardGone()
                press(focus)
            }
            Nav.UP, Nav.DOWN, Nav.LEFT, Nav.RIGHT -> {
                cardGone()
                val (to, row) = noteKey(focus, noteAt, k, noteRows) ?: (next(focus, k, nowPlaying != null, lastButton, weatherCard) to noteAt)
                if (to.onCard && to != CcItem.NP_ART) lastButton = to
                val (dx, dy) = when (k) {
                    Nav.UP -> 0f to -1f
                    Nav.DOWN -> 0f to 1f
                    Nav.LEFT -> -1f to 0f
                    else -> 1f to 0f
                }
                if (to == focus && row == noteAt) motion.bumped(dx, dy) else {
                    focus = to
                    noteAt = row
                    motion.moved(dx, dy)
                }
            }
            else -> Unit
        }
        return true
    }

    /** Every half minute while Prism TV is open: the Sleep Timer's end. */
    fun tick(now: Long = FocusMotion.now()) {
        if (sleepEnds != 0L && now >= sleepEnds) {
            sleepMinutes = 0
            sleepEnds = 0L
            ask.sleep()
        }
    }

    private fun press(item: CcItem) {
        when (item) {
            CcItem.SETTINGS -> openSettings()
            CcItem.PROFILE -> profiles()
            CcItem.POWER -> if (!ask.powerMenu()) say("Power needs the next Prism TV Launcher.")
            CcItem.NETWORK -> when {
                netPanel != null && ask.canReadNetwork() -> openNet()
                !ask.openNetworkSettings() -> say("Android’s network settings didn’t open.")
            }
            CcItem.DND -> store[DND_ID] = (!dnd).toString()
            CcItem.PHONE -> phone()
            // off: the list of times; running: OK cancels it (the pill says Cancel in focus, the skin's PTSleepSub)
            CcItem.SLEEP -> if (sleepEnds != 0L) stopSleep() else sleepMenu()
            CcItem.REFRESH -> refreshRows()
            CcItem.SOUNDS -> store[SOUNDS_ID] = (!sounds).toString()
            CcItem.SAVER -> {
                close()
                if (!ask.startScreensaver()) say("The screensaver didn’t start.")
            }
            CcItem.ANDROID -> if (!ask.openAndroidSettings()) say("Android’s settings didn’t open.")
            CcItem.PARTY -> watchParty()
            CcItem.WEATHER -> openWeather()
            CcItem.NP_ART -> music?.open()
            CcItem.NP_PREV -> music?.previous()
            CcItem.NP_PLAY -> music?.toggle()
            CcItem.NP_STOP -> {
                music?.stop()
                cardGone()
            }
            CcItem.NP_NEXT -> music?.next()
            CcItem.NOTE -> notes.getOrNull(noteAt)?.let(openNote)
            CcItem.NOTE_CLEAR -> {
                val note = notes.getOrNull(noteAt) ?: return
                clearNote(note)
                // the same row holds the next one now; else the last row there is; none left: Power
                val row = com.prismtv.core.sync.Alerts.focusAfter(noteAt, notes.size)
                if (row < 0) focus = CcItem.POWER else {
                    focus = CcItem.NOTE
                    noteAt = row
                }
            }
            CcItem.CLEAR_ALL -> {
                clearAll()
                focus = CcItem.POWER
            }
        }
    }

    /** The Sleep Timer runs for [minutes] from now (a time picked from its list). */
    fun startSleep(minutes: Int, now: Long = FocusMotion.now()) {
        if (minutes <= 0) return
        sleepMinutes = minutes
        sleepEnds = now + minutes * 60_000L
        say("Sleep in ${sleepLabel(minutes)}")
    }

    private fun stopSleep() {
        sleepMinutes = 0
        sleepEnds = 0L
    }

    companion object {
        /** Do Not Disturb: no banners (the skin's kodi_env.dnd). Prism TV's own setting, kept with the others. */
        const val DND_ID = "cc_dnd"

        /** Interface sounds on or off (Settings › Sounds › Interface sounds). */
        const val SOUNDS_ID = "snd_on"

        /** The Sleep Timer's times (actions.SLEEP_TIMES), then Custom…. */
        val SLEEP_TIMES = listOf(5, 10, 15, 30, 45, 60, 90, 120)

        /** "30 minutes", "1 hour", "1.5 hours" (actions.sleep_label). */
        fun sleepLabel(minutes: Int): String = when {
            minutes < 60 -> "$minutes minutes"
            minutes == 60 -> "1 hour"
            minutes % 60 == 0 -> "${minutes / 60} hours"
            else -> "${(minutes / 60.0).toString().trimEnd('0').trimEnd('.')} hours"
        }

        /** Notifications shown under Watch Party (the skin's 9281..9289). */
        const val ROWS = com.prismtv.core.sync.Alerts.ROWS

        /**
         * Where a key goes among the notifications ([rows] of them; null: not theirs, [next] says). Down from Watch
         * Party goes to the first; Up from the first to Clear All, Up from there to Watch Party, Down or Left from it
         * back to the first. Up and Down go from row to row; Left or Right on a card opens its Clear box, Left or Right
         * there slides it back (the skin's pt.notify.open). Up and Down from a Clear box go on as from its card.
         */
        fun noteKey(from: CcItem, at: Int, k: Nav, rows: Int): Pair<CcItem, Int>? = when (from) {
            CcItem.PARTY -> if (k == Nav.DOWN && rows > 0) CcItem.NOTE to 0 else null
            CcItem.CLEAR_ALL -> when (k) {
                Nav.UP -> CcItem.PARTY to at
                Nav.DOWN, Nav.LEFT -> (if (rows > 0) CcItem.NOTE else from) to 0
                else -> from to at
            }
            CcItem.NOTE, CcItem.NOTE_CLEAR -> when (k) {
                Nav.UP -> if (at == 0) CcItem.CLEAR_ALL to 0 else CcItem.NOTE to at - 1
                Nav.DOWN -> if (at + 1 < rows) CcItem.NOTE to at + 1 else from to at
                else -> (if (from == CcItem.NOTE) CcItem.NOTE_CLEAR else CcItem.NOTE) to at
            }
            else -> null
        }

        private val CIRCLES = listOf(CcItem.REFRESH, CcItem.SOUNDS, CcItem.SAVER, CcItem.ANDROID)

        /** Now Playing's row as it goes round: the cover, then the four buttons. */
        /** Now Playing's controls under the card's words: a row that goes round. */
        private val CARD_ROW = listOf(CcItem.NP_PREV, CcItem.NP_PLAY, CcItem.NP_STOP, CcItem.NP_NEXT)

        /**
         * Where a key goes from [from] (gen_skin's onup / ondown / onleft / onright and CC_RING): the rows go round
         * on Left and Right; Down from Phone goes to the first circle and from Sleep Timer to the third (0.99.44); Up
         * from the two left circles to Phone, from the two right ones to Sleep Timer; Down from a circle to Watch Party,
         * Up from it to the first circle. While music plays ([card]) Now Playing's card stands between them: Down from a
         * circle and Up from Watch Party go to its button last in focus ([button]); its row goes round from the cover
         * to the last button and back; Up from it is the first circle, Down Watch Party. With the weather's card
         * ([weather]) it stands over Watch Party: Down from the circles (or the card) to it, Down from it to Watch Party,
         * Up from Watch Party to it, Up from it to what stands above (the skin's ABOVE_WEATHER / TO_WEATHER).
         */
        fun next(from: CcItem, k: Nav, card: Boolean = false, button: CcItem = CcItem.NP_PREV, weather: Boolean = false): CcItem = when (from) {
            CcItem.SETTINGS -> when (k) {
                Nav.LEFT, Nav.RIGHT -> CcItem.PROFILE
                Nav.DOWN -> CcItem.NETWORK
                else -> from
            }
            CcItem.PROFILE -> when (k) {
                Nav.LEFT, Nav.RIGHT -> CcItem.SETTINGS
                Nav.DOWN -> CcItem.NETWORK
                else -> from
            }
            CcItem.POWER -> when (k) {
                Nav.UP -> CcItem.SETTINGS
                Nav.DOWN -> CcItem.PHONE
                Nav.LEFT, Nav.RIGHT -> CcItem.NETWORK
                else -> from
            }
            CcItem.NETWORK -> when (k) {
                Nav.UP -> CcItem.PROFILE
                Nav.DOWN -> CcItem.DND
                Nav.LEFT, Nav.RIGHT -> CcItem.POWER
                else -> from
            }
            CcItem.DND -> when (k) {
                Nav.UP -> CcItem.NETWORK
                Nav.DOWN -> CcItem.SLEEP
                Nav.LEFT, Nav.RIGHT -> CcItem.POWER
                else -> from
            }
            CcItem.PHONE -> when (k) {
                Nav.UP -> CcItem.POWER
                Nav.DOWN -> CcItem.REFRESH
                Nav.LEFT, Nav.RIGHT -> CcItem.SLEEP
                else -> from
            }
            CcItem.SLEEP -> when (k) {
                Nav.UP -> CcItem.DND
                Nav.DOWN -> CcItem.SAVER
                Nav.LEFT, Nav.RIGHT -> CcItem.PHONE
                else -> from
            }
            CcItem.PARTY -> when (k) {
                Nav.UP -> if (weather) CcItem.WEATHER else if (card) button else CcItem.REFRESH
                else -> from
            }
            CcItem.WEATHER -> when (k) {
                Nav.UP -> if (card) button else CcItem.REFRESH
                Nav.DOWN -> CcItem.PARTY
                else -> from
            }
            // the whole card: Down is its first control, Up the circles
            CcItem.NP_ART -> when (k) {
                Nav.UP -> CcItem.REFRESH
                Nav.DOWN -> CARD_ROW.first()
                else -> from
            }
            // its controls: a row that goes round; Up is the card, Down the next card (Up from there: the controls)
            CcItem.NP_PREV, CcItem.NP_PLAY, CcItem.NP_STOP, CcItem.NP_NEXT -> {
                val i = CARD_ROW.indexOf(from)
                when (k) {
                    Nav.LEFT -> CARD_ROW[(i + CARD_ROW.size - 1) % CARD_ROW.size]
                    Nav.RIGHT -> CARD_ROW[(i + 1) % CARD_ROW.size]
                    Nav.UP -> CcItem.NP_ART
                    Nav.DOWN -> if (weather) CcItem.WEATHER else CcItem.PARTY
                    else -> from
                }
            }
            else -> {
                val i = CIRCLES.indexOf(from)
                when (k) {
                    Nav.LEFT -> CIRCLES[(i + CIRCLES.size - 1) % CIRCLES.size]
                    Nav.RIGHT -> CIRCLES[(i + 1) % CIRCLES.size]
                    Nav.UP -> if (i < 2) CcItem.PHONE else CcItem.SLEEP
                    Nav.DOWN -> if (card) CcItem.NP_ART else if (weather) CcItem.WEATHER else CcItem.PARTY
                    else -> from
                }
            }
        }
    }
}
