package com.prismtv.core.browse

/** A row's cards: wide cards, posters, or big posters (about three to a screen). */
enum class Shape { LANDSCAPE, POSTER, BIG }

/** One row of a hub, as the add-on's layout keeps it. */
data class RowSpec(
    val id: String,
    val shape: Shape,
    val top10: Boolean = false,
    val hidden: Boolean = false,
    /** A row from an add-on or a collection ([id] [ADDON]): the add-on's link (it can hold a key: never shown or logged), or [KAPTAIN]. */
    val src: String = "",
    /** Its catalogues, [type, id] each ("all>movie": the films of a mixed one); a collection's: [[its id, ""]]. */
    val cats: List<List<String>> = emptyList(),
    /** Its own name (Edit Home and the row's heading). */
    val name: String = "",
    /** A short id that stays the same (the add-on's addon_key). */
    val k: String = "",
    /** Follows the add-on's catalogues as they are now: "" no, "true" its Because You Watched ones, "random" its random lists. */
    val live: String = "",
    /** The add-on's own name. */
    val srcName: String = "",
    /** A row the person made ([id] [CUSTOM]): what it shows. */
    val q: RowQuery? = null,
    /**
     * Several catalogues in one row ([src] [GROUP]; Add a Row › Group catalogues into one row): [cats] are
     * [type, id, its name, its add-on's link] each, one tile per catalogue opening it.
     */
    val group: Boolean = false,
    /** A group shown as all its catalogues' titles in one row of posters, not one tile each. */
    val posters: Boolean = false,
) {
    val title: String get() = when (id) {
        ADDON -> name.ifEmpty { "Add-on row" }
        CUSTOM -> name.ifEmpty { CustomRows.describe(q) }
        else -> Rows.title(id)
    }

    /** The row's own key in a hub: its id, or an add-on row's or a made row's [k]. */
    val uid: String get() = if (id == ADDON || id == CUSTOM) "$id:$k" else id

    /** A collection's row: its folders as tiles. */
    val collection: Boolean get() = id == ADDON && src == KAPTAIN

    /** A group of catalogues ([group]). */
    val isGroup: Boolean get() = id == ADDON && group

    companion object {
        const val ADDON = "addon"
        const val KAPTAIN = "kaptain"
        const val CUSTOM = CustomRows.ID

        /** A row the person made (custom_rows): its title the query's name unless given one. */
        fun custom(q: RowQuery, title: String = "", shape: Shape = Shape.POSTER, top10: Boolean = false): RowSpec? {
            val c = CustomRows.clean(q) ?: return null
            return RowSpec(CUSTOM, shape, top10 = top10, name = title.trim().ifEmpty { CustomRows.describe(c) }.take(80), k = CustomRows.keyOf(c), q = c)
        }

        /** A group of catalogues' [src] (rows.add_group_row). */
        const val GROUP = "group"

        /**
         * The add-on's addon_key: the first ten hex digits of SHA-1 over "src|type/id,type/id" (a group's entries
         * with their names and links: "type/id/name/link").
         */
        fun keyOf(src: String, cats: List<List<String>>, width: Int = 2): String {
            val text = src + "|" + cats.joinToString(",") { it.take(width).joinToString("/") }
            val d = java.security.MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
            return d.joinToString("") { "%02x".format(it) }.take(10)
        }

        /** A row of an add-on's catalogues, or of a collection's folders ([src] [KAPTAIN], [cats] [[its id, ""]]). */
        fun addon(src: String, cats: List<List<String>>, name: String, shape: Shape = Shape.LANDSCAPE, live: String = "", srcName: String = "") =
            RowSpec(ADDON, shape, src = src, cats = cats, name = name, k = keyOf(src, cats), live = live, srcName = srcName)

        /** A row of catalogues ([type, id, name, add-on link] each): one wide tile per catalogue (rows.add_group_row). */
        fun group(entries: List<List<String>>, name: String): RowSpec {
            val cats = entries.filter { it.size >= 4 }.map { it.take(4) }.take(30)
            return RowSpec(ADDON, Shape.LANDSCAPE, src = GROUP, cats = cats, name = name.trim().take(80), k = keyOf(GROUP, cats, 4),
                srcName = "Group", group = true)
        }

        /**
         * One of Add a Row's catalogue rows as a group's entry: its kinds and ids each joined with "|" (a list offered
         * for films and shows together stays one tile), its own name and its add-on's link (Add a Row's _add_group).
         */
        fun entryOf(row: RowSpec): List<String> =
            listOf(row.cats.joinToString("|") { it[0] }, row.cats.joinToString("|") { it[1] }, row.name, row.src)

        /**
         * A name for a group of catalogues (addon_rows.group_name): the words their names start with ("MCU Phase 1",
         * "MCU Phase 2": "MCU"), without a last short or joining word; else the first name.
         */
        fun groupName(names: List<String>): String {
            val given = names.filter { it.isNotEmpty() }
            if (given.isEmpty()) return "My Group"
            val words = given.map { it.split(Regex("\\s+")).filter(String::isNotEmpty) }
            val shared = ArrayList<String>()
            for (i in 0 until words.minOf { it.size }) {
                if (words.map { it[i].lowercase() }.toSet().size != 1) break
                shared += words[0][i]
            }
            while (shared.isNotEmpty() && (shared.last().length <= 2 || shared.last().lowercase() in GROUP_TAIL)) shared.removeAt(shared.size - 1)
            return if (shared.isNotEmpty() && given.size > 1) shared.joinToString(" ") else given[0]
        }

        private val GROUP_TAIL = setOf("phase", "part", "season", "vol", "volume", "the", "of", "-", "\u00b7", "|")
    }
}

/** A row filled: its spec and its cards (an empty row is not shown). */
data class FilledRow(val spec: RowSpec, val titles: List<Title>)

/**
 * Every row Prism TV can show and each hub's default rows (the add-on's rows.py). The rows that follow what you
 * watch and the media servers' rows come from the loader given to [load]; Live TV's are not built. An empty row is
 * not shown, as in Kodi.
 */
object Rows {
    val NAMES: Map<String, String> = linkedMapOf(
        "continue_movies" to "Continue Watching · Movies",
        "continue_episodes" to "Continue Watching · Episodes",
        "next_up" to "Next Episodes",
        "recent_movies" to "Recently Watched · Movies",
        "recent_shows" to "Recently Watched · Series",
        "recommended" to "Recommended For You",
        "recommended_movies" to "Recommended Movies",
        "recommended_shows" to "Recommended Shows",
        "watchlist_movies" to "Watchlist · Movies",
        "watchlist_shows" to "Watchlist · Series",
        "collections" to "My Collections",
        "trending_all" to "Trending",
        "trending_movies" to "Trending Movies",
        "trending_tv" to "Trending Shows",
        "popular_movies" to "Popular Movies",
        "popular_tv" to "Popular Shows",
        "top_rated_movies" to "Top Rated Movies",
        "top_rated_tv" to "Top Rated Shows",
        "new_releases" to "New Releases",
        "coming_soon" to "Coming Soon · Movies",
        "new_shows" to "New Shows",
        "coming_soon_tv" to "Coming Soon · Shows",
        "on_the_air" to "New Episodes This Week",
        "genres_movie" to "Movie Genres",
        "genres_tv" to "TV Genres",
        "providers_movie" to "Streaming Services",
        "providers_tv" to "Streaming Services · Shows",
        // the channels you watched lately (the add-on's live_recent; Trung's pick E17 of 1 Jan 2027)
        LIVE_RECENT to "Channels Watched Lately",
    ) + com.prismtv.core.servers.MediaServers.NAMES

    /** The row of channels watched lately (the Live TV page's Recently Watched, newest first). */
    const val LIVE_RECENT = "live_recent"

    fun title(id: String): String = NAMES[id] ?: id

    /** Where a built-in row's titles come from, under its name on Add a Row (addrow.WHERE). */
    fun whereFrom(id: String): String = when {
        id in OWN -> "From what you watch"
        id.startsWith("watchlist_") -> "From your watchlist"
        id.startsWith("plex_") -> "From Plex"
        id.startsWith("jellyfin_") -> "From Jellyfin"
        id.startsWith("emby_") -> "From Emby"
        id.startsWith("live_") -> "From your IPTV add-ons"
        id == "collections" -> "Built-in collections"
        else -> "From TMDb"
    }

    private val OWN = setOf(
        "continue_movies", "continue_episodes", "next_up", "recent_movies", "recent_shows", "recommended",
        "recommended_movies", "recommended_shows",
    )

    private fun r(id: String, top10: Boolean = false) = RowSpec(id, if (top10) Shape.POSTER else Shape.LANDSCAPE, top10)

    /** His order for each hub (the add-on's DEFAULTS, 0.80.0); a Top 10 row starts as posters. */
    val DEFAULTS: Map<String, List<RowSpec>> = mapOf(
        // the channels watched lately beside the other things watched lately (the add-on has them on its IPTV hub's
        // rows; the app's IPTV tab is the Live TV page itself); empty, as with no IPTV, it is not shown
        "watch" to listOf("continue_movies", "recent_movies", "continue_episodes", "next_up", "recent_shows", LIVE_RECENT, "recommended", "collections").map { r(it) },
        "movies" to listOf("continue_movies", "recent_movies", "trending_movies", "new_releases", "watchlist_movies",
            "recommended_movies", "popular_movies", "top_rated_movies", "coming_soon", "genres_movie").map { r(it) },
        "tv" to listOf("continue_episodes", "next_up", "recent_shows", "trending_tv", "new_shows", "watchlist_shows",
            "on_the_air", "recommended_shows", "popular_tv", "top_rated_tv", "coming_soon_tv", "genres_tv").map { r(it) },
        // (the add-on's 0.99.126, Trung of the Top 10 rows: "Yeah maybe normal rows by default for discover") normal
        // rows; each can still be a Top 10 in Edit Home ([DISCOVER_TOP10]: the six that were, [HomeLayout.migrate])
        "discover" to listOf("trending_movies", "trending_tv", "new_releases", "new_shows",
            "providers_movie", "popular_movies", "popular_tv", "coming_soon", "coming_soon_tv").map { r(it) },
        // (0.76.0) Jellyfin and Emby beside Plex; a server not signed in to gives empty rows, which are not shown
        "servers" to com.prismtv.core.servers.MediaServers.NAMES.keys.map { r(it) },
    )

    /** Discover's rows that started as Top 10 posters until 27 Dec 2026. */
    val DISCOVER_TOP10 = setOf("trending_movies", "trending_tv", "new_releases", "new_shows", "popular_movies", "popular_tv")

    /** The Spotlight's source per hub: its setting, and what "Same as Watch Now" means. */
    fun spotlightSetting(hub: String): String? = when (hub) {
        "watch" -> "spotlight_row"
        "movies" -> "spotlight_movies"
        "tv" -> "spotlight_tv"
        "discover" -> "spotlight_discover"
        else -> null
    }

    /**
     * A row's titles from TMDb, or from [own] for the rows that follow what you watch (Continue Watching, Next
     * Episodes, Recently Watched: [own] answers null for the others); empty for the rows whose build step has not
     * come yet.
     */
    suspend fun load(browse: Browse, spec: RowSpec, own: (suspend (String) -> List<Title>?)? = null, sources: SourceRows? = null): List<Title> {
        if (spec.id == RowSpec.ADDON || spec.id == RowSpec.CUSTOM) {
            val got = if (spec.id == RowSpec.ADDON) sources?.row(spec).orEmpty() else spec.q?.let { sources?.custom(it) }.orEmpty()
            val shown = if (spec.top10) browse.cleanPosters(got.take(10)) else got
            // a made row of filters or a studio has more pages: View All (actions._custom_pages)
            return if (shown.isNotEmpty() && pages(spec)) shown + viewAll(spec) else shown
        }
        own?.invoke(spec.id)?.let { return if (spec.top10) browse.cleanPosters(it.take(10)) else it }
        val titles = when (spec.id) {
            "trending_all" -> browse.trending("all")
            "trending_movies" -> browse.trending("movie")
            "trending_tv" -> browse.trending("tv")
            "popular_movies" -> browse.popular(Kind.MOVIE)
            "popular_tv" -> browse.popular(Kind.TV)
            "top_rated_movies" -> browse.topRated(Kind.MOVIE)
            "top_rated_tv" -> browse.topRated(Kind.TV)
            "new_releases" -> browse.newReleases()
            "coming_soon" -> browse.comingSoon()
            "new_shows" -> browse.newShows()
            "coming_soon_tv" -> browse.comingSoonTv()
            "on_the_air" -> browse.onTheAir()
            "genres_movie" -> browse.genreTiles(Kind.MOVIE)
            "genres_tv" -> browse.genreTiles(Kind.TV)
            "providers_movie" -> browse.providerTiles(Kind.MOVIE)
            "providers_tv" -> browse.providerTiles(Kind.TV)
            "collections" -> browse.collectionTiles()
            else -> emptyList()
        }
        val shown = if (spec.top10) browse.cleanPosters(titles.take(10)) else titles
        // "View All" ends every row that has more pages (a Top 10 too): the whole list, page by page (actions.view_all)
        return if (shown.isNotEmpty() && spec.id in VIEW_ALL) shown + viewAll(spec.id) else shown
    }

    /** A browse page of a whole row (View All): its folder target. */
    const val ROW = "row"

    /** The rows with more pages than Home shows, and the name of their whole list (actions.VIEW_ALL). */
    val VIEW_ALL = mapOf(
        "trending_all" to "Trending", "trending_movies" to "Trending Movies", "trending_tv" to "Trending Shows",
        "popular_movies" to "Popular Movies", "popular_tv" to "Popular Shows", "top_rated_movies" to "Top Rated Movies",
        "top_rated_tv" to "Top Rated Shows", "new_releases" to "New Releases", "coming_soon" to "Coming Soon · Movies",
        "on_the_air" to "On the Air", "new_shows" to "New Shows", "coming_soon_tv" to "Coming Soon · Shows",
    )

    /** The round "View All" button at a row's end (not a card). */
    fun viewAll(rowId: String): Title = Title(kind = Kind.FOLDER, title = VIEW_ALL_LABEL, folder = Folder(ROW, null, rowId))

    /** A browse page of a whole made row: its folder target (the folder's id is the row's query as JSON). */
    const val MADE_ROW = "maderow"

    /** A made row that TMDb gives page by page (filters and studios; actions._custom_pages). */
    fun pages(spec: RowSpec): Boolean = spec.id == RowSpec.CUSTOM && spec.q?.type.let { it == "filters" || it == "studio" }

    /** A made row's View All: its query in the folder, the row's name as the page's ([pageName]). */
    fun viewAll(spec: RowSpec): Title = Title(
        kind = Kind.FOLDER, title = VIEW_ALL_LABEL, showTitle = spec.title,
        folder = Folder(MADE_ROW, null, spec.q?.let { CustomRows.toJson(it).toString() }.orEmpty()),
    )

    const val VIEW_ALL_LABEL = "View All"

    /** It is the View All button (the Spotlight's words go quiet on it). */
    fun isViewAll(t: Title?): Boolean = t?.folder?.target.let { it == ROW || it == MADE_ROW }

    /** The page View All opens is headed by the row's name. */
    fun pageName(t: Title): String = when (t.folder?.target) {
        ROW -> VIEW_ALL[t.folder.id] ?: t.title
        MADE_ROW -> t.showTitle.ifEmpty { t.title }
        else -> t.title
    }

    /** A made row's query back from its View All folder. */
    fun madeQuery(f: Folder): RowQuery? = runCatching { CustomRows.fromJson(kotlinx.serialization.json.Json.parseToJsonElement(f.id)) }.getOrNull()

    /** A page of a whole row. */
    suspend fun page(browse: Browse, rowId: String, page: Int): List<Title> = when (rowId) {
        "trending_all" -> browse.trending("all", page)
        "trending_movies" -> browse.trending("movie", page)
        "trending_tv" -> browse.trending("tv", page)
        "popular_movies" -> browse.popular(Kind.MOVIE, page)
        "popular_tv" -> browse.popular(Kind.TV, page)
        "top_rated_movies" -> browse.topRated(Kind.MOVIE, page)
        "top_rated_tv" -> browse.topRated(Kind.TV, page)
        "new_releases" -> browse.newReleases(page)
        "coming_soon" -> browse.comingSoon(page)
        "new_shows" -> browse.newShows(page)
        "coming_soon_tv" -> browse.comingSoonTv(page)
        "on_the_air" -> browse.onTheAir(page)
        else -> emptyList()
    }
}
