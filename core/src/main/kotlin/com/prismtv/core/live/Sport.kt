package com.prismtv.core.live

import com.prismtv.core.music.parallel
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.bool
import com.prismtv.core.net.fetch
import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One side of a game: its name, short name, badge and score ("" before the game). */
data class Side(val name: String, val short: String = "", val logo: String = "", val score: String = "")

/**
 * A game on ESPN's scoreboard (the add-on's sport.parse): its league, its start (seconds since 1970), its state
 * ("pre", "in" or "post"), ESPN's short status ("FT", "63'") and the two sides.
 */
data class Game(
    val id: String,
    val league: String,
    val start: Long,
    val state: String,
    val home: Side,
    val away: Side,
    val completed: Boolean = false,
    val detail: String = "",
    val description: String = "",
    val clock: String = "",
) {
    val live: Boolean get() = state == "in"

    /** Its score is shown (the skin's home.score, emptied before the game). */
    val scored: Boolean get() = state != "pre" && home.score.isNotEmpty()

    val title: String get() = "${home.name} v ${away.name}"
}

/** A channel of your guide with what is on it now and next (iptv.guide_rows). */
data class GuideRow(val channel: Channel, val now: Programme?, val next: Programme?)

/**
 * Scores and fixtures for the Sport page of the channel guide (the add-on's sport.py). They come from ESPN's public
 * scoreboard feed (free, no key, unofficial); a game is matched to channels of your own guide by its teams' names.
 * Blocking: call from an IO thread.
 */
object Sport {
    const val API = "https://site.api.espn.com/apis/site/v2/sports/%s/%s/scoreboard"

    /** (sport, league, name): the leagues shown, in this order. */
    val LEAGUES: List<Triple<String, String, String>> = listOf(
        Triple("soccer", "eng.1", "Premier League"), Triple("soccer", "uefa.champions", "Champions League"),
        Triple("soccer", "uefa.europa", "Europa League"), Triple("soccer", "esp.1", "LaLiga"), Triple("soccer", "ita.1", "Serie A"),
        Triple("soccer", "ger.1", "Bundesliga"), Triple("soccer", "fra.1", "Ligue 1"), Triple("soccer", "aus.1", "A-League Men"),
        Triple("soccer", "afc.champions", "AFC Champions League"), Triple("soccer", "ksa.1", "Saudi Pro League"),
        Triple("soccer", "eng.fa", "FA Cup"), Triple("soccer", "esp.copa_del_rey", "Copa del Rey"), Triple("soccer", "usa.1", "MLS"),
        Triple("australian-football", "afl", "AFL"), Triple("rugby-league", "3", "NRL"),
        Triple("basketball", "nba", "NBA"), Triple("football", "nfl", "NFL"), Triple("hockey", "nhl", "NHL"), Triple("baseball", "mlb", "MLB"),
        Triple("mma", "ufc", "UFC"),
    )

    private val LEAGUE_ORDER: Map<String, Int> = LEAGUES.withIndex().associate { (n, l) -> l.third to n }

    /** The leagues whose games end in a "Final", not a "Full time". */
    private val FINALS = setOf("NBA", "NFL", "NHL", "MLB", "UFC", "AFL", "NRL")

    private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd")
    private const val HOUR = 3600L

    /** '2026-11-05T19:45Z' (ESPN's form, no seconds) as seconds since 1970; null when it can't be read. */
    fun utc(text: String): Long? {
        var t = text.trim()
        if (t.isEmpty()) return null
        if (Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(Z|[+-]).*").matches(t)) t = t.substring(0, 16) + ":00" + t.substring(16)
        return runCatching { OffsetDateTime.parse(t).toEpochSecond() }.getOrNull()
    }

    private fun side(comp: JsonObject): Side {
        val team = comp("team").obj ?: comp("athlete").obj ?: JsonObject(emptyMap())
        val score = comp("score").let { if (it is JsonObject) it("displayValue").str else if (it == null) "" else it.str }
        val logo = team("logo").str.ifEmpty { team("logos").objs.firstOrNull()("href").str }.ifEmpty { team("flag").obj("href").str }
        return Side(
            name = team("displayName").str.ifEmpty { team("fullName").str },
            short = team("shortDisplayName").str.ifEmpty { team("abbreviation").str }.ifEmpty { team("shortName").str },
            logo = logo, score = score,
        )
    }

    /** ESPN scoreboard JSON as games (the add-on's parse). UFC: the main event, which closes the card. */
    fun parse(json: String?, leagueName: String): List<Game> {
        val events = (parseJson(json) as? JsonObject)?.invoke("events").objs
        val out = ArrayList<Game>()
        for (ev in events) {
            val comps = ev("competitions").objs
            if (comps.isEmpty()) continue
            val comp = if (leagueName == "UFC") comps.last() else comps.first()
            val sides = comp("competitors").objs
            if (sides.size < 2) continue
            val home = sides.firstOrNull { it("homeAway").str == "home" } ?: sides[0]
            val away = sides.firstOrNull { it !== home } ?: sides[1]
            val status = comp("status").obj ?: ev("status").obj
            val kind = status("type").obj
            val start = utc(comp("date").str.ifEmpty { ev("date").str }) ?: continue
            out += Game(
                id = ev("id").str, league = leagueName, start = start, state = kind("state").str.ifEmpty { "pre" },
                home = side(home), away = side(away),
                completed = kind("completed").bool == true,
                detail = kind("shortDetail").str.ifEmpty { kind("detail").str },
                description = kind("description").str, clock = status("displayClock").str,
            )
        }
        return out
    }

    /** The ESPN scoreboard dates (US Eastern days) that cover the local [day] at UTC offset [offsetHours]. */
    fun espnDates(day: LocalDate, offsetHours: Double): List<LocalDate> {
        val startUtc = day.atStartOfDay().minusSeconds((offsetHours * HOUR).toLong())
        val first = startUtc.minusHours(5).toLocalDate()
        val last = startUtc.plusHours(24 - 4).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
    }

    /**
     * Every game on the local [day] across [LEAGUES], live ones first, then by start time and league. Each league's
     * day is kept 2 minutes near today, 6 hours for the past and an hour for the future; an older copy is used when
     * ESPN can't be reached.
     */
    fun games(http: Http, cache: Cache, day: LocalDate, zone: ZoneId, now: Long): List<Game> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val offset = zone.rules.getOffset(day.atStartOfDay(zone).toInstant()).totalSeconds / HOUR.toDouble()
        val jobs = LEAGUES.flatMap { lg -> espnDates(day, offset).map { lg to it } }
        val found = parallel(
            jobs.map { (lg, date) ->
                {
                    val (sport, league, name) = lg
                    val stamp = date.format(DAY)
                    val near = kotlin.math.abs(date.toEpochDay() - today.toEpochDay()) <= 1
                    val ttl = if (near) 120_000L else if (date.isBefore(today)) 6 * HOUR * 1000 else HOUR * 1000
                    val kept = cache.fetch("sport:$sport:$league:$stamp", ttl, now) {
                        val a = http.get(API.format(sport, league) + "?dates=$stamp")
                        if (a.ok) store(parse(a.body, name)) else null
                    }
                    restore(kept)
                }
            },
            atOnce = 8,
        )
        val seen = HashSet<String>()
        val out = ArrayList<Game>()
        for (list in found) {
            for (g in list.orEmpty()) {
                if (Instant.ofEpochSecond(g.start).atZone(zone).toLocalDate() != day || !seen.add("${g.league}:${g.id}")) continue
                out += g
            }
        }
        return sorted(out)
    }

    /** Live first, then to come, then played; each by start time, then the leagues' order. */
    fun sorted(games: List<Game>): List<Game> {
        val order = mapOf("in" to 0, "pre" to 1, "post" to 2)
        return games.sortedWith(compareBy({ order[it.state] ?: 3 }, { it.start }, { LEAGUE_ORDER[it.league] ?: 99 }))
    }

    /** "Full time" (or "Final"), "LIVE  63'", or the local start time ([clock] writes a time, in milliseconds). */
    fun statusText(g: Game, clock: (Long) -> String): String = when (g.state) {
        "post" -> if (g.league in FINALS) "Final" else "Full time"
        "in" -> "LIVE  ${g.detail.ifEmpty { g.clock }}"
        else -> clock(g.start * 1000)
    }

    // ---- kept copies -------------------------------------------------------------------------------------------

    private fun store(games: List<Game>): String = buildJsonArray {
        for (g in games) {
            add(buildJsonObject {
                put("id", g.id); put("league", g.league); put("start", g.start); put("state", g.state)
                put("completed", g.completed); put("detail", g.detail); put("description", g.description); put("clock", g.clock)
                for ((key, s) in listOf("home" to g.home, "away" to g.away)) {
                    put(key, buildJsonObject { put("name", s.name); put("short", s.short); put("logo", s.logo); put("score", s.score) })
                }
            })
        }
    }.toString()

    private fun restore(text: String?): List<Game> = (parseJson(text) as? JsonArray).objs.mapNotNull { o ->
        fun side(key: String) = o(key).obj.let { s -> Side(s("name").str, s("short").str, s("logo").str, s("score").str) }
        val start = o("start").str.toLongOrNull() ?: return@mapNotNull null
        Game(
            id = o("id").str, league = o("league").str, start = start, state = o("state").str.ifEmpty { "pre" },
            home = side("home"), away = side("away"), completed = o("completed").bool == true,
            detail = o("detail").str, description = o("description").str, clock = o("clock").str,
        )
    }

    // ---- matching a game to channels in your own guide ----------------------------------------------------------

    private val STOP = setOf("fc", "cf", "afc", "sc", "the", "club", "de", "united", "city", "real", "athletic", "sporting", "and")

    private fun words(name: String): List<String> =
        Regex("[a-z0-9]+").findAll(name.lowercase()).map { it.value }.filter { it !in STOP && it.length > 2 }.toList()

    /** The channels whose programme now or next (or whose name or description) names a team of [g], best first. */
    fun matchChannels(g: Game, rows: List<GuideRow>): List<Channel> {
        val wanted = HashSet<String>()
        for (s in listOf(g.home, g.away)) {
            wanted += words(s.name)
            wanted += words(s.short)
        }
        if (wanted.isEmpty()) return emptyList()
        data class Hit(val hits: Int, val later: Int, val name: String, val ch: Channel)
        val scored = ArrayList<Hit>()
        for (r in rows) {
            val text = listOfNotNull(r.now, r.next).joinToString(" ") { it.title } + " " + r.channel.description + " " + r.channel.name
            val hits = (wanted intersect words(text).toSet()).size
            if (hits > 0) scored += Hit(hits, if (r.now != null) 0 else 1, r.channel.name, r.channel)
        }
        return scored.sortedWith(compareBy({ -it.hits }, { it.later }, { it.name })).map { it.ch }
    }

    private val SPORT_WORDS = listOf(
        "sport", "soccer", "football", "basketball", "baseball", "hockey", "tennis", "cricket", "motorsport",
        "rugby", "combat", "ufc", "mma", "boxing", "wrestling", "golf", "nfl", "nba", "nhl", "mlb", "f1",
        "formula", "racing", "darts", "snooker", "afl", "nrl", "live now", "upcoming", "match", "league",
        "olympic", "cycling",
    )

    /** A channel group that is sport (the add-on's rows.is_sport). */
    fun isSport(group: String): Boolean {
        val name = group.lowercase()
        return SPORT_WORDS.any { it in name }
    }
}
