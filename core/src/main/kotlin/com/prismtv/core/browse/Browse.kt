package com.prismtv.core.browse

import com.prismtv.core.net.arr
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** [f] over [items], at most [workers] at a time on IO threads, in order; a failure gives null for that item. */
suspend fun <A, B> parallel(items: List<A>, workers: Int = 8, f: (A) -> B): List<B?> = coroutineScope {
    val gate = Semaphore(workers)
    items.map { a ->
        async(Dispatchers.IO) {
            gate.withPermit {
                try { f(a) } catch (e: Exception) { null }
            }
        }
    }.awaitAll()
}

/** Our own collection groups, from TMDb's Discover (the add-on's COLLECTIONS). */
data class Collection(val id: String, val name: String, val kind: Kind, val params: Map<String, Any?>)

/**
 * Discover, Movies and TV catalogues from TMDb, plus genre, streaming-service and collection tiles (the add-on's
 * catalogs.py). [logos]: one more look-up per title for its logo (and a show's state and seasons), wanted for
 * Home's wide cards and the Spotlight; a grid of posters leaves it out.
 */
class Browse(val tmdb: Tmdb, private val today: () -> LocalDate = LocalDate::now) {
    /** Genre names by id, per kind and per language of TMDb's wording ([Tmdb.show]: they follow the menus). */
    private val maps = ConcurrentHashMap<Pair<Kind, String>, Map<Int, String>>()

    /** Awards as card tags (Settings › Accounts › OMDb API key), added with the logos; null: none. */
    var omdb: Omdb? = null

    fun genreMap(kind: Kind): Map<Int, String> = maps.getOrPut(kind to tmdb.show) {
        tmdb.genres(kind).mapNotNull { g -> g["id"].int?.let { it to g["name"].str } }.toMap()
    }

    private fun make(r: JsonObject, kind: Kind?): Title? = when (kind ?: Kind.of(r["media_type"].str)) {
        Kind.MOVIE -> Titles.movie(r, genreMap(Kind.MOVIE), tmdb.backdropSize)
        Kind.TV -> Titles.show(r, genreMap(Kind.TV), tmdb.backdropSize, today())
        else -> null
    }

    suspend fun wrap(results: List<JsonObject>, kind: Kind? = null, logos: Boolean = true): List<Title> {
        val out = withContext(Dispatchers.IO) { results.mapNotNull { make(it, kind) }.filter(Titles::pictured) }
        return if (logos) addLogos(out) else out
    }

    /**
     * Title logos for the first [limit] cards (TMDb images, kept for a month). Shows also get whether they are
     * airing, returning, ended or cancelled, their seasons, and their tag; films their tag from the release date.
     */
    suspend fun addLogos(items: List<Title>, limit: Int = 24): List<Title> {
        val head = items.take(limit)
        val found = parallel(head) { t ->
            when {
                t.tmdb == 0 -> null
                // the card copies: a show's full answer holds every actor of every season
                t.kind == Kind.TV -> tmdb.tvCard(t.tmdb)?.let { data ->
                    t.copy(
                        logo = t.logo.ifEmpty { Titles.logo(data["images"].obj) },
                        state = Titles.showState(data, today()), tag = Titles.eventTag(t, data, today()), nextAir = Titles.nextAir(data),
                        imdb = t.imdb.ifEmpty { data["external_ids"].obj?.get("imdb_id").str },
                        seasons = data["number_of_seasons"].int ?: t.seasons, cert = t.cert.ifEmpty { Titles.certTv(data) },
                    )
                }
                t.kind == Kind.MOVIE -> t.copy(
                    logo = t.logo.ifEmpty { Titles.logo(tmdb.imagesCard(Kind.MOVIE, t.tmdb)) },
                    tag = t.tag.ifEmpty { Titles.eventTag(t, today = today()) },
                )
                else -> null
            }
        }
        val done = head.mapIndexed { i, t -> found[i] ?: t }
        // an award as the tag where nothing is happening with the title (catalogs.add_awards); never waits for OMDb
        val tagged = omdb?.let { o -> runCatching { o.addAwards(done) }.getOrDefault(done) } ?: done
        return tagged + items.drop(limit)
    }

    /** Top 10 cards: the poster without lettering where TMDb has one. */
    suspend fun cleanPosters(items: List<Title>): List<Title> {
        val found = parallel(items) { t ->
            when (t.kind) {
                Kind.TV -> Titles.cleanPoster(tmdb.tvCard(t.tmdb)?.get("images").obj)
                Kind.MOVIE -> Titles.cleanPoster(tmdb.imagesCard(Kind.MOVIE, t.tmdb))
                else -> ""
            }
        }
        return items.mapIndexed { i, t -> found[i]?.takeIf { it.isNotEmpty() }?.let { t.copy(poster = it) } ?: t }
    }

    /** A title's full details for its page, with logo, tag and state. */
    suspend fun details(kind: Kind, id: Int): Title? = withContext(Dispatchers.IO) {
        when (kind) {
            Kind.MOVIE -> tmdb.movie(id)?.let { d -> Titles.movie(d, null, tmdb.backdropSize).let { it.copy(tag = Titles.eventTag(it, today = today())) } }
            Kind.TV -> tmdb.tv(id)?.let { d -> Titles.show(d, null, tmdb.backdropSize, today()).let { it.copy(tag = Titles.eventTag(it, d, today())) } }
            else -> null
        }
    }

    /** A season's episodes. */
    suspend fun episodes(show: Title, season: Int): List<Title> = withContext(Dispatchers.IO) {
        tmdb.season(show.tmdb, season)?.get("episodes").objs.map { Titles.episode(show, it) }
    }

    /**
     * Who is in a film (its director first, then the cast, then the rest of the key crew: the Cast & Crew row's order,
     * as Kodi), or in one episode of a show: the season's main cast, that episode's guests, then who directed and wrote
     * it. An episode TMDb has no list for: the show's cast and crew.
     */
    suspend fun cast(t: Title, season: Int?, episode: Int?): Cast = withContext(Dispatchers.IO) {
        if (t.kind == Kind.MOVIE) {
            val credits = tmdb.movie(t.tmdb)?.get("credits").obj
            val (first, rest) = Titles.crewPeople(credits).partition { it.role == "Director" }
            return@withContext Cast((first + Titles.people(credits, CAST_MOST) + rest).distinctBy { it.id })
        }
        val here = if (season != null && episode != null) tmdb.episodeCredits(t.tmdb, season, episode) else null
        val main = Titles.people(here, CAST_MOST)
        val guests = Titles.people(here, CAST_MOST, "guest_stars").filter { g -> main.none { it.id == g.id } }.distinctBy { it.id }
        if (main.isNotEmpty() || guests.isNotEmpty()) {
            val made = Titles.crewPeople(here).filter { it.role in EPISODE_CREW }
            return@withContext Cast((main + guests + made).distinctBy { it.id }, guests.map { it.id }.toSet())
        }
        val show = tmdb.tv(t.tmdb)
        val credits = show?.get("aggregate_credits").obj ?: show?.get("credits").obj
        Cast((Titles.people(credits, CAST_MOST) + Titles.crewPeople(credits, show?.get("created_by").objs)).distinctBy { it.id })
    }

    // -------------------------------------------------------------------------------------------------- lists

    private fun iso(d: LocalDate) = d.toString()

    suspend fun trending(media: String = "all", page: Int = 1) =
        wrap(io { tmdb.trending(media, "week", page) }, if (media == "all") null else Kind.of(media))

    suspend fun popular(kind: Kind, page: Int = 1) = wrap(io { tmdb.items("/${kind.path}/popular", page = page) }, kind)

    suspend fun topRated(kind: Kind, page: Int = 1) = wrap(io { tmdb.items("/${kind.path}/top_rated", page = page) }, kind)

    /** Films out in the last two months, the most popular first, in the region. */
    suspend fun newReleases(page: Int = 1): List<Title> {
        val t = today()
        return wrap(io {
            tmdb.discover(Kind.MOVIE, mapOf(
                "primary_release_date.lte" to iso(t), "primary_release_date.gte" to iso(t.minusDays(60)),
                "sort_by" to "popularity.desc", "with_release_type" to "4|5|6", "vote_count.gte" to 20,
            ), page)
        }, Kind.MOVIE)
    }

    suspend fun comingSoon(page: Int = 1): List<Title> {
        val t = today()
        return wrap(io {
            tmdb.discover(Kind.MOVIE, mapOf(
                "primary_release_date.gte" to iso(t.plusDays(1)), "primary_release_date.lte" to iso(t.plusDays(120)),
                "sort_by" to "popularity.desc",
            ), page)
        }, Kind.MOVIE)
    }

    suspend fun onTheAir(page: Int = 1) = wrap(io { tmdb.items("/tv/on_the_air", page = page) }, Kind.TV)

    /** Shows that began in the last two months, the most popular first. */
    suspend fun newShows(page: Int = 1): List<Title> {
        val t = today()
        return wrap(io {
            tmdb.discover(Kind.TV, mapOf(
                "first_air_date.lte" to iso(t), "first_air_date.gte" to iso(t.minusDays(60)),
                "sort_by" to "popularity.desc", "vote_count.gte" to 5,
            ), page)
        }, Kind.TV)
    }

    /** Shows whose first episode is still to come. */
    suspend fun comingSoonTv(page: Int = 1): List<Title> {
        val t = today()
        return wrap(io {
            tmdb.discover(Kind.TV, mapOf(
                "first_air_date.gte" to iso(t.plusDays(1)), "first_air_date.lte" to iso(t.plusDays(120)),
                "sort_by" to "popularity.desc",
            ), page)
        }, Kind.TV)
    }

    suspend fun byGenre(kind: Kind, genre: Int, page: Int = 1, sort: String? = null) =
        wrap(io { tmdb.discover(kind, sorted(mapOf("with_genres" to genre.toString(), "vote_count.gte" to 100), kind, sort), page) }, kind)

    suspend fun byProvider(kind: Kind, provider: Int, page: Int = 1, sort: String? = null) =
        wrap(io {
            tmdb.discover(kind, sorted(mapOf("with_watch_providers" to provider.toString(), "watch_region" to tmdb.region,
                "with_watch_monetization_types" to "flatrate"), kind, sort), page)
        }, kind)

    suspend fun collection(id: String, page: Int = 1): List<Title> {
        val c = COLLECTIONS.firstOrNull { it.id == id } ?: return emptyList()
        return wrap(io { tmdb.discover(c.kind, c.params, page) }, c.kind)
    }

    /** Search results split into films, shows and people (each in TMDb's order). */
    suspend fun searchAll(text: String): Triple<List<Title>, List<Title>, List<Title>> = coroutineScope {
        val movies = async { wrap(io { tmdb.searchKind(Kind.MOVIE, text) }, Kind.MOVIE, logos = false) }
        val shows = async { wrap(io { tmdb.searchKind(Kind.TV, text) }, Kind.TV, logos = false) }
        val people = async { io { tmdb.searchPeople(text).filter { it["profile_path"].str.isNotEmpty() }.map { Titles.person(it) } } }
        Triple(movies.await(), shows.await(), people.await())
    }

    /**
     * A person's page (the add-on's catalogs.person): their films and shows, most popular first, without news,
     * reality and talk-show appearances, only work with a picture; the line under the name is what they are known
     * for and the year they were born.
     */
    suspend fun person(id: Int): PersonPage? {
        val data = io { tmdb.person(id) } ?: return null
        val credits = data["combined_credits"].obj
        val skip = setOf(10763, 10764, 10767)
        val seen = HashSet<String>()
        val movies = ArrayList<JsonObject>()
        val shows = ArrayList<JsonObject>()
        for (c in (credits?.get("cast").objs + credits?.get("crew").objs).sortedByDescending { it["popularity"].double ?: 0.0 }) {
            val key = c["media_type"].str + "/" + c["id"].str
            if (key in seen || c["backdrop_path"].str.isEmpty() || c["genre_ids"].arr.any { it.int in skip }) continue
            seen += key
            if (c["media_type"].str == "movie") movies += c else shows += c
        }
        val born = data["birthday"].str.take(4)
        val line = listOf(data["known_for_department"].str, if (born.isNotEmpty()) "Born $born" else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
        return PersonPage(data["name"].str, line, wrap(movies.take(40), Kind.MOVIE), wrap(shows.take(40), Kind.TV))
    }

    // -------------------------------------------------------------------------------------------------- tiles

    private fun firstPictured(kind: Kind, params: Map<String, Any?>): Title? =
        tmdb.discover(kind, params, 1).asSequence().mapNotNull { make(it, kind) }.firstOrNull { it.fanart.isNotEmpty() || it.landscape.isNotEmpty() }

    suspend fun genreTiles(kind: Kind): List<Title> {
        val genres = io { tmdb.genres(kind) }
        val firsts = parallel(genres) { g -> firstPictured(kind, mapOf("with_genres" to g["id"].str, "vote_count.gte" to 100)) }
        return genres.mapIndexed { i, g ->
            Title(kind = Kind.FOLDER, title = g["name"].str, folder = Folder("genre", kind, g["id"].str),
                landscape = firsts[i]?.landscape.orEmpty(), fanart = firsts[i]?.fanart.orEmpty())
        }
    }

    suspend fun providerTiles(kind: Kind, limit: Int = 12): List<Title> {
        val providers = io { tmdb.providers(kind).take(limit) }
        val firsts = parallel(providers) { p ->
            firstPictured(kind, mapOf("with_watch_providers" to p["provider_id"].str, "watch_region" to tmdb.region,
                "with_watch_monetization_types" to "flatrate"))
        }
        return providers.mapIndexed { i, p ->
            val name = p["provider_name"].str
            Title(kind = Kind.FOLDER, title = name, subtitle = name, folder = Folder("provider", kind, p["provider_id"].str),
                logo = TmdbImages.url(p["logo_path"].str, "w300"),
                landscape = firsts[i]?.landscape.orEmpty(), fanart = firsts[i]?.fanart.orEmpty())
        }
    }

    suspend fun collectionTiles(): List<Title> {
        val firsts = parallel(COLLECTIONS) { c -> firstPictured(c.kind, c.params) }
        // nothing came at all (no key yet, or no network): no row, rather than a row of empty cards
        if (firsts.all { it == null }) return emptyList()
        return COLLECTIONS.mapIndexed { i, c ->
            Title(kind = Kind.FOLDER, title = c.name, folder = Folder("collection", c.kind, c.id),
                landscape = firsts[i]?.landscape.orEmpty(), fanart = firsts[i]?.fanart.orEmpty())
        }
    }

    /** A folder tile's titles. */
    suspend fun open(folder: Folder, page: Int = 1, sort: String? = null): List<Title> = when (folder.target) {
        "genre" -> byGenre(folder.kind ?: Kind.MOVIE, folder.id.toIntOrNull() ?: 0, page, sort)
        "provider" -> byProvider(folder.kind ?: Kind.MOVIE, folder.id.toIntOrNull() ?: 0, page, sort)
        "collection" -> collection(folder.id, page)
        Rows.ROW -> Rows.page(this, folder.id, page)
        else -> emptyList()
    }

    private suspend fun <T> io(f: () -> T): T = withContext(Dispatchers.IO) { f() }

    companion object {
        /** As many people as the player's Cast list holds. */
        const val CAST_MOST = 40

        /** Who made one episode, in its Cast list: who directed and who wrote it. */
        private val EPISODE_CREW = setOf("Director", "Screenplay", "Writer", "Story")

        val COLLECTIONS = listOf(
            Collection("action", "Action", Kind.MOVIE, mapOf("with_genres" to "28", "vote_count.gte" to 500)),
            Collection("comedy", "Comedy", Kind.MOVIE, mapOf("with_genres" to "35", "vote_count.gte" to 500)),
            Collection("scifi", "Sci-Fi", Kind.MOVIE, mapOf("with_genres" to "878", "vote_count.gte" to 500)),
            Collection("horror", "Horror Night", Kind.MOVIE, mapOf("with_genres" to "27", "vote_count.gte" to 300)),
            Collection("thriller", "Edge of Your Seat", Kind.MOVIE, mapOf("with_genres" to "53", "vote_count.gte" to 500)),
            Collection("family", "Family Movie Night", Kind.MOVIE, mapOf("with_genres" to "10751", "vote_count.gte" to 300)),
            Collection("awards", "Critically Acclaimed", Kind.MOVIE, mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to 5000)),
            Collection("kdrama", "K-Drama", Kind.TV, mapOf("with_original_language" to "ko", "with_genres" to "18", "vote_count.gte" to 50)),
            Collection("anime", "Anime", Kind.TV, mapOf("with_genres" to "16", "with_original_language" to "ja", "vote_count.gte" to 100)),
            Collection("docs", "Documentaries", Kind.MOVIE, mapOf("with_genres" to "99", "vote_count.gte" to 200)),
            Collection("crime_tv", "Crime Series", Kind.TV, mapOf("with_genres" to "80", "vote_count.gte" to 300)),
            Collection("mini", "Limited Series", Kind.TV, mapOf("with_type" to "2", "vote_count.gte" to 200)),
        )

        /** Discover's parameters for a browse tab: popular (the default), top rated, or newest already out. */
        fun sorted(params: Map<String, Any?>, kind: Kind, sort: String?, today: LocalDate = LocalDate.now()): Map<String, Any?> {
            val p = LinkedHashMap(params)
            when (sort) {
                "top" -> {
                    p["sort_by"] = "vote_average.desc"
                    p["vote_count.gte"] = if (kind == Kind.MOVIE) 500 else 200
                }
                "new" -> {
                    val field = if (kind == Kind.MOVIE) "primary_release_date" else "first_air_date"
                    p["sort_by"] = "$field.desc"
                    p["$field.lte"] = today.toString()
                    p["vote_count.gte"] = 20
                }
            }
            return p
        }
    }
}
