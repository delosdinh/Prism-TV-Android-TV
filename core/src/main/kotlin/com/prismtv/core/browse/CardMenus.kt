package com.prismtv.core.browse

/** What a row of a card's menu does. */
enum class MenuDo {
    PLAY, RESUME, DETAILS, GO_TO_SHOW, CHOOSE, RESTART, TRAILER, SYNOPSIS, RATE, WATCHED, UNWATCHED, SEASON_WATCHED,
    EARLIER_WATCHED, WATCHLIST_ADD, WATCHLIST_REMOVE, HIDE,

    /** This episode watched (again): only it, and its show moves on to the next one. */
    EPISODE_WATCHED,
}

/** A row of a menu: its words, and what it does. Its symbol and colour come from its words ([MenuWords]). */
data class MenuRow(val words: String, val does: MenuDo) {
    val symbol: String? get() = MenuWords.of(words).first
    val red: Boolean get() = MenuWords.of(words).second
    val green: Boolean get() = MenuWords.green(words)
}

/** What a card's menu needs to know of its title beyond the card itself. */
data class CardState(
    val watched: Boolean = false,
    /** On a watchlist of the accounts that keep one. */
    val listed: Boolean = false,
    /** An account that takes ratings is signed in. */
    val canRate: Boolean = false,
    /** Your own rating, 1 to 10; 0 for none. */
    val rating: Int = 0,
    /** A trailer can be played. */
    val trailer: Boolean = false,
)

/**
 * A card's long-press menu, as the add-on makes it. On Home (kodi_items.py: play first, then the details, the source,
 * from the beginning, the trailer, rating, watched, the Watchlist, then Remove from the row); on a page (a title's
 * episodes and its More Like This, windows.card_menu: the full synopsis, the details, play, the source, the trailer,
 * the Watchlist, rating, watched, the season, the earlier episodes).
 */
object CardMenus {
    private fun playable(t: Title) = t.kind == Kind.MOVIE || t.kind == Kind.EPISODE

    private fun rateRow(t: Title, s: CardState): MenuRow? {
        if (t.tmdb == 0 || !s.canRate || t.kind !in setOf(Kind.MOVIE, Kind.TV, Kind.EPISODE)) return null
        val words = when {
            s.rating > 0 -> "Your rating: ${s.rating} · Change…"
            t.kind == Kind.EPISODE -> "Rate the show…"
            else -> "Rate…"
        }
        return MenuRow(words, MenuDo.RATE)
    }

    private fun watchedRow(s: CardState) =
        if (s.watched) MenuRow("Mark as unwatched", MenuDo.UNWATCHED) else MenuRow("Mark as watched", MenuDo.WATCHED)

    /**
     * An episode's card on Home (Trung's list of 27 Dec 2026: "Mark Episode as Watched" beside Mark as watched and
     * Remove from Continue Watching, for a series already watched to the end): it marks only this episode, and its show
     * moves on to the next one. Unwatched, it takes Mark as watched's place (the same mark); watched before (a show
     * watched again), it comes before Mark as unwatched.
     */
    private fun episodeRows(s: CardState): List<MenuRow> = buildList {
        add(MenuRow("Mark episode as watched", MenuDo.EPISODE_WATCHED))
        if (s.watched) add(MenuRow("Mark as unwatched", MenuDo.UNWATCHED))
    }

    private fun listRow(t: Title, s: CardState): MenuRow? {
        if (t.tmdb == 0 || t.kind !in setOf(Kind.MOVIE, Kind.TV)) return null
        return if (s.listed) MenuRow("Remove from Watchlist", MenuDo.WATCHLIST_REMOVE) else MenuRow("Add to Watchlist", MenuDo.WATCHLIST_ADD)
    }

    /**
     * A media server's card (the Servers hub): the add-on gives it no menu and asks "Resume where you left off?" as it
     * plays; here OK resumes, as every Continue Watching card does, and the menu offers the start.
     */
    fun server(t: Title): List<MenuRow> =
        if (t.progress > 0) listOf(MenuRow("Resume", MenuDo.RESUME), MenuRow("Play from the beginning", MenuDo.RESTART)) else emptyList()

    /** A card on Home (and the browse pages' cards). Empty for a card with no menu (a person, a folder). */
    fun home(t: Title, s: CardState): List<MenuRow> {
        if (t.server != null) return server(t)
        if (t.kind !in setOf(Kind.MOVIE, Kind.TV, Kind.EPISODE)) return emptyList()
        val resume = t.progress > 0
        return buildList {
            if (playable(t)) add(if (resume) MenuRow("Resume", MenuDo.RESUME) else MenuRow("Play", MenuDo.PLAY))
            add(if (t.kind == Kind.EPISODE) MenuRow("Go to show", MenuDo.GO_TO_SHOW) else MenuRow("Details", MenuDo.DETAILS))
            if (playable(t)) {
                add(MenuRow("Choose a source", MenuDo.CHOOSE))
                if (resume) add(MenuRow("Play from the beginning", MenuDo.RESTART))
            }
            if (s.trailer) add(MenuRow("Trailer", MenuDo.TRAILER))
            rateRow(t, s)?.let(::add)
            if (t.kind == Kind.EPISODE) addAll(episodeRows(s)) else if (playable(t)) add(watchedRow(s))
            if (t.kind == Kind.EPISODE && t.season != null) add(MenuRow("Mark season ${t.season} as watched", MenuDo.SEASON_WATCHED))
            listRow(t, s)?.let(::add)
            t.hide?.let { h ->
                add(MenuRow(if (h.row == "continue") "Remove from Continue Watching" else "Remove from Next Episodes", MenuDo.HIDE))
            }
        }
    }

    /** An episode on a title's page, or a card of its More Like This. */
    fun page(t: Title, s: CardState, synopsis: Boolean = false): List<MenuRow> {
        if (t.kind !in setOf(Kind.MOVIE, Kind.TV, Kind.EPISODE)) return emptyList()
        return buildList {
            if (synopsis) add(MenuRow("Full synopsis", MenuDo.SYNOPSIS))
            if (t.kind != Kind.EPISODE) add(MenuRow("Details", MenuDo.DETAILS))
            if (playable(t)) {
                add(MenuRow("Play", MenuDo.PLAY))
                add(MenuRow("Choose a source", MenuDo.CHOOSE))
                if (t.progress > 0) add(MenuRow("Play from the beginning", MenuDo.RESTART))
            }
            if (t.kind != Kind.EPISODE && s.trailer) add(MenuRow("Trailer", MenuDo.TRAILER))
            listRow(t, s)?.let(::add)
            rateRow(t, s)?.let(::add)
            if (playable(t)) add(watchedRow(s))
            if (t.kind == Kind.EPISODE) {
                add(MenuRow("Mark season ${t.season ?: 1} as watched", MenuDo.SEASON_WATCHED))
                add(MenuRow("Mark earlier episodes as watched", MenuDo.EARLIER_WATCHED))
            }
        }
    }

    /**
     * The episodes a season mark or an earlier-episodes mark takes: the season's (or those before [at]) that have
     * aired by [today] (ISO date), as the add-on's mark_many is given them.
     */
    fun aired(episodes: List<Title>, today: String, before: Int? = null): List<Title> =
        (if (before == null) episodes else episodes.take(before.coerceIn(0, episodes.size)))
            .filter { it.airDate.isNotEmpty() && it.airDate.take(10) <= today }
}

/**
 * A menu row's symbol and colour from its words (the add-on's menus.ROWS: the first entry whose words the row begins
 * with). Symbols are Google's Material Symbols names, nearest to Apple's; a row that takes something away has the
 * minus in a ring, one that destroys something the bin, both red (FF453A).
 */
object MenuWords {
    const val MINUS = "do_not_disturb_on"
    const val BIN = "delete"

    private val ROWS = listOf(
        Triple("Play from the beginning", "replay", false), Triple("Play from", "folder_open", false),
        Triple("Play in ", "translate", false), Triple("Play Next", "playlist_play", false), Triple("Play", "play_arrow", false),
        Triple("Resume", "play_arrow", false),
        Triple("Choose a source", "folder_open", false), Triple("Details", "info", false), Triple("Full synopsis", "notes", false),
        Triple("Lyrics", "lyrics", false), Triple("Trailer", "movie", false), Triple("Music Video", "smart_display", false),
        Triple("Add to Watchlist", "bookmark_add", false), Triple("Remove from Watchlist", MINUS, true),
        Triple("Rate", "star", false), Triple("Your rating", "star", false),
        Triple("Mark as unwatched", "visibility_off", false), Triple("Mark earlier", "history", false),
        Triple("Mark episode as watched", "check_circle", false),
        Triple("Mark as watched", "check_circle", false), Triple("Mark", "done_all", false),
        Triple("Add to Up Next", "queue_music", false), Triple("Up Next", "queue_music", false),
        Triple("Add to a Playlist", "playlist_add", false), Triple("Add to Library", "add_circle", false),
        // a song (the Kodi skin's 0.99.140, his "Like" for songs; albums, artists and playlists keep Add to Library)
        Triple("Like", "favorite", false),
        Triple("Remove from Library", MINUS, true), Triple("Delete", BIN, true),
        Triple("Go to the Album", "music_video", false), Triple("Go to show", "tv", false), Triple("Go to ", "mic_external_on", false),
        Triple("Start Radio", "sensors", false), Triple("Move Up", "arrow_upward", false), Triple("Move Down", "arrow_downward", false),
        Triple("Add to Favourites", "star", false), Triple("What’s On", "live_tv", false),
        Triple("Remove from ", MINUS, true), Triple("Clear ", BIN, true),
    )

    /**
     * A row that marks something watched (Mark as watched, Mark episode / season N / earlier episodes as watched): its
     * symbol and words in the system green 30D158 (the Kodi skin's 0.99.140, his "make mark episode as watched and mark
     * season as watching as green"; the film's and the earlier episodes' rows match).
     */
    fun green(words: String): Boolean = words.startsWith("Mark ") && words.endsWith(" as watched")

    /** (symbol, red) for a row's words; (null, false) when none fits. */
    fun of(words: String): Pair<String?, Boolean> =
        ROWS.firstOrNull { words.startsWith(it.first) }?.let { it.second to it.third } ?: (null to false)
}

/**
 * Where a menu goes (the add-on's menus.place_near, in dp on the 960 x 540 screen): under what opened it, else over
 * it, else beside it; its left edge at the control's when the control is left of the middle, else its right edge at
 * the control's. [y] is the panel's top for BELOW, its foot for ABOVE and its middle for BESIDE.
 */
data class MenuPlace(val mode: Mode, val x: Float, val y: Float) {
    enum class Mode { BELOW, ABOVE, BESIDE }

    companion object {
        const val SCREEN_W = 960f
        const val SCREEN_H = 540f
        /** 276 dp (the Kodi skin's 552 px since 0.99.140, his pick: the longest rows, "Remove from Continue Watching", whole). */
        const val MENU_W = 276f
        const val GAP = 11f
        const val EDGE = 20f
        const val ROW_H = 31f
        const val PAD = 6f
        const val MOST_ROWS = 9

        fun height(n: Int): Float = n.coerceIn(1, MOST_ROWS) * ROW_H + 2 * PAD

        /** For a control at ([x], [y]) sized [w] x [h] dp and a menu of [n] rows. */
        fun near(x: Float, y: Float, w: Float, h: Float, n: Int): MenuPlace {
            val tall = height(n)
            val leftish = x + w / 2 < SCREEN_W / 2
            fun clampX(v: Float) = v.coerceIn(EDGE, SCREEN_W - EDGE - MENU_W)
            val mx = clampX(if (leftish) x else x + w - MENU_W)
            if (y + h + GAP + tall <= SCREEN_H - EDGE) return MenuPlace(Mode.BELOW, mx, y + h + GAP)
            if (y - GAP - tall >= EDGE) return MenuPlace(Mode.ABOVE, mx, y - GAP)
            val mid = (y + h / 2).coerceIn(EDGE + tall / 2, SCREEN_H - EDGE - tall / 2)
            return MenuPlace(Mode.BESIDE, clampX(if (leftish) x + w + GAP else x - GAP - MENU_W), mid)
        }
    }
}
