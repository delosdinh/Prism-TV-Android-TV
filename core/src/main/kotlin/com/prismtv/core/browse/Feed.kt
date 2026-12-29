package com.prismtv.core.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** A hub's Home: the Spotlight's titles and the rows under it (rows with nothing in them are left out, as in Kodi). */
data class HubFeed(val spotlight: List<Title>, val rows: List<FilledRow>)

/** A search's finds: films, shows and people; [titles] is films and shows taking turns (the add-on's mix). */
data class Found(val movies: List<Title>, val shows: List<Title>, val people: List<Title>) {
    val titles: List<Title> get() = mix(movies, shows)
    val isEmpty: Boolean get() = movies.isEmpty() && shows.isEmpty() && people.isEmpty()

    companion object {
        val NONE = Found(emptyList(), emptyList(), emptyList())
    }
}

/** A person's page: their name, what they are known for (and the year they were born), their films and shows. */
data class PersonPage(val name: String, val line: String, val movies: List<Title>, val shows: List<Title>)

/** Who is in a film or an episode, and who made it; [guests]: those who are only in that episode, by their ids. */
data class Cast(val people: List<Credit>, val guests: Set<Int> = emptySet())

/** Where Home's titles come from: TMDb ([TmdbFeed]), or made-up titles for the debug build's pictures ([SampleFeed]). */
interface Feed {
    suspend fun hub(id: String): HubFeed

    /** What went wrong on the last look (no key, a refused key, no network); null when all was well. */
    val trouble: TmdbTrouble? get() = null

    /** A title's page: its full details (cast, crew, facts, seasons, More Like This); null when they cannot be had. */
    suspend fun details(t: Title): Title? = null

    /** A season of a show, its episodes. */
    suspend fun episodes(show: Title, season: Int): List<Title> = emptyList()

    /** Who is in a film, or in one episode of a show (the player's side panel). */
    suspend fun cast(t: Title, season: Int? = null, episode: Int? = null): Cast = Cast(details(t)?.cast.orEmpty())

    /**
     * What a search finds: films and shows whose names match [text], the best first, films and shows taking turns
     * (the add-on's mix), and the people with that name.
     */
    suspend fun search(text: String): Found = Found.NONE

    /** A genre's, a streaming service's or a collection's titles, a page at a time ([sort]: null, "top" or "new"). */
    suspend fun folder(f: Folder, page: Int, sort: String?): List<Title> = emptyList()

    /** A person's page (a [Kind.PERSON] title, from a cast row or the search); null when it cannot be had. */
    suspend fun person(p: Title): PersonPage? = null

    /** A collection folder's tabs and the collection's name ([folder] then takes the tab's number as its sort); null when it is gone. */
    suspend fun folderTabs(f: Folder): Pair<List<String>, String>? = null

    /** [items] with their title logos looked up (TMDb's, kept a month): the browse page's cards round its focus. */
    suspend fun logos(items: List<Title>): List<Title> = items
}

/** Lists taken in turn (films and shows side by side), each title once. */
fun mix(vararg lists: List<Title>): List<Title> {
    val out = LinkedHashMap<String, Title>()
    val longest = lists.maxOfOrNull { it.size } ?: 0
    for (i in 0 until longest) for (l in lists) l.getOrNull(i)?.let { out.putIfAbsent(it.key, it) }
    return out.values.toList()
}

/**
 * Home from TMDb, as the add-on fills it (actions.py spotlight, rows.py): each hub's rows in his default order, and
 * the Spotlight from the row its setting names (kodi_env.spotlight_source).
 */
class TmdbFeed(
    private val browse: Browse,
    /** A setting's value (the settings store's reader). */
    private val setting: (String) -> String,
) : Feed {
    /** The rows that follow what you watch (Continue Watching, Next Episodes, Recently Watched): their titles by row id. */
    @Volatile var own: (suspend (String) -> List<Title>?)? = null

    /** Rows from the person's add-ons and collections, and the collections' folders. */
    @Volatile var sources: SourceRows? = null

    override val trouble: TmdbTrouble? get() = browse.tmdb.trouble

    override suspend fun hub(id: String): HubFeed = coroutineScope {
        val spot = async { spotlight(id) }
        val specs = HomeLayout.read(setting(HomeLayout.ID))[id].orEmpty().filter { !it.hidden }
        val gate = Semaphore(4)
        val filled = specs.map { spec ->
            async {
                gate.withPermit {
                    try {
                        Rows.load(browse, spec, own, sources)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
            }
        }.awaitAll()
        val rows = specs.zip(filled).mapNotNull { (spec, titles) -> titles.takeIf { it.isNotEmpty() }?.let { FilledRow(spec, it) } }
        HubFeed(spot.await(), rows)
    }

    override suspend fun details(t: Title): Title? = if (t.tmdb > 0) browse.details(t.kind, t.tmdb) else null

    override suspend fun cast(t: Title, season: Int?, episode: Int?): Cast = if (t.tmdb > 0) browse.cast(t, season, episode) else Cast(emptyList())

    /** One row's titles, as Home would show them (Add a Row's preview). */
    suspend fun row(spec: RowSpec): List<Title> = Rows.load(browse, spec, own, sources)

    override suspend fun episodes(show: Title, season: Int): List<Title> = browse.episodes(show, season)

    override suspend fun folder(f: Folder, page: Int, sort: String?): List<Title> = when (f.target) {
        SourceRows.FOLDER -> sources?.folderPage(f.id, sort?.toIntOrNull() ?: 0, page).orEmpty()
        SourceRows.CATALOGUE -> sources?.catalogue(f.id, page).orEmpty()
        Rows.MADE_ROW -> Rows.madeQuery(f)?.let { sources?.custom(it, page) }.orEmpty()
        else -> browse.open(f, page, sort)
    }

    override suspend fun folderTabs(f: Folder): Pair<List<String>, String>? =
        if (f.target == SourceRows.FOLDER) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sources?.folderTabs(f.id) } else null

    override suspend fun person(p: Title): PersonPage? = if (p.tmdb > 0) browse.person(p.tmdb) else null

    override suspend fun logos(items: List<Title>): List<Title> = browse.addLogos(items, items.size)

    override suspend fun search(text: String): Found {
        if (text.isBlank()) return Found.NONE
        val (movies, shows, people) = browse.searchAll(text.trim())
        return Found(movies, shows, people)
    }

    /** The row that feeds this hub's Spotlight ("off" for none): a hub's own pick, or Watch Now's ("main"). */
    fun spotlightSource(hub: String): String {
        val main = setting("spotlight_row").ifEmpty { "trending_all" }
        val own = Rows.spotlightSetting(hub)?.takeIf { hub != "watch" } ?: return main
        val pick = setting(own)
        return if (pick.isEmpty() || pick == "main") main else pick
    }

    /**
     * The Spotlight's titles: those of its row that have a backdrop, as many as Settings › Home › Number of titles,
     * an even number when more than two (the skin's turn takes sides by odd and even places).
     */
    suspend fun spotlight(hub: String): List<Title> {
        val source = spotlightSource(hub)
        if (source == "off") return emptyList()
        val count = setting("spotlight_count").toIntOrNull() ?: 10
        val items = runCatching { Rows.load(browse, RowSpec(source, Shape.LANDSCAPE), own) }.getOrDefault(emptyList())
            .filter { it.fanart.isNotEmpty() }.take(count)
        return if (items.size > 2 && items.size % 2 == 1) items.dropLast(1) else items
    }
}
