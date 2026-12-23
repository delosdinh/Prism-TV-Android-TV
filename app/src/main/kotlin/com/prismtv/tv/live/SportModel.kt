package com.prismtv.tv.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.live.Channel
import com.prismtv.core.live.Game
import com.prismtv.core.live.GuideRow
import com.prismtv.core.live.Sport
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.menu.PopRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Sport page, opened from the channel guide's rail (the add-on's sport_window.SportWindow, the skin's
 * prismtv-sport.xml): tabs (Scores, Live Channels, Guide), a strip of days (two back, six ahead) and league chips,
 * the games in two columns. Picking a game finds the channels of your own guide whose programme names its teams;
 * Live Channels lists the guide's sport channels. Today's games are asked again every minute while it is open.
 */
class SportModel(
    private val motion: FocusMotion,
    /** The games on a local day (network; kept copies first). */
    private val loadGames: suspend (LocalDate) -> List<Game>,
    /** Every channel of the guide with what is on it now and next. */
    private val guideRows: () -> List<GuideRow>,
    /** A channel picked: it plays, with the programme on now ("" for none). */
    private val play: (Channel, String) -> Unit,
    private val menu: (List<PopRow>, String) -> Unit,
    private val say: (String) -> Unit,
    private val close: () -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    private val today: () -> LocalDate = LocalDate::now,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Tab(val label: String) { SCORES("Scores"), CHANNELS("Live Channels"), GUIDE("Guide") }
    enum class Area { TABS, DATES, LEAGUES, GAMES, CHANNELS }

    var tab by mutableStateOf(Tab.SCORES)
        private set
    var area by mutableStateOf(Area.GAMES)
        private set
    var tabAt by mutableIntStateOf(0)
        private set

    var days by mutableStateOf<List<LocalDate>>(emptyList())
        private set
    var first by mutableStateOf<LocalDate>(LocalDate.MIN)
        private set

    /** The day shown, and the day in focus on the strip. */
    var day by mutableStateOf<LocalDate>(LocalDate.MIN)
        private set
    var dayAt by mutableIntStateOf(0)
        private set

    /** The leagues of the day's games ("" = All), the one shown, the one in focus and the strip's first in view. */
    var leagues by mutableStateOf<List<String>>(emptyList())
        private set
    var league by mutableStateOf("")
        private set
    var leagueAt by mutableIntStateOf(0)
        private set
    var leagueFirst by mutableIntStateOf(0)
        private set

    var games by mutableStateOf<List<Game>>(emptyList())
        private set
    var shown by mutableStateOf<List<Game>>(emptyList())
        private set
    var gameAt by mutableIntStateOf(0)
        private set
    var gameRow by mutableIntStateOf(0)
        private set

    var channels by mutableStateOf<List<GuideRow>>(emptyList())
        private set
    var chanAt by mutableIntStateOf(0)
        private set
    var chanRow by mutableIntStateOf(0)
        private set

    /** "Loading games…", "No games on today.", or "". */
    var message by mutableStateOf("")
        private set

    /** "12 sport channels from your guide", or that there are none. */
    var channelsInfo by mutableStateOf("")
        private set

    private var token = 0
    private var loadedAt = 0L
    var isOpen = false
        private set

    fun open() {
        isOpen = true
        val now = today()
        days = (-2..6).map { now.plusDays(it.toLong()) }
        first = now
        day = now
        dayAt = 2
        tab = Tab.SCORES
        tabAt = 0
        league = ""
        leagues = emptyList()
        leagueAt = 0
        leagueFirst = 0
        games = emptyList()
        shown = emptyList()
        gameAt = 0
        gameRow = 0
        // nothing can hold the focus before the games come: the first game takes it then (the days when none)
        area = Area.GAMES
        load()
    }

    fun leave() {
        isOpen = false
        token++
    }

    /** Today's games again every minute while the page is open (the add-on's _refresh_loop). */
    fun tick() {
        if (!isOpen || day != first || loadedAt == 0L) return
        if (clock() - loadedAt > REFRESH_MS) load(quiet = true)
    }

    private fun load(quiet: Boolean = false) {
        if (!quiet) message = "Loading games…"
        val ask = ++token
        val want = day
        loadedAt = clock()
        background {
            val found = try {
                loadGames(want)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (ask != token || want != day) return@background
            games = found
            loadedAt = clock()
            fillLeagues()
            fillGames()
        }
    }

    private fun fillLeagues() {
        val names = games.map { it.league }.distinct()
        if (league !in names) league = ""
        leagues = listOf("") + names
        leagueAt = leagues.indexOf(league).coerceAtLeast(0)
        leagueScroll()
    }

    /** A league chip's words: "All 12", "NBA 3". */
    fun leagueLabel(name: String): String =
        "${name.ifEmpty { "All" }}  ${if (name.isEmpty()) games.size else games.count { it.league == name }}"

    /** A day's words on the strip: "Today 13", "Mon 14". */
    fun dayLabel(d: LocalDate): String = "${if (d == first) "Today" else d.format(WEEKDAY)} ${d.dayOfMonth}"

    private fun fillGames() {
        shown = games.filter { league.isEmpty() || it.league == league }
        gameAt = gameAt.coerceIn(0, (shown.size - 1).coerceAtLeast(0))
        gameScroll()
        // the focus goes to the first game once there is one, and is never taken from where you are
        if (tab == Tab.SCORES && area == Area.GAMES && shown.isEmpty()) area = Area.DATES
        message = if (shown.isNotEmpty()) "" else "No games on ${if (day == first) "today" else day.format(LONG_DAY)}."
    }

    private fun fillChannels() {
        val rows = guideRows().filter { Sport.isSport(it.channel.group) }
        channels = rows
        chanAt = 0
        chanRow = 0
        channelsInfo = if (rows.isNotEmpty()) "${rows.size} sport channel${if (rows.size == 1) "" else "s"} from your guide"
        else "No sport channels found in your IPTV guide."
    }

    /** A channel card's second line: what is on now, else its group. */
    fun channelLine(r: GuideRow): String = r.now?.let { "Now: ${it.title}" } ?: r.channel.group

    // ---- keys ----------------------------------------------------------------------------------------------------

    fun onKey(k: Nav): Boolean {
        if (k == Nav.BACK) {
            leave()
            close()
            return true
        }
        when (area) {
            Area.TABS -> tabsKey(k)
            Area.DATES -> datesKey(k)
            Area.LEAGUES -> leaguesKey(k)
            Area.GAMES -> gamesKey(k)
            Area.CHANNELS -> channelsKey(k)
        }
        return true
    }

    /** A strip's focus one step along; it goes round at its ends (Trung, 13 Dec 2026: "Most menus should be a rail"). */
    private fun along(at: Int, n: Int, k: Nav): Int {
        val way = if (k == Nav.LEFT) -1 else 1
        if (n < 2) {
            motion.bumped(way.toFloat(), 0f)
            return at
        }
        motion.moved(way.toFloat(), 0f)
        return (at + way + n) % n
    }

    private fun focus(a: Area, way: Float) {
        area = a
        motion.moved(0f, way)
    }

    private fun tabsKey(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> tabAt = along(tabAt, Tab.entries.size, k)
            Nav.DOWN -> when {
                tab == Tab.SCORES -> focus(Area.DATES, 1f)
                channels.isNotEmpty() -> focus(Area.CHANNELS, 1f)
                else -> motion.bumped(0f, 1f)
            }
            Nav.UP -> motion.bumped(0f, -1f)
            Nav.OK -> pickTab(Tab.entries[tabAt])
            else -> Unit
        }
    }

    private fun pickTab(t: Tab) {
        when (t) {
            Tab.GUIDE -> {
                leave()
                close()
            }
            Tab.SCORES -> {
                tab = t
                area = if (shown.isNotEmpty()) Area.GAMES else Area.DATES
            }
            Tab.CHANNELS -> {
                tab = t
                fillChannels()
                // an empty list can't take the focus: it stays on the tabs
                if (channels.isNotEmpty()) area = Area.CHANNELS
            }
        }
    }

    private fun datesKey(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> dayAt = along(dayAt, days.size, k)
            Nav.UP -> {
                tabAt = tab.ordinal
                focus(Area.TABS, -1f)
            }
            Nav.DOWN -> if (leagues.size > 1 || games.isNotEmpty()) focus(Area.LEAGUES, 1f) else motion.bumped(0f, 1f)
            Nav.OK -> {
                val d = days.getOrNull(dayAt) ?: return
                day = d
                games = emptyList()
                shown = emptyList()
                leagues = emptyList()
                gameAt = 0
                gameRow = 0
                load()
            }
            else -> Unit
        }
    }

    private fun leaguesKey(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.RIGHT -> {
                leagueAt = along(leagueAt, leagues.size, k)
                leagueScroll()
            }
            Nav.UP -> focus(Area.DATES, -1f)
            Nav.DOWN -> if (shown.isNotEmpty()) focus(Area.GAMES, 1f) else motion.bumped(0f, 1f)
            Nav.OK -> {
                league = leagues.getOrNull(leagueAt) ?: return
                gameAt = 0
                gameRow = 0
                fillGames()
                if (shown.isNotEmpty()) area = Area.GAMES
            }
            else -> Unit
        }
    }

    private fun gamesKey(k: Nav) {
        val n = shown.size
        if (n == 0) {
            if (k == Nav.UP) focus(if (leagues.size > 1) Area.LEAGUES else Area.DATES, -1f)
            return
        }
        when (k) {
            Nav.LEFT, Nav.RIGHT -> gameAt = inRow(gameAt, n, GAME_COLUMNS, k)
            Nav.UP -> if (gameAt >= GAME_COLUMNS) {
                gameAt -= GAME_COLUMNS
                gameScroll()
                motion.moved(0f, -1f)
            } else {
                focus(Area.LEAGUES, -1f)
            }
            Nav.DOWN -> if (gameAt / GAME_COLUMNS < (n - 1) / GAME_COLUMNS) {
                gameAt = minOf(gameAt + GAME_COLUMNS, n - 1)
                gameScroll()
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> watch(shown[gameAt])
            else -> Unit
        }
    }

    private fun channelsKey(k: Nav) {
        val n = channels.size
        if (n == 0) {
            if (k == Nav.UP) {
                tabAt = tab.ordinal
                focus(Area.TABS, -1f)
            }
            return
        }
        when (k) {
            Nav.LEFT, Nav.RIGHT -> chanAt = inRow(chanAt, n, CHAN_COLUMNS, k)
            Nav.UP -> if (chanAt >= CHAN_COLUMNS) {
                chanAt -= CHAN_COLUMNS
                chanScroll()
                motion.moved(0f, -1f)
            } else {
                tabAt = tab.ordinal
                focus(Area.TABS, -1f)
            }
            Nav.DOWN -> if (chanAt / CHAN_COLUMNS < (n - 1) / CHAN_COLUMNS) {
                chanAt = minOf(chanAt + CHAN_COLUMNS, n - 1)
                chanScroll()
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> channels.getOrNull(chanAt)?.let { pick(it.channel, it.now?.title.orEmpty()) }
            else -> Unit
        }
    }

    /** Left / Right in a grid: along the row, round at its ends. */
    private fun inRow(at: Int, n: Int, cols: Int, k: Nav): Int {
        val col = at % cols
        val start = at - col
        val size = minOf(cols, n - start)
        val way = if (k == Nav.LEFT) -1 else 1
        if (size < 2) {
            motion.bumped(way.toFloat(), 0f)
            return at
        }
        motion.moved(way.toFloat(), 0f)
        return start + (col + way + size) % size
    }

    private fun gameScroll() {
        val row = gameAt / GAME_COLUMNS
        if (row < gameRow) gameRow = row
        if (row > gameRow + GAME_ROWS - 1) gameRow = row - GAME_ROWS + 1
    }

    private fun chanScroll() {
        val row = chanAt / CHAN_COLUMNS
        if (row < chanRow) chanRow = row
        if (row > chanRow + CHAN_ROWS - 1) chanRow = row - CHAN_ROWS + 1
    }

    private fun leagueScroll() {
        if (leagueAt < leagueFirst) leagueFirst = leagueAt
        if (leagueAt > leagueFirst + LEAGUES_SHOWN - 1) leagueFirst = leagueAt - LEAGUES_SHOWN + 1
    }

    /** A game picked: the channels whose programme names a team; else the guide's sport channels to pick from. */
    private fun watch(g: Game) {
        val rows = guideRows()
        var found = Sport.matchChannels(g, rows)
        var heading = g.title
        if (found.isEmpty()) {
            found = rows.map { it.channel }.filter { Sport.isSport(it.group) }
            if (found.isEmpty()) {
                say("${g.title}: no sport channels in your IPTV guide yet")
                return
            }
            heading = "${g.title}: not named in your guide. Pick a channel"
        }
        val now = rows.associate { it.channel.id to it.now?.title.orEmpty() }
        menu(
            found.take(MOST_LISTED).map { ch ->
                val on = now[ch.id].orEmpty()
                PopRow(if (on.isEmpty()) ch.name else "${ch.name}  ·  $on", "live_tv") { pick(ch, on) }
            },
            heading,
        )
    }

    private fun pick(ch: Channel, on: String) {
        leave()
        play(ch, on)
    }

    companion object {
        const val GAME_COLUMNS = 2
        const val GAME_ROWS = 3
        const val CHAN_COLUMNS = 3
        const val CHAN_ROWS = 4
        const val LEAGUES_SHOWN = 5
        const val REFRESH_MS = 60_000L
        const val MOST_LISTED = 80
        private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.UK)
        private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)
    }
}
