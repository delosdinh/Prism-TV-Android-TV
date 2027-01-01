package com.prismtv.core.browse

/** What a card or a page is about. */
enum class Kind(val path: String) {
    MOVIE("movie"), TV("tv"), EPISODE("episode"), PERSON("person"),

    /** A tile that opens a list (a genre, a streaming service, a collection). */
    FOLDER("folder");

    companion object {
        fun of(text: String): Kind? = when (text) {
            "movie" -> MOVIE
            "tv", "series" -> TV
            "episode" -> EPISODE
            "person" -> PERSON
            else -> null
        }
    }
}

/** A show's state, as the add-on's show_state, in Apple's colours (blue: Apple's current dark blue, 0091FF). */
enum class ShowState(val label: String, val colour: Long) {
    AIRING("Airing", 0xFF0091FF), RETURNING("Returning", 0xFF30D158), IN_PRODUCTION("In Production", 0xFF8E8E93),
    UPCOMING("Upcoming", 0xFF8E8E93), PILOT("Pilot", 0xFF8E8E93), ENDED("Ended", 0xFFFFD60A), CANCELLED("Cancelled", 0xFFFF453A),
}

/** A person on a title's Cast & Crew row. */
data class Credit(val id: Int, val name: String, val role: String, val thumb: String)

/** One of a show's seasons. */
data class SeasonInfo(val number: Int, val name: String, val episodes: Int, val airDate: String, val poster: String)

/** Where a folder tile leads. */
data class Folder(val target: String, val kind: Kind?, val id: String)

/**
 * What "Remove from Continue Watching / Next Episodes" needs to hide a card until something changes (the add-on's
 * library._mark): the row ("continue" or "next_up"), the title's key there, and where it stood (the pause time, or
 * the next episode's "season:episode"). When that changes (you watch more) the card comes back by itself.
 */
data class HideMark(val row: String, val key: String, val mark: String)

/**
 * A card from your own media server (the Servers hub: Plex, Jellyfin, Emby): which server ("plex", "jellyfin",
 * "emby"), the item's key there, and an episode's own name (the card carries the show's).
 */
data class ServerRef(val server: String, val key: String, val episodeName: String = "")

/**
 * A title as the cards and pages show it (the add-on's item dicts, items.py). The page's extras (cast, facts,
 * seasons) are filled only from a title's full details.
 */
data class Title(
    val kind: Kind,
    val tmdb: Int = 0,
    val title: String,
    val year: Int? = null,
    val premiered: String = "",
    val plot: String = "",
    val genres: List<String> = emptyList(),
    /** Pictures: the poster, the backdrop at full width, the backdrop for a wide card, the title's logo. */
    val poster: String = "",
    val fanart: String = "",
    val landscape: String = "",
    val logo: String = "",
    val rating: Double = 0.0,
    val votes: Int = 0,
    val runtime: Int = 0,
    val imdb: String = "",
    val tvdb: String = "",
    /** The age rating (AU, else US, else GB). */
    val cert: String = "",
    val studios: List<String> = emptyList(),
    val seasons: Int = 0,
    val status: String = "",
    val state: ShowState? = null,
    /** What is happening with it now: Coming Soon, New Release, New Season, a streamer's Original... */
    val tag: String = "",
    // an episode's own
    val showTitle: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val airDate: String = "",
    /** A show's next episode's day (TMDb's next_episode_to_air, "YYYY-MM-DD"), for its countdown tag; "" when none. */
    val nextAir: String = "",
    val still: String = "",
    // a person's own
    val role: String = "",
    val known: String = "",
    // a folder tile's own
    val folder: Folder? = null,
    val subtitle: String = "",
    /** How far it was watched, per cent (Continue Watching's line on the card); 0 for none. */
    val progress: Int = 0,
    /** The language it was made in (TMDb's original_language, ISO 639-1: "en", "ko"); "" when not known. */
    val language: String = "",
    /**
     * The English title when [title] is TMDb's wording in the menus' language ([TmdbWording]); "" when it is English
     * already. [showTitleEn] the same for an episode's show. Use [englishTitle] for what is looked up or sent out.
     */
    val titleEn: String = "",
    val showTitleEn: String = "",
    /** TMDb's genre ids (the names in [genres] follow the menus' language; the ids don't). */
    val genreIds: List<Int> = emptyList(),
    /** A live channel's id on Home's Channels Watched Lately (OK plays it); "" for every other card. */
    val channel: String = "",
    // the page's extras
    val tagline: String = "",
    val cast: List<Credit> = emptyList(),
    val crew: List<Credit> = emptyList(),
    val facts: List<Pair<String, String>> = emptyList(),
    val directors: List<String> = emptyList(),
    val seasonList: List<SeasonInfo> = emptyList(),
    val recommendations: List<Title> = emptyList(),
    /** Set on a card of Continue Watching or Next Episodes: its menu can remove it from there. */
    val hide: HideMark? = null,
    /** Set on a card of the Servers hub: it plays the server's own file. */
    val server: ServerRef? = null,
    /** A film watched already, on Home with Watched movies set to Faded: the card is dimmed and ticked. */
    val seen: Boolean = false,
) {
    /**
     * The title awards, clips and accounts are looked up by and what is written where other devices read it: English,
     * whatever the menus' language (an episode's is its show's).
     */
    val englishTitle: String get() = if (kind == Kind.EPISODE) showTitleEn.ifEmpty { showTitle } else titleEn.ifEmpty { title }

    /** Its name is Prism TV's own (a genre's or a service's tile), put into the menus' language; a channel's is not. */
    val ownName: Boolean get() = kind == Kind.FOLDER && channel.isEmpty()

    /** The line under a title: year, two genres, run time, age rating, rating, a show's seasons. */
    val meta: String get() = Titles.metaLine(this)

    /**
     * The Cast & Crew row: whoever made it comes first (Trung, 21 Dec 2026: "the director/show runner should be the
     * front of the cast and crew circles"), a film's director or a show's creator or showrunner, then the cast, then
     * the rest of the crew.
     */
    val castAndCrew: List<Credit> get() {
        val leads = if (kind == Kind.MOVIE) setOf("Director") else setOf("Creator", "Showrunner")
        val (front, rest) = crew.partition { it.role in leads }
        return front + cast + rest
    }

    /** A stable key for lists. */
    val key: String get() = if (channel.isNotEmpty()) "channel:$channel" else server?.let { "server:${it.server}:${it.key}" } ?: "${kind.path}:${if (tmdb != 0) tmdb.toString() else folder?.id ?: title}" +
        (if (kind == Kind.EPISODE) ":$season:$episode" else "")
}
