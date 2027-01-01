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

    /**
     * Where a row comes from, under its name in Edit Home and on the phone's Rows tab: Built in, Collections, the
     * add-on's name, or what a row of your own is made from (his friend's box, 23 Dec 2026: every row said Built in).
     */
    fun source(r: RowSpec): String = when {
        r.id == RowSpec.CUSTOM -> CustomRows.sourceLabel(r.q)
        r.id != RowSpec.ADDON -> "Built in"
        r.collection -> "Collections"
        else -> r.srcName.ifEmpty { "An add-on" }
    }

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
        val liveBase = when (val l = o["live"] as? JsonPrimitive) {
            null -> if (name == "Because You Watched") "true" else ""
            else -> l.contentOrNull.takeIf { it == "random" || it in SourceRows.ALL_LIVE } ?: if (l.booleanOrNull == true) "true" else ""
        }
        // (the add-on's 0.99.126) "live_type": the films or the shows of Because You Watched or Random Lists alone
        val liveType = (o["live_type"] as? JsonPrimitive)?.contentOrNull?.takeIf { it == "movie" || it == "series" }
        val live = if (liveType != null && (liveBase == "true" || liveBase == "random")) "$liveBase:$liveType" else liveBase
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

    /**
     * The layout's version, kept in it as "_v" (as the add-on's layout.json keeps its own): 2 from 27 Dec 2026, when
     * Discover's rows became normal rows; 3 from 1 Jan 2027, when Watch Now gained Channels Watched Lately. A layout
     * without it was set up before.
     */
    const val VERSION = 3

    private fun versionOf(kept: JsonObject): Int = (kept["_v"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 1

    /**
     * A layout written by an older version, brought up to [VERSION] once (Discover's Top 10 rows, then Channels Watched
     * Lately added to an edited Watch Now after Recently Watched · Series, else at its end: Trung's pick E17). Null:
     * nothing to change (a layout written since is never changed, so a row taken away stays away).
     */
    fun migrate(text: String): String? {
        val kept = parseJson(text) as? JsonObject ?: return null
        val v = versionOf(kept)
        if (v >= VERSION) return null
        var layout = read(text)
        if (v < 2 && kept["discover"] is JsonArray) layout = layout + ("discover" to unTop10Rows(layout["discover"].orEmpty()))
        if (v < 3 && kept["watch"] is JsonArray) layout = layout + ("watch" to withLiveRecent(layout["watch"].orEmpty()))
        return write(edited(kept, layout))
    }

    private fun withLiveRecent(rows: List<RowSpec>): List<RowSpec> {
        if (rows.any { it.id == Rows.LIVE_RECENT }) return rows
        val at = rows.indexOfFirst { it.id == "recent_shows" }.let { if (it < 0) rows.size else it + 1 }
        return rows.take(at) + RowSpec(Rows.LIVE_RECENT, defaultShape(Rows.LIVE_RECENT)) + rows.drop(at)
    }

    /**
     * Before [VERSION] 2: Discover's six Top 10 rows as they were set up (Top 10 posters) become normal rows in their
     * own card style; a row the person changed stays as it is (the add-on's kodi_env.migrate_layout, 0.99.126).
     */
    private fun unTop10Rows(rows: List<RowSpec>): List<RowSpec> = rows.map { r ->
        if (r.id in Rows.DISCOVER_TOP10 && r.top10 && r.shape == Shape.POSTER) r.copy(top10 = false, shape = defaultShape(r.id)) else r
    }

    /** Only the hubs the person has edited are written back (the others keep following the defaults). */
    private fun edited(kept: JsonObject, layout: Map<String, List<RowSpec>>): Map<String, List<RowSpec>> =
        layout.filterKeys { it in kept }

    fun write(layout: Map<String, List<RowSpec>>): String = JsonObject(
        mapOf<String, kotlinx.serialization.json.JsonElement>("_v" to JsonPrimitive(VERSION)) + layout.mapValues { (_, rows) ->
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
                        val (liveBase, liveType) = SourceRows.liveParts(r.live)
                        if (liveBase == "random" || liveBase in SourceRows.ALL_LIVE) put("live", JsonPrimitive(liveBase)) else if (liveBase == "true") put("live", JsonPrimitive(true))
                        if (liveType != null) put("live_type", JsonPrimitive(liveType))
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

    // ------------------------------------------------------------------ the menu tab (the skin's Prism tab, 0.99.3)

    /** Where a page sits: a tab of the bar, a row of the menu tab at the bar's end, or switched off. */
    enum class Place { BAR, MENU, OFF }

    data class Page(val id: String, val place: Place)

    /**
     * The pages kept in the menu tab until moved (kodi_env.BAR's third field; his bar, 23 Nov 2026: Watch Now,
     * Movies, TV Shows, Discover, Music and the menu tab; in it Upcoming, Servers, IPTV and Photos).
     */
    val MENU_FIRST = setOf("upcoming", "servers", "iptv", "photos")

    /** The menu tab's names (Settings › Home › The bar's menu tab; he: "I like more or extra but prism is good idea"). */
    val MORE_NAMES = listOf("Prism", "More", "Extras", "Explore")
    const val MORE_NAME = "more_name"

    fun moreName(stored: String): String = stored.takeIf { it in MORE_NAMES } ?: MORE_NAMES[0]

    /** A page's switch (hub_<page>) and its menu switch (more_<page>). */
    fun onId(page: String) = "hub_$page"
    fun menuId(page: String) = "more_$page"

    /** Every page where it sits now (baredit.current): the bar's first, then the menu's, then the ones off. */
    fun pages(order: List<String>, on: (String) -> Boolean, inMenu: (String) -> Boolean): List<Page> =
        sections(order.map { Page(it, if (!on(it)) Place.OFF else if (inMenu(it)) Place.MENU else Place.BAR) })

    /** His order and places (baredit.defaults). Photos sits in the menu tab too (his answer, 21 Dec 2026; it was off). */
    fun defaults(): List<Page> = sections(NAMES.keys.map { Page(it, if (it in MENU_FIRST) Place.MENU else Place.BAR) })

    /** The pages grouped: the bar's, then the menu's, then the ones off, each keeping its order. */
    fun sections(pages: List<Page>): List<Page> = Place.entries.flatMap { want -> pages.filter { it.place == want } }

    /**
     * [pages] after the page at [at] is carried one place up (-1) or down (+1), and where it is then (baredit.moved):
     * inside its section it changes places with its neighbour; at the section's end it goes over into the next
     * section, staying where it is in the list; at the list's end nothing happens.
     */
    fun moved(pages: List<Page>, at: Int, step: Int): Pair<List<Page>, Int> {
        val out = pages.toMutableList()
        val page = out.getOrNull(at) ?: return pages to at
        val to = at + step
        if (to in out.indices && out[to].place == page.place) {
            out[at] = out[to]
            out[to] = page
            return out to to
        }
        val section = page.place.ordinal + step
        if (section in Place.entries.indices) out[at] = page.copy(place = Place.entries[section])
        return out to at
    }

    /** One page put somewhere else (Edit the Bar's hold-OK menu): it goes to the end of that section. */
    fun placed(pages: List<Page>, at: Int, place: Place): List<Page> {
        val page = pages.getOrNull(at) ?: return pages
        return sections(pages.filterIndexed { i, _ -> i != at } + page.copy(place = place))
    }

    /** The settings [pages] stand for (baredit.changes): the order, each page's switch, and (unless off) its menu switch. */
    fun changes(pages: List<Page>): Map<String, String> = buildMap {
        put(ID, write(pages.map { it.id }))
        for (p in pages) {
            put(onId(p.id), (p.place != Place.OFF).toString())
            // a page switched off keeps where it sat
            if (p.place != Place.OFF) put(menuId(p.id), (p.place == Place.MENU).toString())
        }
    }

    /** "5 in the bar  ·  3 in the Prism menu  ·  1 off" (baredit.summary). */
    fun summary(pages: List<Page>, menu: String): String {
        fun n(p: Place) = pages.count { it.place == p }
        return "${n(Place.BAR)} in the bar  ·  ${n(Place.MENU)} in the $menu menu  ·  ${n(Place.OFF)} off"
    }

    /** A row's second line: its place counted within its section (baredit.where). */
    fun where(pages: List<Page>, at: Int, menu: String): String {
        val page = pages.getOrNull(at) ?: return ""
        if (page.place == Place.OFF) return "Switched off"
        val n = pages.take(at + 1).count { it.place == page.place }
        return if (page.place == Place.BAR) "Tab $n after Watch Now" else "Row $n of the $menu menu"
    }

    /** Edit the Bar's heading over each place's pages (Trung, 21 Dec 2026: "In the bar … In the menu … Off"). */
    fun heading(place: Place, menu: String): String = when (place) {
        Place.BAR -> "In the bar"
        Place.MENU -> "In the $menu menu"
        Place.OFF -> "Off"
    }

    fun placeWord(place: Place, menu: String): String = when (place) {
        Place.BAR -> "In the bar"
        Place.MENU -> "$menu menu"
        Place.OFF -> "Off"
    }
}
