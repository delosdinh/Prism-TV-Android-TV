package com.prismtv.core.browse

import com.prismtv.core.net.parseJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Each hub's rows as the person has arranged them in Edit Home (the add-on's rows.py layout and its edits): their
 * order, which are hidden, their card style, Top 10. Kept as JSON in the setting [ID]; a hub never edited keeps
 * [Rows.DEFAULTS]. Every edit returns a new layout.
 */
object HomeLayout {
    const val ID = "home_layout"

    /** The hubs with rows of their own, in Edit Home's order (the add-on's ROW_HUBS). */
    val HUBS = listOf("watch", "movies", "tv", "discover", "servers")

    val HUB_NAMES = mapOf("watch" to "Watch Now", "movies" to "Movies", "tv" to "TV Shows", "discover" to "Discover", "servers" to "Servers")

    /** Card styles, as Edit Home names them (rows.SHAPE_NAMES, SHAPE_USE). */
    val SHAPE_NAMES = mapOf(Shape.LANDSCAPE to "Wide cards", Shape.POSTER to "Posters", Shape.BIG to "Big posters")
    val SHAPE_USE = mapOf(Shape.LANDSCAPE to "Use wide cards", Shape.POSTER to "Use posters", Shape.BIG to "Use big posters")

    /** Rows that can show as a numbered Top 10 (ranked lists; not Continue Watching, genres or channels). */
    val TOP10_OK = setOf(
        "trending_all", "trending_movies", "trending_tv", "popular_movies", "popular_tv", "top_rated_movies", "top_rated_tv",
        "new_releases", "coming_soon", "on_the_air", "new_shows", "coming_soon_tv", "recommended", "recommended_movies", "recommended_shows",
    )

    /** A row's own card style before any edit (the first hub whose defaults have it, else wide cards). */
    fun defaultShape(id: String): Shape =
        Rows.DEFAULTS.values.asSequence().flatten().firstOrNull { it.id == id && !it.top10 }?.shape ?: Shape.LANDSCAPE

    /** The layout kept in [text], cleaned (unknown rows dropped, hubs never edited at their defaults). */
    fun read(text: String): Map<String, List<RowSpec>> {
        val kept = parseJson(text) as? JsonObject
        return HUBS.associateWith { hub ->
            val rows = kept?.get(hub) as? JsonArray ?: return@associateWith Rows.DEFAULTS[hub].orEmpty()
            rows.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (id == RowSpec.ADDON) return@mapNotNull addonRow(o)
                if (id == RowSpec.CUSTOM) return@mapNotNull customRow(o)
                if (id !in Rows.NAMES) return@mapNotNull null
                val shape = Shape.entries.firstOrNull { it.name.equals((o["shape"] as? JsonPrimitive)?.contentOrNull, true) } ?: defaultShape(id)
                RowSpec(id, shape, top10 = (o["top10"] as? JsonPrimitive)?.booleanOrNull == true && id in TOP10_OK,
                    hidden = (o["hidden"] as? JsonPrimitive)?.booleanOrNull == true)
            }.distinctBy { it.uid }
        }
    }

    /**
     * An add-on's or a collection's row as the add-on's rows.clean keeps it: its link, up to 30 catalogues, its name
     * and key, whether it follows the add-on's changing catalogues; a group keeps each catalogue's name and link too.
     * A folder of another Kodi add-on ("kodi:") has no place on Android.
     */
    private fun addonRow(o: JsonObject): RowSpec? {
        val src = (o["src"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (src.isEmpty() || src.startsWith("kodi:")) return null
        val group = (o["group"] as? JsonPrimitive)?.booleanOrNull == true
        val width = if (group) 4 else 2
        val cats = (o["cats"] as? JsonArray).orEmpty().mapNotNull { c ->
            (c as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.size >= width }?.take(width)
        }.take(30)
        if (cats.isEmpty()) return null
        val shape = Shape.entries.firstOrNull { it.name.equals((o["shape"] as? JsonPrimitive)?.contentOrNull, true) } ?: Shape.LANDSCAPE
        val name = (o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifEmpty { "Add-on row" }.take(80)
        val live = when (val l = o["live"] as? JsonPrimitive) {
            null -> if (name == "Because You Watched") "true" else ""
            else -> if (l.contentOrNull == "random") "random" else if (l.booleanOrNull == true) "true" else ""
        }
        return RowSpec(
            RowSpec.ADDON, shape,
            top10 = (o["top10"] as? JsonPrimitive)?.booleanOrNull == true && src != RowSpec.KAPTAIN && !group,
            hidden = (o["hidden"] as? JsonPrimitive)?.booleanOrNull == true,
            src = src, cats = cats, name = name,
            k = (o["k"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifEmpty { RowSpec.keyOf(src, cats, width) },
            live = if (group) "" else live, srcName = (o["src_name"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(60),
            group = group, posters = group && (o["posters"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    /** A row the person made, as rows.clean keeps it: its query tidied, its name and key; wide cards unless set. */
    private fun customRow(o: JsonObject): RowSpec? {
        val q = CustomRows.fromJson(o["q"]) ?: return null
        val shape = Shape.entries.firstOrNull { it.name.equals((o["shape"] as? JsonPrimitive)?.contentOrNull, true) } ?: Shape.LANDSCAPE
        return RowSpec(
            RowSpec.CUSTOM, shape,
            top10 = (o["top10"] as? JsonPrimitive)?.booleanOrNull == true,
            hidden = (o["hidden"] as? JsonPrimitive)?.booleanOrNull == true,
            name = (o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifEmpty { CustomRows.describe(q) }.take(80),
            k = (o["k"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifEmpty { CustomRows.keyOf(q) },
            q = q,
        )
    }

    fun write(layout: Map<String, List<RowSpec>>): String = JsonObject(
        layout.mapValues { (_, rows) ->
            JsonArray(rows.map { r ->
                JsonObject(buildMap {
                    put("id", JsonPrimitive(r.id))
                    put("shape", JsonPrimitive(r.shape.name.lowercase()))
                    put("hidden", JsonPrimitive(r.hidden))
                    if (r.top10) put("top10", JsonPrimitive(true))
                    if (r.id == RowSpec.ADDON) {
                        put("src", JsonPrimitive(r.src))
                        put("cats", JsonArray(r.cats.map { c -> JsonArray(c.map(::JsonPrimitive)) }))
                        put("title", JsonPrimitive(r.name))
                        put("k", JsonPrimitive(r.k))
                        if (r.live == "random") put("live", JsonPrimitive("random")) else if (r.live == "true") put("live", JsonPrimitive(true))
                        if (r.srcName.isNotEmpty()) put("src_name", JsonPrimitive(r.srcName))
                        if (r.group) put("group", JsonPrimitive(true))
                        if (r.group && r.posters) put("posters", JsonPrimitive(true))
                    }
                    if (r.id == RowSpec.CUSTOM && r.q != null) {
                        put("q", CustomRows.toJson(r.q))
                        put("title", JsonPrimitive(r.name))
                        put("k", JsonPrimitive(r.k))
                    }
                })
            })
        },
    ).toString()

    private fun edit(layout: Map<String, List<RowSpec>>, hub: String, f: (MutableList<RowSpec>) -> Unit): Map<String, List<RowSpec>> {
        val rows = layout[hub].orEmpty().toMutableList()
        f(rows)
        return layout + (hub to rows.toList())
    }

    fun move(layout: Map<String, List<RowSpec>>, hub: String, index: Int, step: Int) = edit(layout, hub) { rows ->
        val to = index + step
        if (index in rows.indices && to in rows.indices) rows[index] = rows[to].also { rows[to] = rows[index] }
    }

    fun toggleHidden(layout: Map<String, List<RowSpec>>, hub: String, index: Int) = edit(layout, hub) { rows ->
        if (index in rows.indices) rows[index] = rows[index].copy(hidden = !rows[index].hidden)
    }

    fun setShape(layout: Map<String, List<RowSpec>>, hub: String, index: Int, shape: Shape) = edit(layout, hub) { rows ->
        if (index in rows.indices) rows[index] = rows[index].copy(shape = shape)
    }

    /** A Top 10 is a row of posters, the rank on each (Edit Home can still make it wide cards). */
    fun setTop10(layout: Map<String, List<RowSpec>>, hub: String, index: Int, on: Boolean) = edit(layout, hub) { rows ->
        if (index !in rows.indices) return@edit
        val r = rows[index]
        rows[index] = if (on && canTop10(r)) r.copy(top10 = true, shape = Shape.POSTER) else r.copy(top10 = false)
    }

    fun remove(layout: Map<String, List<RowSpec>>, hub: String, index: Int) = edit(layout, hub) { rows ->
        if (index in rows.indices) rows.removeAt(index)
    }

    fun add(layout: Map<String, List<RowSpec>>, hub: String, id: String) = edit(layout, hub) { rows ->
        if (id in Rows.NAMES && rows.none { it.id == id }) rows += RowSpec(id, defaultShape(id))
    }

    /** An add-on's or a collection's row, once in a hub (rows.add_addon_row). */
    fun addRow(layout: Map<String, List<RowSpec>>, hub: String, row: RowSpec) = edit(layout, hub) { rows ->
        if (rows.none { it.uid == row.uid }) rows += row
    }

    /** Rows that can show as a numbered Top 10: ranked lists, made rows, and add-on rows (not folders or a group). */
    fun canTop10(r: RowSpec) = r.id in TOP10_OK || r.id == RowSpec.CUSTOM || (r.id == RowSpec.ADDON && !r.collection && !r.group)

    /**
     * A group as one tile per catalogue (wide cards), or as all its catalogues' titles as posters
     * (rows.set_group_posters).
     */
    fun setGroupPosters(layout: Map<String, List<RowSpec>>, hub: String, index: Int, on: Boolean) = edit(layout, hub) { rows ->
        val r = rows.getOrNull(index)?.takeIf { it.group } ?: return@edit
        rows[index] = r.copy(posters = on, shape = if (on) Shape.POSTER else Shape.LANDSCAPE)
    }

    /** A made row changed in the builder (its query, name, cards, Top 10), in its place. */
    fun replace(layout: Map<String, List<RowSpec>>, hub: String, index: Int, row: RowSpec) = edit(layout, hub) { rows ->
        if (index in rows.indices && rows.none { it !== rows[index] && it.uid == row.uid }) rows[index] = row.copy(hidden = rows[index].hidden)
    }

    /** An add-on's or a made row's own name (rows.rename). */
    fun rename(layout: Map<String, List<RowSpec>>, hub: String, index: Int, title: String) = edit(layout, hub) { rows ->
        val r = rows.getOrNull(index) ?: return@edit
        if ((r.id == RowSpec.ADDON || r.id == RowSpec.CUSTOM) && title.isNotBlank()) rows[index] = r.copy(name = title.trim().take(80))
    }

    fun reset(layout: Map<String, List<RowSpec>>, hub: String) = layout + (hub to Rows.DEFAULTS[hub].orEmpty())

    /** The rows a hub does not have yet, to add. */
    fun addable(layout: Map<String, List<RowSpec>>, hub: String): List<String> {
        val present = layout[hub].orEmpty().map { it.id }.toSet()
        return Rows.NAMES.keys.filter { it !in present }
    }
}

/**
 * The bar's order (the add-on's bar_order, kodi_env.hub_order): every page once, as the person set it in Edit the
 * Bar, then any left out in the default order. Watch Now is always first and Search last: they are not in it.
 */
object BarOrder {
    const val ID = "bar_order"

    /** The skin's default order (gen_skin.ORDER_DEFAULT) without YouTube and Add-ons, and the pages' names. */
    val NAMES: Map<String, String> = linkedMapOf(
        "movies" to "Movies", "tv" to "TV Shows", "discover" to "Discover", "music" to "Music", "upcoming" to "Upcoming",
        "servers" to "Servers", "iptv" to "IPTV", "photos" to "Photos",
    )

    fun read(text: String): List<String> {
        val kept = text.split(',').map { it.trim() }.filter { it in NAMES }.distinct()
        return kept + NAMES.keys.filter { it !in kept }
    }

    fun write(order: List<String>): String = order.joinToString(",")

    fun move(order: List<String>, index: Int, step: Int): List<String> {
        val to = index + step
        if (index !in order.indices || to !in order.indices) return order
        return order.toMutableList().also { it[index] = order[to]; it[to] = order[index] }
    }
}
