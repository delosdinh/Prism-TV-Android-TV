package com.prismtv.core.phone

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.RowChoice
import com.prismtv.core.browse.RowSpec
import com.prismtv.core.browse.Shape
import com.prismtv.core.browse.Title
import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.int
import com.prismtv.core.net.str
import com.prismtv.core.sync.ViewingStats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** JSON from plain values (strings, numbers, booleans, lists, maps, JSON), nulls left out of maps. */
fun json(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.filter { it.value != null }.associate { (k, x) -> k.toString() to json(x) })
    is Pair<*, *> -> JsonArray(listOf(json(v.first), json(v.second)))
    is Triple<*, *, *> -> JsonArray(listOf(json(v.first), json(v.second), json(v.third)))
    is Iterable<*> -> JsonArray(v.map(::json))
    is Array<*> -> JsonArray(v.map(::json))
    else -> JsonPrimitive(v.toString())
}

fun obj(vararg pairs: Pair<String, Any?>): JsonObject = json(mapOf(*pairs)) as JsonObject

/**
 * What the phone page reads and writes, in the add-on's shapes (phone.py), so its page works unchanged: cards, the
 * hubs' rows and their edits, the viewing stats. The links on cards are the app's own ("prism://title?kind=movie&tmdb=603",
 * "prism://play?…"): [PhoneLink] reads them back.
 */
object PhoneJson {
    /** A phone-sized copy of a TMDb picture (the TV uses w1280 or original backdrops). */
    fun small(url: String, size: String): String {
        if (!url.contains("image.tmdb.org/t/p/")) return url
        val head = url.substringBefore("/t/p/")
        val tail = url.substringAfter("/t/p/").substringAfter('/')
        return "$head/t/p/$size/$tail"
    }

    /** A card for the phone: titles, ids and small pictures (phone._card). */
    fun card(t: Title): JsonObject {
        val episode = t.kind == Kind.EPISODE
        return obj(
            "title" to if (episode) t.showTitle.ifEmpty { t.title } else t.title,
            "subtitle" to t.subtitle.ifEmpty { t.year?.toString().orEmpty() },
            "kind" to t.kind.path,
            "tmdb" to if (t.tmdb != 0) t.tmdb else "",
            "season" to (t.season ?: ""),
            "episode" to (t.episode ?: ""),
            "resume" to (t.progress in 1..94),
            "episode_title" to if (episode) t.title else "",
            "art" to small(t.landscape.ifEmpty { t.fanart }.ifEmpty { t.poster }, "w780"),
            "poster" to small(t.poster, "w342"),
            "url" to PhoneLink.open(t),
        )
    }

    // ------------------------------------------------------------------------------------------------ rows

    /** Each hub's rows for the Rows and Home tabs (phone._hubs). */
    fun hubs(layout: Map<String, List<RowSpec>>, enabled: (String) -> Boolean): JsonObject = obj(
        "hubs" to HomeLayout.HUBS.map { hub ->
            obj(
                "id" to hub, "name" to HomeLayout.HUB_NAMES[hub], "enabled" to (hub == "watch" || enabled(hub)),
                "rows" to layout[hub].orEmpty().mapIndexed { n, r ->
                    obj(
                        "index" to n, "title" to r.title, "source" to rowSource(r), "shape" to r.shape.name.lowercase(),
                        "style" to HomeLayout.SHAPE_NAMES[r.shape],
                        "shapes" to Shape.entries.filter { it != r.shape }.map { listOf(it.name.lowercase(), HomeLayout.SHAPE_USE[it]) },
                        "top10" to r.top10, "can_top10" to HomeLayout.canTop10(r), "group" to r.group, "posters" to r.posters,
                        "hidden" to r.hidden, "named" to (r.id == RowSpec.ADDON || r.id == RowSpec.CUSTOM),
                    )
                },
            )
        },
    )

    /** One edit of a hub's rows from the Rows tab (phone._rows_op); the layout after it, or null for none. */
    fun rowsOp(layout: Map<String, List<RowSpec>>, body: JsonObject): Map<String, List<RowSpec>>? {
        val hub = body["hub"].str
        val op = body["op"].str
        val i = body["index"].int ?: -1
        val rows = layout[hub] ?: return null
        if (op == "order") {
            val order = body["order"].arr.mapNotNull { it.int }
            if (order.sorted() != rows.indices.toList()) return null
            return layout + (hub to order.map { rows[it] })
        }
        if (i !in rows.indices) return null
        return when {
            op == "up" || op == "down" -> HomeLayout.move(layout, hub, i, if (op == "up") -1 else 1)
            op == "hide" -> HomeLayout.toggleHidden(layout, hub, i)
            op == "shape" -> HomeLayout.setShape(layout, hub, i, if (rows[i].shape == Shape.POSTER) Shape.LANDSCAPE else Shape.POSTER)
            op.startsWith("shape_") -> Shape.entries.firstOrNull { it.name.equals(op.removePrefix("shape_"), true) }?.let { HomeLayout.setShape(layout, hub, i, it) }
            op == "top10_on" || op == "top10_off" -> HomeLayout.setTop10(layout, hub, i, op == "top10_on")
            op == "posters_on" || op == "posters_off" -> HomeLayout.setGroupPosters(layout, hub, i, op == "posters_on")
            op == "remove" -> HomeLayout.remove(layout, hub, i)
            op == "rename" -> body["title"].str.trim().takeIf { it.isNotEmpty() }?.let { HomeLayout.rename(layout, hub, i, it) }
            else -> null
        }
    }

    /** Where a row comes from, under its name on the Rows tab (as in Edit Home). */
    private fun rowSource(r: RowSpec): String = com.prismtv.core.browse.HomeLayout.source(r)

    /**
     * The rows a hub can add (phone._addable): Prism TV's own rows, then the collections' and the add-ons' ([extra],
     * as Edit Home's Add a Row lists them). An add-on's link never goes to the phone (it can hold a key): a choice
     * carries its row's key, found again among the choices when it comes back.
     */
    fun addable(layout: Map<String, List<RowSpec>>, hub: String, extra: List<RowChoice> = emptyList()): JsonObject {
        val present = layout[hub].orEmpty().map { it.uid }.toSet()
        return obj(
            "choices" to HomeLayout.addable(layout, hub).map { id ->
                obj("type" to "builtin", "id" to id, "title" to com.prismtv.core.browse.Rows.title(id), "from" to "Built in", "source" to "Built in")
            } + extra.filter { it.row.uid !in present }.map { c ->
                obj("type" to "extra", "k" to c.row.uid, "title" to c.title, "from" to c.addon, "source" to c.source,
                    "shape" to c.row.shape.name.lowercase(), "name" to c.row.name, "groupable" to groupable(c.row))
            },
        )
    }

    /**
     * A catalogue that can go into a group of catalogues (phone._addable's groupable): an add-on's catalogue, not a
     * collection's folders, a row that follows the add-on's changing lists, or a group.
     */
    fun groupable(r: RowSpec): Boolean = r.id == RowSpec.ADDON && !r.collection && !r.group && r.live.isEmpty() && r.cats.isNotEmpty()

    /** A row added from the phone (phone._add), or null for none; [extra] as for [addable]. */
    fun add(layout: Map<String, List<RowSpec>>, body: JsonObject, extra: () -> List<RowChoice> = { emptyList() }): Map<String, List<RowSpec>>? {
        val hub = body["hub"].str
        val c = body["choice"] as? JsonObject ?: return null
        if (hub !in layout) return null
        return when (c["type"].str) {
            "builtin" -> HomeLayout.add(layout, hub, c["id"].str)
            "extra" -> {
                val k = c["k"].str
                val found = extra().firstOrNull { it.row.uid == k } ?: return null
                HomeLayout.addRow(layout, hub, found.row)
            }
            // Group Catalogues Into One Row on the phone (phone._add 'group'): its catalogues by their rows' keys, in
            // the order ticked; named from their names when none is typed (Add a Row's _add_group)
            "group" -> {
                val choices = extra()
                val rows = (c["ks"] as? JsonArray).orEmpty().map { it.str }.distinct()
                    .mapNotNull { k -> choices.firstOrNull { it.row.uid == k }?.row?.takeIf(::groupable) }
                if (rows.isEmpty()) return null
                val entries = rows.map { RowSpec.entryOf(it) }
                HomeLayout.addRow(layout, hub, RowSpec.group(entries, c["title"].str.trim().ifEmpty { RowSpec.groupName(entries.map { it[2] }) }))
            }
            // Make Your Own on the phone (phone._add 'custom'): wide cards or posters
            "custom" -> {
                val q = com.prismtv.core.browse.CustomRows.fromJson(c["q"]) ?: return null
                val row = RowSpec.custom(q, c["title"].str, if (c["shape"].str == "landscape") Shape.LANDSCAPE else Shape.POSTER) ?: return null
                HomeLayout.addRow(layout, hub, row)
            }
            else -> null
        }
    }

    // ----------------------------------------------------------------------------------------------- stats

    private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /** The viewing stats as the add-on's stats.compute returns them (the phone's Stats tab). */
    fun stats(s: ViewingStats?): JsonObject {
        if (s == null || s.empty) return obj("movies" to 0, "episodes" to 0)
        return obj(
            "streak" to s.streak, "last30" to s.last30, "this_month" to s.thisMonth,
            "busiest" to (s.busiestDay?.let { DAYS[it] } ?: ""),
            "source" to s.source,
            "movies" to s.movies, "episodes" to s.episodes, "shows" to s.shows, "hours" to s.hours,
            "by_hour" to s.byHour,
            "by_day" to s.byDay.mapIndexed { d, n -> obj("label" to DAYS[d], "count" to n) },
            "genres" to s.genres.map { obj("label" to it.label, "count" to it.count) },
            "top_shows" to s.topShows.map { obj("title" to it.title, "episodes" to it.count, "poster" to small(it.poster, "w342")) },
            "recent_films" to s.recentFilms.map { obj("title" to it.title, "poster" to small(it.poster, "w342"), "year" to it.year, "when" to it.whenText) },
            "months" to s.months.map { obj("label" to it.label, "count" to it.count) },
            "split" to obj("movies" to s.movies, "episodes" to s.episodes),
        )
    }
}

/**
 * What the TV plays now, for the phone's Now Playing bar and page (Trung, 21 Dec 2026: Prism TV on the phone): a film,
 * an episode or a channel ([kind] "video"), a song ("music"), or nothing ("none"). Times in milliseconds; [live] has no
 * seeking.
 */
data class PhoneNow(
    val kind: String = "none",
    val title: String = "",
    val subtitle: String = "",
    val art: String = "",
    val logo: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val live: Boolean = false,
    /** The next episode's words ("S2 E5 · The Return"), empty when there is none. */
    val next: String = "",
    /** What is on the TV's screen ("home", "title", "player", "music"…), for the remote's buttons. */
    val screen: String = "",
) {
    fun toJson(): JsonObject = obj(
        "kind" to kind, "title" to title, "subtitle" to subtitle, "art" to PhoneJson.small(art, "w780"), "logo" to PhoneJson.small(logo, "w500"),
        "position" to positionMs, "duration" to durationMs, "playing" to playing, "buffering" to buffering, "live" to live,
        "next" to next, "screen" to screen,
    )
}

/**
 * The phone app's own pages, as the TV draws them (Trung, 21 Dec 2026: "a clone of the actual app"): a hub's Spotlight
 * and a title's page.
 */
object PhonePages {
    /** A Spotlight title: its big picture, logo, meta line, tag and plot, and its links. */
    fun spot(t: Title): JsonObject = obj(
        "title" to t.title, "kind" to t.kind.path, "tmdb" to t.tmdb,
        "art" to PhoneJson.small(t.fanart.ifEmpty { t.landscape }.ifEmpty { t.poster }, "w1280"),
        "poster" to PhoneJson.small(t.poster, "w500"),
        "logo" to PhoneJson.small(t.logo, "w500"),
        "meta" to t.meta, "tag" to t.tag, "plot" to t.plot,
        "url" to PhoneLink.open(t),
    )

    /**
     * A film's or a show's page: the picture, logo, meta line, tag, tagline and plot, who made it, Play's words (Resume,
     * or the episode a show goes on with), its seasons with how many were watched, the cast, More Like This and the
     * facts. [aim] is where Play starts; [seen] the episodes watched (season to episode).
     */
    fun title(d: Title, aim: com.prismtv.core.sync.PlayTarget?, seen: Set<Pair<Int, Int>>): JsonObject {
        val resume = (aim?.percent ?: 0.0) > 0
        val tv = d.kind == Kind.TV
        val first = d.seasonList.firstOrNull { it.number >= 1 }?.number ?: 1
        val play = when {
            !tv -> if (resume) "Resume" else "Play"
            aim?.season != null && aim.episode != null -> (if (resume) "Resume" else "Play") + " S${aim.season} E${aim.episode}"
            else -> "Play S$first E1"
        }
        val playUrl = buildString {
            append("prism://play?kind=").append(d.kind.path).append("&tmdb=").append(d.tmdb)
            if (tv && aim?.season != null && aim.episode != null) append("&season=").append(aim.season).append("&episode=").append(aim.episode)
            if (resume) append("&resume=1")
        }
        val made = when {
            d.directors.isNotEmpty() -> (if (tv) "Created by " else "Directed by ") + d.directors.take(2).joinToString(", ")
            else -> ""
        }
        return obj(
            "kind" to d.kind.path, "tmdb" to d.tmdb, "title" to d.title,
            "art" to PhoneJson.small(d.fanart.ifEmpty { d.landscape }.ifEmpty { d.poster }, "w1280"),
            "poster" to PhoneJson.small(d.poster, "w500"),
            "logo" to PhoneJson.small(d.logo, "w500"),
            "meta" to d.meta, "tag" to d.tag, "tagline" to d.tagline, "plot" to d.plot, "made" to made,
            "play" to play, "play_url" to playUrl, "open" to PhoneLink.open(d),
            "percent" to (aim?.percent ?: 0.0),
            "aim" to if (tv && aim?.season != null && aim.episode != null) obj("season" to aim.season, "episode" to aim.episode) else null,
            "seasons" to d.seasonList.filter { it.episodes > 0 }.sortedWith(compareBy({ it.number == 0 }, { it.number })).map { s ->
                obj("number" to s.number, "name" to s.name.ifEmpty { if (s.number == 0) "Specials" else "Season ${s.number}" },
                    "episodes" to s.episodes, "watched" to seen.count { it.first == s.number })
            },
            "cast" to d.cast.take(20).map { c -> obj("id" to c.id, "name" to c.name, "role" to c.role, "photo" to PhoneJson.small(c.thumb, "w185")) },
            "more" to d.recommendations.take(20).map(PhoneJson::card),
            "facts" to d.facts.map { (k, v) -> listOf(k, v) },
        )
    }
}

/**
 * The links on the phone's cards and sheets: what OK on a card does on the TV ("prism://title?…": the title's page;
 * "prism://play?…": play it; "prism://person?id=…"). Only these are followed.
 */
object PhoneLink {
    data class Target(val action: String, val kind: Kind, val tmdb: Int, val season: Int?, val episode: Int?, val resume: Boolean)

    fun open(t: Title): String = when (t.kind) {
        Kind.MOVIE, Kind.TV -> if (t.tmdb != 0) "prism://title?kind=${t.kind.path}&tmdb=${t.tmdb}" else ""
        Kind.EPISODE -> if (t.tmdb != 0) "prism://title?kind=tv&tmdb=${t.tmdb}" else ""
        Kind.PERSON -> if (t.tmdb != 0) "prism://person?id=${t.tmdb}" else ""
        Kind.FOLDER -> ""
    }

    fun read(url: String): Target? {
        if (!url.startsWith("prism://")) return null
        val action = url.removePrefix("prism://").substringBefore('?')
        val q = PhoneHttp.parseQuery(url.substringAfter('?', ""))
        val kind = when (action) {
            "person" -> Kind.PERSON
            else -> Kind.entries.firstOrNull { it.path == q["kind"] } ?: return null
        }
        val tmdb = (q["tmdb"] ?: q["id"])?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        if (action !in setOf("title", "play", "person")) return null
        return Target(action, kind, tmdb, q["season"]?.toIntOrNull(), q["episode"]?.toIntOrNull(), q["resume"] == "1")
    }

    /** Is a JSON value a true (true, "true", 1)? */
    fun truthy(e: JsonElement?): Boolean = e.bool ?: (e.str == "true" || e.str == "1")
}
