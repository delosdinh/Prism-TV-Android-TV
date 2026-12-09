package com.prismtv.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.Title
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav
import com.prismtv.tv.sources.PlayItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The parts of a title's page, top to bottom. */
enum class TitlePart { BUTTONS, SEASONS, EPISODES, CAST, MORE, FACTS }

/** The page's round buttons beside Play (the skin's: sources, trailer, watchlist, rate, watched, Watch Party). */
enum class TitleButton(val label: String) {
    PLAY("Play"), SOURCES("Choose a source"), TRAILER("Trailer"), WATCHLIST("Add to Watchlist"), RATE("Rate"),
    WATCHED("Mark as watched"), PARTY("Watch Party"),
}

/**
 * A title's page (the add-on's TitleWindow): its picture, words and buttons, then for a show its seasons and
 * episodes, the cast and crew, More Like This and the facts. Down goes part by part, Left and Right along a row;
 * Left and Right on the seasons change the season. OK on More Like This opens that title's page over this one; Back
 * from a row goes to the buttons, from the buttons to the title before or out of the page.
 */
class TitleModel(
    private val motion: FocusMotion,
    private val say: (String) -> Unit,
    private val feed: () -> Feed,
    private val close: () -> Unit,
    /** A person's page, opened from the cast and crew (over this page: Back comes back here). */
    private val openPerson: (Title) -> Unit = {},
    /** Play (list = false: as Settings › Playback › When you press Play says) or Choose a source (list = true). */
    private val play: (PlayItem, Boolean) -> Unit = { _, _ -> },
    /** Watch Party: a party (whatever plays next is what the room watches), or the party's page while in one. */
    private val watchParty: () -> Unit = {},
) {
    /** The titles opened, the one on show last (More Like This opens one over another). */
    private val stack = mutableListOf<Title>()

    var title by mutableStateOf<Title?>(null)
        private set

    /** True once the full details are in (the card's title shows until then). */
    var full by mutableStateOf(false)
        private set

    var part by mutableStateOf(TitlePart.BUTTONS)
        private set
    var buttonAt by mutableIntStateOf(0)
        private set

    /** Per row, the focused place and the first on the screen. */
    private val at = mutableStateMapOf<TitlePart, Int>()
    private val first = mutableStateMapOf<TitlePart, Int>()

    var season by mutableIntStateOf(1)
        private set
    var episodes by mutableStateOf<List<Title>>(emptyList())
        private set

    /** Changes with every title opened, so the page loads it. */
    var opened by mutableIntStateOf(0)
        private set

    fun at(p: TitlePart): Int = at[p] ?: 0
    fun first(p: TitlePart): Int = first[p] ?: 0

    fun open(t: Title, over: Boolean = false) {
        if (!over) stack.clear()
        stack += t
        show(t)
    }

    private fun show(t: Title) {
        title = t
        full = false
        part = TitlePart.BUTTONS
        buttonAt = 0
        at.clear()
        first.clear()
        episodes = emptyList()
        season = 1
        wantedSeason = null
        seasonMenu = false
        opened++
    }

    /**
     * OK on a season: every season in a side bar, each with its number of episodes (Trung, 9 Dec 2026: "pressing on
     * the season tab should also pop out a sub menu or side bar of all available seasons and the no episode per
     * season"). Up and Down move, OK shows that season's episodes, Back closes it.
     */
    var seasonMenu by mutableStateOf(false)
        private set
    var seasonMenuAt by mutableIntStateOf(0)
        private set

    private fun seasonMenuKey(k: Nav) {
        val n = title?.seasonList?.size ?: 0
        when (k) {
            Nav.UP -> if (seasonMenuAt > 0) {
                seasonMenuAt--
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (seasonMenuAt < n - 1) {
                seasonMenuAt++
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.OK -> {
                seasonMenu = false
                val to = seasonMenuAt
                at[TitlePart.SEASONS] = to
                val shown = full(TitlePart.SEASONS)
                val f = first(TitlePart.SEASONS)
                first[TitlePart.SEASONS] = when {
                    to < f -> to
                    to > f + shown - 1 -> to - shown + 1
                    else -> f
                }
                title?.seasonList?.getOrNull(to)?.let { wantedSeason = it.number }
                part = TitlePart.EPISODES
            }
            Nav.BACK -> seasonMenu = false
            else -> Unit
        }
    }

    /** The page as it stands, to come back to after a page opened from it (a person's, from the cast). */
    class Kept internal constructor(
        val stack: List<Title>, val title: Title?, val full: Boolean, val part: TitlePart, val buttonAt: Int,
        val at: Map<TitlePart, Int>, val first: Map<TitlePart, Int>, val season: Int, val episodes: List<Title>, val wantedSeason: Int?,
    )

    fun keep() = Kept(stack.toList(), title, full, part, buttonAt, at.toMap(), first.toMap(), season, episodes, wantedSeason)

    fun restore(k: Kept) {
        stack.clear()
        stack += k.stack
        title = k.title
        full = k.full
        part = k.part
        buttonAt = k.buttonAt
        at.clear()
        at.putAll(k.at)
        first.clear()
        first.putAll(k.first)
        season = k.season
        episodes = k.episodes
        wantedSeason = k.wantedSeason
    }

    /** The full details of the title on show, and for a show its first season's episodes. */
    suspend fun load() {
        val t = title ?: return
        if (full) return    // already in (the page shown again after a person's page)
        val source = feed()
        val d = withContext(Dispatchers.IO) { runCatching { source.details(t) }.getOrNull() } ?: return
        if (title?.key != t.key) return
        title = d
        full = true
        if (d.kind == Kind.TV) {
            val start = d.seasonList.firstOrNull { it.number >= 1 }?.number ?: d.seasonList.firstOrNull()?.number ?: return
            loadSeason(start)
        }
    }

    suspend fun loadSeason(n: Int) {
        val t = title ?: return
        if (season == n && episodes.isNotEmpty()) return
        season = n
        val got = withContext(Dispatchers.IO) { runCatching { feed().episodes(t, n) }.getOrDefault(emptyList()) }
        if (title?.key == t.key && season == n) {
            episodes = got
            at[TitlePart.EPISODES] = 0
            first[TitlePart.EPISODES] = 0
        }
    }

    /** The season to load next, asked for by Left and Right on the seasons (the page loads it). */
    var wantedSeason by mutableStateOf<Int?>(null)

    val buttons: List<TitleButton>
        get() = TitleButton.entries.filter { it != TitleButton.WATCHED || title?.kind == Kind.MOVIE }

    /**
     * The rows this title has, top to bottom (Trung, 9 Dec 2026: "Information first then cast and crew then more
     * like this. Tv shows get episodes before information").
     */
    val parts: List<TitlePart>
        get() {
            val t = title ?: return listOf(TitlePart.BUTTONS)
            return buildList {
                add(TitlePart.BUTTONS)
                if (t.kind == Kind.TV && t.seasonList.isNotEmpty()) {
                    add(TitlePart.SEASONS)
                    add(TitlePart.EPISODES)
                }
                if (t.facts.isNotEmpty()) add(TitlePart.FACTS)
                if (t.cast.isNotEmpty() || t.crew.isNotEmpty()) add(TitlePart.CAST)
                if (t.recommendations.isNotEmpty()) add(TitlePart.MORE)
            }
        }

    /** How many places a row has, and how many are wholly on the screen. */
    fun size(p: TitlePart): Int {
        val t = title ?: return 0
        return when (p) {
            TitlePart.BUTTONS -> buttons.size
            TitlePart.SEASONS -> t.seasonList.size
            TitlePart.EPISODES -> episodes.size
            TitlePart.CAST -> (t.cast + t.crew).size
            TitlePart.MORE -> t.recommendations.size
            TitlePart.FACTS -> 1
        }
    }

    private fun full(p: TitlePart): Int = when (p) {
        TitlePart.SEASONS -> 8
        TitlePart.EPISODES -> 4
        TitlePart.CAST -> 9
        TitlePart.MORE -> 9
        else -> 99
    }

    fun onKey(k: Nav): Boolean {
        if (seasonMenu) {
            seasonMenuKey(k)
            return true
        }
        val list = parts
        val i = list.indexOf(part).coerceAtLeast(0)
        when (k) {
            Nav.UP -> if (i > 0) {
                part = list[i - 1]
                motion.moved(0f, -1f)
            } else {
                motion.bumped(0f, -1f)
            }
            Nav.DOWN -> if (i < list.size - 1) {
                part = list[i + 1]
                motion.moved(0f, 1f)
            } else {
                motion.bumped(0f, 1f)
            }
            Nav.LEFT, Nav.RIGHT -> along(if (k == Nav.LEFT) -1 else 1)
            Nav.OK -> activate()
            Nav.PLAY_PAUSE -> if (part == TitlePart.EPISODES) playEpisode() else playTitle(list = false)
            Nav.BACK -> back()
            else -> Unit
        }
        return true
    }

    private fun along(way: Int) {
        if (part == TitlePart.BUTTONS) {
            val to = buttonAt + way
            if (to in buttons.indices) {
                buttonAt = to
                motion.moved(way.toFloat(), 0f)
            } else {
                motion.bumped(way.toFloat(), 0f)
            }
            return
        }
        val n = size(part)
        val to = at(part) + way
        if (part == TitlePart.FACTS || to !in 0 until n) {
            motion.bumped(way.toFloat(), 0f)
            return
        }
        at[part] = to
        val f = first(part)
        val shown = full(part)
        first[part] = when {
            to < f -> to
            to > f + shown - 1 -> to - shown + 1
            else -> f
        }
        motion.moved(way.toFloat(), 0f)
        if (part == TitlePart.SEASONS) title?.seasonList?.getOrNull(to)?.let { wantedSeason = it.number }
    }

    private fun activate() {
        val t = title ?: return
        when (part) {
            TitlePart.BUTTONS -> when (buttons[buttonAt]) {
                TitleButton.PLAY -> playTitle(list = false)
                TitleButton.SOURCES -> playTitle(list = true)
                TitleButton.TRAILER -> say("Trailers come in a later step.")
                TitleButton.WATCHLIST, TitleButton.RATE, TitleButton.WATCHED -> say("This comes with the sign-ins (Trakt, Simkl and the rest).")
                TitleButton.PARTY -> watchParty()
            }
            TitlePart.EPISODES -> playEpisode()
            TitlePart.SEASONS -> if (t.seasonList.isNotEmpty()) {
                seasonMenuAt = at(TitlePart.SEASONS).coerceIn(0, t.seasonList.size - 1)
                seasonMenu = true
            }
            TitlePart.CAST -> (t.cast + t.crew).getOrNull(at(TitlePart.CAST))?.let { c ->
                openPerson(Title(kind = Kind.PERSON, tmdb = c.id, title = c.name, poster = c.thumb))
            }
            TitlePart.MORE -> t.recommendations.getOrNull(at(TitlePart.MORE))?.let { open(it, over = true) }
            else -> Unit
        }
    }

    /** Play on a film plays it; on a show, the first episode of its first season (the one Play's words name). */
    private fun playTitle(list: Boolean) {
        val t = title ?: return
        if (t.kind != Kind.TV) {
            play(PlayItem(t), list)
            return
        }
        val s = t.seasonList.firstOrNull { it.number >= 1 }?.number ?: 1
        val ep = episodes.firstOrNull { it.season == s && it.episode == 1 }
        play(PlayItem(t, s, 1, ep?.title.orEmpty(), ep?.still.orEmpty()), list)
    }

    private fun playEpisode() {
        val t = title ?: return
        val ep = episodes.getOrNull(at(TitlePart.EPISODES)) ?: return
        play(PlayItem(t, ep.season ?: season, ep.episode ?: 1, ep.title, ep.still), false)
    }

    private fun back() {
        if (part != TitlePart.BUTTONS) {
            part = TitlePart.BUTTONS
            motion.moved(0f, -1f)
            return
        }
        if (stack.size > 1) {
            stack.removeAt(stack.size - 1)
            show(stack.last())
        } else {
            stack.clear()
            title = null
            close()
        }
    }

    /** Play's words: Play, or for a show the first episode of its first season. */
    val playLabel: String
        get() {
            val t = title ?: return "Play"
            if (t.kind != Kind.TV) return "Play"
            val s = t.seasonList.firstOrNull { it.number >= 1 }?.number ?: 1
            return "Play S$s E1"
        }
}
