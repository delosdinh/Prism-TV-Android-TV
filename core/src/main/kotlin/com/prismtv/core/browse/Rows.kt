package com.prismtv.core.browse

/** A row's cards: wide cards, posters, or big posters (about three to a screen). */
enum class Shape { LANDSCAPE, POSTER, BIG }

/** One row of a hub, as the add-on's layout keeps it. */
data class RowSpec(val id: String, val shape: Shape, val top10: Boolean = false, val hidden: Boolean = false) {
    val title: String get() = Rows.title(id)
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
    ) + com.prismtv.core.servers.MediaServers.NAMES

    fun title(id: String): String = NAMES[id] ?: id

    private fun r(id: String, top10: Boolean = false) = RowSpec(id, if (top10) Shape.POSTER else Shape.LANDSCAPE, top10)

    /** His order for each hub (the add-on's DEFAULTS, 0.80.0); a Top 10 row starts as posters. */
    val DEFAULTS: Map<String, List<RowSpec>> = mapOf(
        "watch" to listOf("continue_movies", "recent_movies", "continue_episodes", "next_up", "recent_shows", "recommended", "collections").map { r(it) },
        "movies" to listOf("continue_movies", "recent_movies", "trending_movies", "new_releases", "watchlist_movies",
            "recommended_movies", "popular_movies", "top_rated_movies", "coming_soon", "genres_movie").map { r(it) },
        "tv" to listOf("continue_episodes", "next_up", "recent_shows", "trending_tv", "new_shows", "watchlist_shows",
            "on_the_air", "recommended_shows", "popular_tv", "top_rated_tv", "coming_soon_tv", "genres_tv").map { r(it) },
        "discover" to listOf(r("trending_movies", true), r("trending_tv", true), r("new_releases", true), r("new_shows", true),
            r("providers_movie"), r("popular_movies", true), r("popular_tv", true), r("coming_soon"), r("coming_soon_tv")),
        // (0.76.0) Jellyfin and Emby beside Plex; a server not signed in to gives empty rows, which are not shown
        "servers" to com.prismtv.core.servers.MediaServers.NAMES.keys.map { r(it) },
    )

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
    suspend fun load(browse: Browse, spec: RowSpec, own: (suspend (String) -> List<Title>?)? = null): List<Title> {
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
        return if (spec.top10) browse.cleanPosters(titles.take(10)) else titles
    }
}
