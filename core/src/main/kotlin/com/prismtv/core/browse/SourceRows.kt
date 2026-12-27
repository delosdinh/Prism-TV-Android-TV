package com.prismtv.core.browse

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.stremio.Addon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/** A row Edit Home's Add a Row offers: its words, the add-on it comes from, where that add-on comes from, the row. */
data class RowChoice(val title: String, val addon: String, val source: String, val row: RowSpec)

/** One tab's source in a collection's folder: its name, and its titles page by page. */
class FolderSource(val title: String, val load: suspend (Int) -> List<Title>)

/**
 * Home rows from the person's own add-ons (the add-on's addon_rows.py) and from collections (kaptain.py).
 *
 * An add-on row shows one or more of an add-on's catalogues, merged; "Because you watched ..." catalogues (one per
 * title watched) are offered as one row that follows them as they change, and so are an add-on's random lists. The
 * titles get their TMDb ids (from the catalogue's own, or IMDb's through TMDb) so they open their pages.
 *
 * A collection (Nuvio's collection format; Kaptain's Mega Collection by default, kaptain.stream) holds folders
 * ("Networks" > "NBC"), each with a cover and its sources: TMDb discover queries, TMDb lists, collections, networks,
 * companies, keywords and people, public Trakt lists, and add-on catalogues (read from the person's own add-ons). A
 * collection is a row of folder tiles; a folder opens the browse page with one tab per source (sources of the same
 * name are one tab). When the person is signed in to Nuvio and the account has collections, those are used instead
 * (Settings › Sources).
 *
 * Add-on links can hold keys: never logged, never in a page's words.
 */
class SourceRows(
    private val http: Http,
    private val cache: Cache,
    private val browse: Browse,
    /** The add-ons' links: typed ones, then Nuvio's and Stremio's. */
    private val links: () -> List<String>,
    /** Where an add-on comes from, for Add a Row's groups: "Nuvio", "Stremio" or [TYPED]. */
    private val sourceOf: (String) -> String = { TYPED },
    private val setting: (String) -> String = { "" },
    /** The Nuvio account's collections (sync_pull_collections), or null when not signed in. Network. */
    private val nuvioCollections: () -> JsonElement? = { null },
    /** A Trakt app's client id: public Trakt lists need only that. "" for none. */
    private val traktId: () -> String = { "" },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // ------------------------------------------------------------------------------------------ keeping

    /** [f] over [items], at most [workers] at a time, in order; a failure gives null for that item. */
    private suspend fun <A, B> each(items: List<A>, workers: Int, f: suspend (A) -> B): List<B?> = coroutineScope {
        val gate = Semaphore(workers)
        items.map { a ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    try {
                        f(a)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
            }
        }.awaitAll()
    }

    private fun kept(key: String, ttlMs: Long, emptyMs: Long = ttlMs, load: () -> JsonElement?): JsonElement? {
        val now = clock()
        cache.read(key)?.takeIf { it.until > now }?.let { k -> parseJson(k.body)?.let { return it } }
        val got = load() ?: return null
        val empty = (got as? JsonArray)?.isEmpty() == true || (got as? JsonObject)?.isEmpty() == true
        cache.write(key, Kept(got.toString(), now + if (empty) emptyMs else ttlMs))
        return got
    }

    /** An add-on's manifest, kept an hour (add-ons such as Bingecat change their catalogues with what you watch). */
    fun addon(link: String): Addon? {
        val m = kept("manifest:$link", HOUR) { parseJson(http.get(Addon.manifestUrl(link)).takeIf { it.ok }?.body) as? JsonObject } as? JsonObject
        return m?.let { Addon(link, it) }
    }

    // --------------------------------------------------------------------------------------- add-on rows

    /** True for a "Because you watched ..." catalogue, "random" for a random-list one, else null (addon_rows.live_kind). */
    private fun liveKind(name: String, id: String): String? = when {
        MERGE.containsMatchIn(name) -> "true"
        RANDOM.containsMatchIn(name) || RANDOM_ID.containsMatchIn(id) -> "random"
        else -> null
    }

    private fun usable(cat: JsonObject): Boolean {
        val kind = cat["type"].str
        if (kind.isEmpty() || kind in NOT_VIDEO || cat["id"].str.isEmpty()) return false
        return cat["extra"].objs.none { it["isRequired"].bool == true }
    }

    /**
     * The add-on's live catalogues as its manifest lists them now ([live] "random": its random lists; "all", "all:movie",
     * "all:series": every list of it, [allCats]).
     */
    private fun mergedCats(link: String, live: String): List<List<String>> {
        if (live in ALL_LIVE) return addon(link)?.manifest?.let { allCats(it, live.substringAfter(':', "").ifEmpty { null }) }.orEmpty()
        val (base, only) = liveParts(live)
        val cats = addon(link)?.manifest?.get("catalogs").objs.filter(::usable)
            .filter { liveKind(it["name"].str.ifEmpty { it["id"].str }, it["id"].str) == base && (only == null || it["type"].str == only) }
        return cats.groupBy { it["type"].str }.toSortedMap().values.flatten().map { listOf(it["type"].str, it["id"].str) }
    }

    /**
     * Every list of an add-on in one row, as Kodi's has it (his friend's Bingecat makes a list for each theme it picks,
     * 23 Dec 2026: "In Kodi, there’s a row that condenses everything (combined, movies or tv show)"): its catalogues
     * shown on Home, Because You Watched ones left out (they have their row), up to [ALL_MAX]; [only] "movie" or
     * "series": that kind's lists, and a mixed list's titles of that kind.
     */
    private fun allCats(manifest: JsonObject, only: String?): List<List<String>> = manifest["catalogs"].objs
        .filter { usable(it) && it["showInHome"].bool != false && liveKind(it["name"].str.ifEmpty { it["id"].str }, it["id"].str) != "true" }
        .mapNotNull { c ->
            val kind = c["type"].str
            val id = c["id"].str
            when {
                only == null || kind == only -> listOf(kind, id)
                kind == "movie" || kind == "series" -> null
                else -> listOf("$kind>$only", id)
            }
        }
        .distinct().take(ALL_MAX)

    /**
     * Add a Row's add-on rows (addon_rows.catalog_choices): every catalogue of a film or show type that shows without
     * a search or a genre; a film and a show catalogue of the same name also as one row of both; a mixed one also as
     * its films only and its shows only; Because You Watched and Random Lists for You first. Network.
     */
    fun catalogChoices(): List<RowChoice> {
        val out = ArrayList<RowChoice>()
        for (link in links()) {
            val a = runCatching { addon(link) }.getOrNull() ?: continue
            val name = a.manifest["name"].str.ifEmpty { link.substringAfter("://").substringBefore('/') }
            val source = sourceOf(link)
            val merged = linkedMapOf("random" to LinkedHashMap<String, MutableList<List<String>>>(), "true" to LinkedHashMap())
            val byName = HashMap<String, RowChoice>()
            val mine = ArrayList<RowChoice>()
            for (cat in a.manifest["catalogs"].objs) {
                if (!usable(cat) || cat["showInHome"].bool == false) continue
                val kind = cat["type"].str
                val id = cat["id"].str
                val title = cat["name"].str.ifEmpty { id }
                val live = liveKind(title, id)
                if (live != null) {
                    merged.getValue(live).getOrPut(kind) { ArrayList() } += listOf(kind, id)
                    continue
                }
                val entry = RowChoice("$title (${TYPE_LABEL[kind] ?: kind.replaceFirstChar { it.uppercase() }})", name, source,
                    RowSpec.addon(link, listOf(listOf(kind, id)), title, srcName = name))
                val twin = byName[title.trim().lowercase()]
                if (twin != null && twin.row.cats.size == 1 && setOf(twin.row.cats[0][0], kind) == setOf("movie", "series")) {
                    // the same list for films and for shows: one row of both, and a row of each
                    val both = RowChoice("$title (${TYPE_LABEL["all"]})", name, source,
                        RowSpec.addon(link, listOf(twin.row.cats[0], listOf(kind, id)), title, srcName = name))
                    val at = mine.indexOf(twin)
                    mine.add(at, both)
                    mine.add(at + 2, entry)
                    byName[title.trim().lowercase()] = both
                    continue
                }
                byName.putIfAbsent(title.trim().lowercase(), entry)
                mine += entry
                if (kind != "movie" && kind != "series") {
                    // a catalogue that mixes films and shows: also its films only and its shows only ("all>movie")
                    for (only in listOf("movie", "series")) {
                        mine += RowChoice("$title (${TYPE_LABEL[only]} only)", name, source,
                            RowSpec.addon(link, listOf(listOf("$kind>$only", id)), title, srcName = name))
                    }
                }
            }
            // an add-on of many lists: all of them in one row, films and shows, films only, shows only
            if (byName.size >= ALL_FROM) {
                val short = name.substringBefore(" - ").trim().ifEmpty { name }
                listOf("all" to null, "all:movie" to "movie", "all:series" to "series").reversed().forEach { (live, only) ->
                    val cats = allCats(a.manifest, only)
                    val label = TYPE_LABEL[only ?: "all"]
                    if (cats.isNotEmpty()) mine.add(0, RowChoice("All Its Lists ($label)", name, source,
                        // its key by the add-on and the kind, not by the lists, which change with what you watch
                        RowSpec.addon(link, cats, "$short ($label)", live = live, srcName = name).copy(k = RowSpec.keyOf(link, listOf(listOf("lists", live))))))
                }
            }
            for ((live, kinds) in merged) mine.addAll(0, liveChoices(live, kinds, name, source, link))
            out += mine
        }
        return out
    }

    /**
     * Add a Row's entries for a row that follows an add-on's changing catalogues ([kinds]: type -> its catalogues now).
     * With films and shows among them, a row of both, a row of the films and a row of the shows (the add-on's
     * addon_rows.live_choices, 0.99.126; Trung: "add separate rows of each for film and tv. Similar to what was done
     * to AI Recommendations"); with one type, its row.
     */
    private fun liveChoices(live: String, kinds: Map<String, List<List<String>>>, name: String, source: String, link: String): List<RowChoice> {
        val order = listOf("movie", "series").filter { kinds[it].orEmpty().isNotEmpty() } +
            kinds.keys.filter { it != "movie" && it != "series" && kinds[it].orEmpty().isNotEmpty() }.sorted()
        if (order.isEmpty()) return emptyList()
        val title = LIVE_TITLES.getValue(live)
        fun entry(label: String, cats: List<List<String>>, only: String?) = RowChoice("$title ($label)", name, source,
            RowSpec.addon(link, cats, title, live = if (only == null) live else "$live:$only", srcName = name))
        val every = order.flatMap { kinds.getValue(it) }
        if (order.size == 1) return listOf(entry(TYPE_LABEL[order[0]] ?: order[0].replaceFirstChar { it.uppercase() }, every, null))
        return listOf(entry(TYPE_LABEL.getValue("all"), every, null)) +
            listOf("movie", "series").filter { kinds[it].orEmpty().isNotEmpty() }.map { entry(TYPE_LABEL.getValue(it), kinds.getValue(it), it) }
    }

    /** One catalogue's titles as the add-on lists them ([cat]: type ("all>movie": one kind of a mixed one) and id). */
    private fun metas(a: Addon, cat: List<String>, per: Int, genre: String? = null): List<Pair<JsonObject, String>> {
        val (kind, only) = cat[0].split('>', limit = 2).let { it[0] to it.getOrNull(1) }
        val key = "addonrow:${a.base}?${a.query}:$kind:${cat[1]}:${genre.orEmpty()}"
        // an empty answer is kept two minutes, not three hours (lists made for the person can come back empty once)
        val list = kept(key, 3 * HOUR, EMPTY_MS) { JsonArray(runCatching { a.catalog(http, kind, cat[1], genre = genre) }.getOrDefault(emptyList())) }.arr
            .mapNotNull { it as? JsonObject }
        return if (only != null) list.filter { it["type"].str == only }.take(per).map { it to only } else list.take(per).map { it to kind }
    }

    /** A card from an add-on's title (IMDb or TMDb ids); null when TMDb doesn't know it. */
    private fun card(meta: JsonObject, kindIn: String): Title? {
        val mid = meta["id"].str
        val imdb = if (mid.startsWith("tt")) mid else meta["imdb_id"].str
        var kind = kindIn.takeIf { it == "movie" || it == "series" } ?: meta["type"].str.takeIf { it == "movie" || it == "series" }
        var tmdb: Int? = null
        if (mid.startsWith("tmdb:")) {
            var rest = mid.removePrefix("tmdb:")
            if (':' in rest) {
                val hint = rest.substringBefore(':')
                rest = rest.substringAfter(':')
                kind = kind ?: if (hint == "tv" || hint == "series") "series" else "movie"
            }
            tmdb = rest.toIntOrNull()
        } else if (imdb.isNotEmpty()) {
            browse.tmdb.findImdb(imdb)?.let { (k, id) ->
                tmdb = id
                kind = kind ?: if (k == Kind.TV) "series" else "movie"
            }
        }
        val id = tmdb ?: return null
        val back = meta["background"].str
        return Title(
            kind = if ((kind ?: "movie") == "movie") Kind.MOVIE else Kind.TV, tmdb = id, imdb = imdb,
            title = meta["name"].str, plot = meta["description"].str, poster = meta["poster"].str, fanart = back,
            landscape = back.ifEmpty { meta["poster"].str }, logo = meta["logo"].str,
            year = year(meta).toIntOrNull(), genres = meta["genres"].arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.take(2),
            rating = meta["imdbRating"].double?.let { Math.round(it * 10) / 10.0 } ?: 0.0,
        )
    }

    /** An add-on row's titles (addon_rows.items): its catalogues merged, each title once; a collection's folders. */
    suspend fun row(spec: RowSpec, limit: Int = 60): List<Title> = withContext(Dispatchers.IO) { rowNow(spec, limit) }

    private suspend fun rowNow(spec: RowSpec, limit: Int): List<Title> {
        if (spec.collection) return folderTiles(spec.cats.firstOrNull()?.firstOrNull().orEmpty())
        if (spec.isGroup && !spec.posters) return groupTiles(spec)
        val per = maxOf(PER_CATALOG, limit)
        val chunks = if (spec.isGroup) {
            // every catalogue's titles in one row (Edit Home › Show all titles as posters), each from its own add-on
            parallel(spec.cats.filter { it.size >= 4 }, 6) { e -> addon(e[3])?.let { a -> splitCats(e[0], e[1]).flatMap { metas(a, it, per) } } }.map { it.orEmpty() }
        } else {
            val a = addon(spec.src) ?: return emptyList()
            val cats = if (spec.live.isNotEmpty()) runCatching { mergedCats(spec.src, spec.live) }.getOrDefault(emptyList()).ifEmpty { spec.cats } else spec.cats
            parallel(cats, 6) { metas(a, it, per) }.map { it.orEmpty() }
        }
        return cards(chunks, limit)
    }

    /** The cards for catalogues' titles taking turns: each title once, those TMDb knows, with their logos. */
    private suspend fun cards(chunks: List<List<Pair<JsonObject, String>>>, limit: Int): List<Title> {
        val seen = HashSet<String>()
        val picked = mixCatalogues(chunks).filter { (m, _) -> m["id"].str.let { it.isNotEmpty() && seen.add(it) } }.take(limit)
        val made = parallel(picked, 8) { (m, k) -> card(m, k) }.filterNotNull()
        // before the logos: a dead logo link makes room for TMDb's
        val found = try {
            checkPictures(made)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            made
        }
        return runCatching { browse.addLogos(found) }.getOrDefault(found)
    }

    /**
     * An add-on's picture links can be dead (addon_rows.check_pictures, 0.84.0: his log had 539 "not found" answers
     * from a ratings-poster service whose token didn't work, and the cards stayed empty). Up to three links of each
     * kind (poster, backdrop, logo) are tried once per server; a kind whose links all answer "not there" is dropped for
     * that server's cards (kept half an hour, six hours when they were there) and TMDb's pictures take their place.
     * A server that can't be reached proves nothing and changes nothing. TMDb's own pictures are never tried.
     */
    internal suspend fun checkPictures(found: List<Title>): List<Title> {
        val kinds = listOf<Pair<String, (Title) -> String>>("poster" to { it.poster }, "fanart" to { it.fanart }, "logo" to { it.logo })
        val asks = ArrayList<Triple<String, String, List<String>>>()
        for ((field, of) in kinds) {
            val servers = LinkedHashMap<String, MutableList<String>>()
            for (t in found) {
                val link = of(t)
                if (!link.startsWith("http://") && !link.startsWith("https://")) continue
                val host = runCatching { java.net.URI(link).rawAuthority.orEmpty().lowercase() }.getOrDefault("")
                if (host.isEmpty() || OWN_PICTURES.any { host.endsWith(it) }) continue
                servers.getOrPut(host) { ArrayList() }.add(link)
            }
            for ((host, links) in servers) asks += Triple(field, host, links)
        }
        if (asks.isEmpty()) return found
        val dead = each(asks, 6) { (field, host, links) ->
            val key = "pictures:$host:$field"
            val now = clock()
            val kept = cache.read(key)?.takeIf { it.until > now }?.body
            val isDead = if (kept != null) {
                kept == "dead"
            } else {
                val answers = links.take(3).map { link ->
                    runCatching { http.get(link, mapOf("Range" to "bytes=0-1023")).status }.getOrDefault(0)
                }
                val gone = answers.isNotEmpty() && answers.all { it in DEAD_ANSWERS }
                cache.write(key, Kept(if (gone) "dead" else "alive", now + if (gone) PICTURES_DEAD_MS else PICTURES_ALIVE_MS))
                gone
            }
            if (isDead) field to host else null
        }.filterNotNull().toSet()
        if (dead.isEmpty()) return found
        fun hostOf(link: String) = runCatching { java.net.URI(link).rawAuthority.orEmpty().lowercase() }.getOrDefault("")
        val stripped = found.map { t ->
            var c = t
            if ("poster" to hostOf(t.poster) in dead) c = c.copy(poster = "", landscape = if (c.landscape == t.poster) "" else c.landscape)
            if ("fanart" to hostOf(t.fanart) in dead) c = c.copy(fanart = "", landscape = if (c.landscape == t.fanart) "" else c.landscape)
            if ("logo" to hostOf(t.logo) in dead) c = c.copy(logo = "")
            // a wide card falls back on the poster only when there is no backdrop
            if (c.landscape.isEmpty() && c.fanart.isNotEmpty()) c = c.copy(landscape = c.fanart)
            c
        }
        // TMDb's poster and backdrop for the cards left without (catalogs.add_pictures)
        return each(stripped, 8) { t ->
            if (t.tmdb <= 0 || (t.kind != Kind.MOVIE && t.kind != Kind.TV) || (t.poster.isNotEmpty() && t.fanart.isNotEmpty())) return@each t
            val d = browse.details(t.kind, t.tmdb) ?: return@each t
            val poster = t.poster.ifEmpty { d.poster }
            val fanart = t.fanart.ifEmpty { d.fanart }
            t.copy(poster = poster, fanart = fanart, landscape = t.landscape.ifEmpty { d.landscape.ifEmpty { fanart.ifEmpty { poster } } })
        }.mapIndexed { i, t -> t ?: stripped[i] }
    }

    // ------------------------------------------------------------------------------------- groups of catalogues

    /**
     * A group row (addon_rows.group_tiles): one wide tile per catalogue, its first title's backdrop under the
     * catalogue's name, opening the catalogue. The catalogues' answers are kept three hours, so it shows at once.
     */
    private suspend fun groupTiles(spec: RowSpec): List<Title> =
        parallel(spec.cats.filter { it.size >= 4 }, 6) { e ->
            val (kind, id, name, link) = e
            val first = runCatching { addon(link)?.let { a -> metas(a, splitCats(kind, id).first(), 3) } }.getOrNull().orEmpty().firstOrNull()?.first
            val back = first?.get("background").str
            val poster = first?.get("poster").str
            Title(
                kind = Kind.FOLDER, title = name, plot = "Open the $name catalogue.",
                landscape = back.ifEmpty { poster }, poster = poster.ifEmpty { back }, fanart = back,
                folder = Folder(CATALOGUE, null, listOf(link, kind, id).joinToString(SEP)),
            )
        }.filterNotNull()

    /**
     * A group's tile opened (addon_rows.open_catalogue): the catalogue's titles, up to 100, as one page of posters.
     * The tile's reference holds the add-on's link: it stays on the box (never shown, logged or sent to the phone).
     */
    suspend fun catalogue(ref: String, page: Int): List<Title> = withContext(Dispatchers.IO) {
        val parts = ref.split(SEP)
        if (page != 1 || parts.size != 3) return@withContext emptyList()
        val a = addon(parts[0]) ?: return@withContext emptyList()
        cards(splitCats(parts[1], parts[2]).map { metas(a, it, CATALOGUE_MAX) }, CATALOGUE_MAX)
    }

    // ------------------------------------------------------------------------------------- collections

    /** The collections (kaptain.collections): the Nuvio account's when it has any, else the collection file's (a day). */
    fun collections(): List<JsonObject> {
        val nuvio = if (setting("collections_nuvio") == "false") null
        else runCatching { kept("kaptain:nuvio", 30 * MINUTE) { nuvioCollections() } }.getOrNull()
        val data = nuvio?.takeIf { collectionList(it).isNotEmpty() } ?: run {
            val link = setting("collections_url").trim().ifEmpty { DEFAULT_COLLECTIONS }
            // a file on the box can't be chosen here: a link only
            if (!link.startsWith("http://") && !link.startsWith("https://")) return emptyList()
            runCatching { kept("kaptain:$link", DAY) { parseJson(http.get(link).takeIf { it.ok }?.body) } }.getOrNull()
        }
        return collectionList(data)
    }

    /** Settings › Sources › Sync collections now: the collections are read again next time (Nuvio's and the link's). */
    fun forgetCollections() {
        val link = setting("collections_url").trim().ifEmpty { DEFAULT_COLLECTIONS }
        for (key in listOf("kaptain:nuvio", "kaptain:$link")) cache.write(key, Kept("", 0))
    }

    private fun collectionList(data: JsonElement?): List<JsonObject> {
        val list = if (data is JsonObject) (data["collections"] ?: data["items"]) else data
        return list.objs.filter { it["folders"].objs.isNotEmpty() }
    }

    private fun find(cid: String) = collections().firstOrNull { it["id"].str == cid }

    /** A collection row's tiles: one per folder (its cover), each opening that folder. */
    fun folderTiles(cid: String): List<Title> {
        val col = find(cid) ?: return emptyList()
        return col["folders"].objs.map { f ->
            val cover = sharper(f["coverImageUrl"].str)
            val wide = !f["tileShape"].str.equals("POSTER", true)
            val name = f["title"].str
            Title(
                kind = Kind.FOLDER, title = if (f["hideTitle"].bool == true && cover.isNotEmpty()) "" else name, subtitle = name,
                landscape = if (wide) cover else "", poster = cover, fanart = sharper(f["heroBackdropUrl"].str), logo = f["titleLogoUrl"].str,
                folder = Folder(FOLDER, null, cid + SEP + f["id"].str),
            )
        }
    }

    /** Add a Row's collections (kaptain.row_choices): each one a row of its folders. */
    fun collectionChoices(): List<RowChoice> = collections().map { c ->
        val folders = c["folders"].objs
        val posters = folders.count { it["tileShape"].str.equals("POSTER", true) }
        val title = c["title"].str
        RowChoice(title, "Collections", COLLECTIONS, RowSpec.addon(RowSpec.KAPTAIN, listOf(listOf(c["id"].str, "")), title,
            shape = if (posters * 2 > folders.size) Shape.POSTER else Shape.LANDSCAPE, srcName = "Collections"))
    }

    /** A folder's collection, the folder and its sources (at most 32), or null when the collection changed. */
    private fun folder(ref: String): Triple<JsonObject, JsonObject, List<FolderSource>>? {
        val cid = ref.substringBefore(SEP)
        val fid = ref.substringAfter(SEP, "")
        val col = find(cid) ?: return null
        val folder = col["folders"].objs.firstOrNull { it["id"].str == fid } ?: return null
        val sources = (folder["sources"] ?: folder["catalogSources"]).objs.mapNotNull { runCatching { loader(it) }.getOrNull() }
        return Triple(col, folder, sources.take(MAX_TABS * 2))
    }

    /** A folder page's tabs (sources of the same name are one) and the collection's name; null when it is gone. */
    fun folderTabs(ref: String): Pair<List<String>, String>? {
        val (col, _, sources) = folder(ref) ?: return null
        return sources.map { it.title }.distinct().take(MAX_TABS) to col["title"].str
    }

    /** One page of a folder's tab: its sources' titles taking turns. */
    suspend fun folderPage(ref: String, tab: Int, page: Int): List<Title> {
        val sources = withContext(Dispatchers.IO) { folder(ref)?.third } ?: return emptyList()
        val name = sources.map { it.title }.distinct().getOrNull(tab) ?: return emptyList()
        val group = sources.filter { it.title == name }
        return interleave(each(group, 3) { s -> s.load(page) }.map { it.orEmpty() })
    }

    private fun media(source: JsonObject): String {
        val kind = source["mediaType"].str.ifEmpty { source["type"].str }.ifEmpty { "movie" }.lowercase()
        return when {
            kind in BOTH -> "both"
            kind == "tv" || kind == "series" || kind == "show" -> "tv"
            else -> "movie"
        }
    }

    /** A folder source as a tab's loader (kaptain.source_loader), or null when it can't be read here. */
    private fun loader(source: JsonObject): FolderSource? {
        val provider = source["provider"].str.ifEmpty { if (source["addonId"].str.isNotEmpty()) "addon" else "tmdb" }.lowercase()
        val media = media(source)
        if (media == "both") {
            val parts = listOf("MOVIE", "TV").mapNotNull { m -> loader(JsonObject(source + mapOf("mediaType" to JsonPrimitive(m), "type" to JsonPrimitive(m)))) }
            if (parts.isEmpty()) return null
            return FolderSource(source["title"].str.ifEmpty { "All" }) { page -> interleave(parts.map { it.load(page) }) }
        }
        val kind = if (media == "movie") Kind.MOVIE else Kind.TV
        val title = source["title"].str.ifEmpty { source["name"].str }.ifEmpty { if (media == "movie") "Movies" else "Series" }
        return when (provider) {
            "tmdb" -> tmdbLoader(source, kind, title)
            "trakt" -> {
                val list = source["traktListId"].str
                if (list.isEmpty() || traktId().isEmpty()) null
                else FolderSource(title) { page -> traktPage(list, if (media == "movie") "movie" else "show", page) }
            }
            "addon" -> addonLoader(source, media, title)
            else -> null
        }
    }

    private fun tmdbLoader(source: JsonObject, kind: Kind, title: String): FolderSource? {
        val type = source["tmdbSourceType"].str.ifEmpty { "DISCOVER" }.uppercase()
        val id = source["tmdbId"].str
        val media = kind.path
        return when {
            type == "DISCOVER" -> {
                val params = (source["tmdbParams"] as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.content }?.filterValues { !it.isNullOrEmpty() }
                    ?: discoverParams(source, media)
                FolderSource(title) { page -> browse.wrap(browse.tmdb.discover(kind, params, page), kind, logos = false) }
            }
            type == "COLLECTION" && id.isNotEmpty() -> FolderSource(title) { page ->
                if (page != 1) emptyList() else browse.wrap(browse.tmdb.collection(id.toIntOrNull() ?: 0)?.get("parts").objs, Kind.MOVIE, logos = false)
            }
            type in FIELDS && id.isNotEmpty() -> {
                val params = discoverParams(source, media) + (FIELDS.getValue(type) to id)
                FolderSource(title) { page -> browse.wrap(browse.tmdb.discover(kind, params, page), kind, logos = false) }
            }
            type == "LIST" && id.isNotEmpty() -> FolderSource(title) { page ->
                browse.wrap(browse.tmdb.get("/list/$id", mapOf("page" to page))?.get("items").objs, null, logos = false)
            }
            else -> null
        }
    }

    /** TMDb's discover parameters for a folder source (Nuvio's camelCase filters to TMDb's names). */
    fun discoverParams(source: JsonObject, media: String): Map<String, Any?> {
        val sort = source["sortBy"].str
        val params = linkedMapOf<String, Any?>("sort_by" to if (Regex("^[a-z_]+\\.(asc|desc)$").matches(sort)) sort else "popularity.desc")
        val filters = source["filters"] as? JsonObject ?: JsonObject(emptyMap())
        for ((key, raw) in filters) {
            val value = when (raw) {
                is JsonArray -> raw.joinToString(",") { it.str }.takeIf { it.isNotEmpty() }
                is JsonPrimitive -> if (raw is JsonNull) null else raw.content.takeIf { it.isNotEmpty() }
                else -> null
            } ?: continue
            if (key == "year") {
                params[if (media == "movie") "primary_release_year" else "first_air_date_year"] = value
                continue
            }
            if (key == "releaseDateGte" || key == "releaseDateLte") {
                params["${if (media == "movie") "primary_release_date" else "first_air_date"}.${key.takeLast(3).lowercase()}"] = value
                continue
            }
            val m = Regex("^(.*?)(Gte|Lte)$").find(key)
            val (base, suffix) = if (m != null) m.groupValues[1] to "." + m.groupValues[2].lowercase() else key to ""
            val name = base.replace(Regex("([A-Z])")) { "_" + it.value.lowercase() } + suffix
            params[name] = if (name == "with_genres" || name == "without_genres") genresFor(value, media) else value
        }
        if (media == "movie" && "watch_region" !in params && "with_watch_providers" in params) params["watch_region"] = browse.tmdb.region
        return params
    }

    /** with_genres for [media]: the other medium's ids swapped for this one's (Action -> Action & Adventure for shows). */
    private fun genresFor(value: String, media: String): String {
        val swap = GENRE_FOR[media].orEmpty()
        return value.replace('|', ',').split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .map { p -> p.toIntOrNull()?.let { (swap[it] ?: it).toString() } ?: p }.distinct().joinToString(",")
    }

    /** One page of a public Trakt list: its TMDb ids in the list's order, then TMDb's cards. */
    private suspend fun traktPage(list: String, kind: String, page: Int): List<Title> {
        val refs = kept("ktrakt:$list:$kind:$page", 6 * HOUR) {
            val a = http.get(
                "https://api.trakt.tv/lists/${enc(list)}/items/$kind?page=$page&limit=$TRAKT_PAGE",
                mapOf("trakt-api-version" to "2", "trakt-api-key" to traktId(), "Content-Type" to "application/json"),
            )
            if (!a.ok) null else JsonArray(parseJson(a.body).objs.mapNotNull { r ->
                val type = r["type"].str
                val tmdb = (r[type] as? JsonObject)?.get("ids")?.let { (it as? JsonObject)?.get("tmdb") }.int
                if ((type == "movie" || type == "show") && tmdb != null) JsonArray(listOf(JsonPrimitive(if (type == "movie") "movie" else "tv"), JsonPrimitive(tmdb))) else null
            })
        }.arr.mapNotNull { (it as? JsonArray)?.let { r -> (if (r[0].str == "movie") Kind.MOVIE else Kind.TV) to (r[1].int ?: 0) } }
        return each(refs, 6) { (k, id) -> browse.details(k, id) }.filterNotNull()
            .filter { it.poster.isNotEmpty() || it.fanart.isNotEmpty() }
    }

    private fun plain(text: String) = text.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** The person's add-on whose manifest id is [id], or one whose id holds it or is held in it (a hosted AIOMetadata's). */
    private fun addonFor(id: String): Addon? {
        val want = plain(id)
        var near: Addon? = null
        for (link in links()) {
            val a = runCatching { addon(link) }.getOrNull() ?: continue
            if (a.id == id) return a
            val have = plain(a.id)
            if (near == null && want.isNotEmpty() && have.isNotEmpty() && (want in have || have in want)) near = a
        }
        return near
    }

    private fun addonLoader(source: JsonObject, media: String, title: String): FolderSource? {
        val id = source["addonId"].str
        val cat = source["catalogId"].str
        val genre = source["genre"].str.ifEmpty { (source["filters"] as? JsonObject)?.get("genre").str }.ifEmpty { null }
        // an AIOMetadata catalogue is read straight from TMDb or Trakt when it says what it stands for: real pages,
        // and no wait for the add-on's server; when that is empty, the add-on is asked
        val native = if ("aiometadata" in plain(id)) nativeSource(source)?.let { loader(JsonObject(it + ("title" to JsonPrimitive(title)))) } else null
        val a = addonFor(id) ?: return native
        val kind = if (media == "movie") "movie" else "series"
        val fromAddon: suspend (Int) -> List<Title> = { page ->
            if (page != 1) emptyList()
            else parallel(metas(a, listOf(kind, cat), 100, genre), 8) { (m, k) -> card(m, k) }.filterNotNull()
        }
        if (native == null) return FolderSource(title, fromAddon)
        return FolderSource(title) { page ->
            runCatching { native.load(page) }.getOrDefault(emptyList()).ifEmpty { if (page == 1) fromAddon(page) else emptyList() }
        }
    }

    /** {catalogue id: its definition} from an AIOMetadata configuration export (Settings › Sources), kept a day. */
    private fun aioCatalogs(): Map<String, JsonObject> {
        val link = setting("aiometa_config").trim()
        if (!link.startsWith("http://") && !link.startsWith("https://")) return emptyMap()
        val data = runCatching { kept("aiometa:$link", DAY) { parseJson(http.get(link).takeIf { it.ok }?.body) } }.getOrNull()
        return (data as? JsonObject)?.get("catalogs").objs.filter { it["id"].str.isNotEmpty() }.associateBy { it["id"].str }
    }

    /** A source naming an AIOMetadata catalogue, as the TMDb or Trakt source it stands for (kaptain.native_source). */
    fun nativeSource(source: JsonObject): Map<String, JsonElement>? {
        val catId = source["catalogId"].str.trim()
        Regex("^(tmdb|trakt)\\.list\\.(\\d+)$", RegexOption.IGNORE_CASE).find(catId)?.let { m ->
            return if (m.groupValues[1].lowercase() == "tmdb") source + mapOf("provider" to p("tmdb"), "tmdbSourceType" to p("LIST"), "tmdbId" to p(m.groupValues[2]))
            else source + mapOf("provider" to p("trakt"), "traktListId" to p(m.groupValues[2]))
        }
        val row = (if (catId.isNotEmpty()) aioCatalogs()[catId] else null) ?: return null
        val meta = row["metadata"] as? JsonObject ?: JsonObject(emptyMap())
        val kind = row["type"].str.ifEmpty { row["displayType"].str }.ifEmpty { source["type"].str }.ifEmpty { source["mediaType"].str }.lowercase()
        val media = if (kind in setOf("series", "tv", "show", "shows", "tvshow")) "TV" else "MOVIE"
        when (row["source"].str.lowercase()) {
            "tmdb" -> {
                val params = ((meta["discover"] as? JsonObject)?.get("params") as? JsonObject)?.filterValues { it !is JsonNull && it.str.isNotEmpty() }
                if (!params.isNullOrEmpty()) return source + mapOf("provider" to p("tmdb"), "tmdbSourceType" to p("DISCOVER"), "mediaType" to p(media), "type" to p(media), "tmdbParams" to JsonObject(params))
                if (meta["listId"].str.isNotEmpty()) return source + mapOf("provider" to p("tmdb"), "tmdbSourceType" to p("LIST"), "tmdbId" to p(meta["listId"].str), "mediaType" to p(media), "type" to p(media))
            }
            "trakt" -> Regex("/lists/(\\d+)").find(meta["url"].str)?.let {
                return source + mapOf("provider" to p("trakt"), "traktListId" to p(it.groupValues[1]), "mediaType" to p(media), "type" to p(media))
            }
        }
        return null
    }

    // -------------------------------------------------------------------------------------- made rows

    /**
     * A made row's titles (custom_rows.items): TMDb's discover for filters and studios (page by page), a person's
     * films and shows taking turns, or a list's first [CustomRows.PER_ROW]. A list that needs a key not added
     * throws, with words that say which.
     */
    suspend fun custom(q: RowQuery, page: Int = 1): List<Title> = withContext(Dispatchers.IO) {
        val c = CustomRows.clean(q) ?: return@withContext emptyList()
        when (c.type) {
            "filters", "studio" -> {
                val kind = if (c.media == "tv") Kind.TV else Kind.MOVIE
                browse.wrap(browse.tmdb.discover(kind, CustomRows.discoverParams(c, browse.tmdb.region), page), kind)
            }
            "person" -> {
                if (page > 1) return@withContext emptyList()
                val p = browse.person(c.id) ?: return@withContext emptyList()
                when (c.media) {
                    "movie" -> p.movies
                    "tv" -> p.shows
                    else -> interleave(listOf(p.movies, p.shows))
                }
            }
            else -> if (page > 1) emptyList() else listTitles(c.url)
        }
    }

    private suspend fun listTitles(url: String): List<Title> {
        val found = CustomRows.parseListUrl(url) ?: return emptyList()
        if (found[0] == "tmdb") return browse.wrap(browse.tmdb.get("/list/${found[1]}", ttlMs = HOUR)?.get("items").objs.take(CustomRows.PER_ROW))
        val refs = kept("customlist:$url", HOUR) { listRefs(found) }.arr
            .mapNotNull { (it as? JsonArray)?.let { r -> (if (r[0].str == "movie") Kind.MOVIE else Kind.TV) to (r[1].int ?: 0) } }
            .take(CustomRows.PER_ROW)
        val out = each(refs, 8) { (k, id) -> browse.details(k, id) }.filterNotNull().filter { it.poster.isNotEmpty() || it.fanart.isNotEmpty() }
        return runCatching { browse.addLogos(out) }.getOrDefault(out)
    }

    /** A list's (kind, TMDb id) pairs in its order, as JSON to keep. */
    private fun listRefs(found: List<String>): JsonElement {
        val refs = ArrayList<JsonElement>()
        fun add(kind: String, id: Int?) {
            if (id != null && id > 0) refs.add(JsonArray(listOf(JsonPrimitive(kind), JsonPrimitive(id))))
        }
        if (found[0] == "mdblist" || found[0] == "mdblist_external") {
            val key = setting("mdblist_api_key").trim()
            if (key.isEmpty()) throw IllegalStateException("MDBList lists need your MDBList API key (Settings › Accounts)")
            val path = if (found[0] == "mdblist_external") "external/lists/${found[1]}/items/" else "lists/${found[1]}/items/"
            val a = http.get("https://api.mdblist.com/$path?apikey=${enc(key)}&limit=100&unified=true")
            if (!a.ok) return JsonArray(emptyList())
            val data = parseJson(a.body)
            val rows = if (data is JsonArray) data.objs else (data as? JsonObject)?.let { it["movies"].objs + it["shows"].objs }.orEmpty()
            for (r in rows) {
                val id = r["id"].int ?: r["tmdbid"].int ?: (r["ids"] as? JsonObject)?.get("tmdb").int
                val kind = r["mediatype"].str.ifEmpty { r["type"].str }.ifEmpty { "movie" }
                add(if (kind == "movie") "movie" else "tv", id)
            }
        } else if (found[0] == "trakt") {
            if (traktId().isEmpty()) throw IllegalStateException("Trakt lists need your Trakt app ID (Settings › Accounts)")
            val a = http.get(
                "https://api.trakt.tv/users/${enc(found[1])}/lists/${enc(found[2])}/items?limit=100&page=1",
                mapOf("trakt-api-version" to "2", "trakt-api-key" to traktId(), "Content-Type" to "application/json"),
            )
            if (!a.ok) return JsonArray(emptyList())
            for (r in parseJson(a.body).objs) {
                val type = r["type"].str
                if (type != "movie" && type != "show") continue
                add(if (type == "movie") "movie" else "tv", ((r[type] as? JsonObject)?.get("ids") as? JsonObject)?.get("tmdb").int)
            }
        }
        return JsonArray(refs)
    }

    /** A list's own name for the row's title (custom_rows.list_name), or "" when it can't be read. */
    fun listName(url: String): String {
        val found = CustomRows.parseListUrl(url) ?: return ""
        return runCatching {
            when (found[0]) {
                "tmdb" -> browse.tmdb.get("/list/${found[1]}", ttlMs = HOUR)?.get("name").str
                "trakt" -> if (traktId().isEmpty()) "" else parseJson(http.get(
                    "https://api.trakt.tv/users/${enc(found[1])}/lists/${enc(found[2])}",
                    mapOf("trakt-api-version" to "2", "trakt-api-key" to traktId(), "Content-Type" to "application/json"),
                ).takeIf { it.ok }?.body).let { (it as? JsonObject)?.get("name").str }
                "mdblist" -> {
                    val key = setting("mdblist_api_key").trim()
                    if (key.isEmpty()) "" else parseJson(http.get("https://api.mdblist.com/lists/${found[1]}?apikey=${enc(key)}").takeIf { it.ok }?.body)
                        .let { d -> ((d as? JsonArray)?.firstOrNull() ?: d) as? JsonObject }?.get("name").str
                }
                else -> ""
            }.orEmpty()
        }.getOrDefault("")
    }

    /** People for a made row (TMDb's search): (id, name, what they are known for). */
    fun findPeople(text: String): List<Triple<Int, String, String>> =
        browse.tmdb.searchPeople(text).mapNotNull { p -> p["id"].int?.let { Triple(it, p["name"].str, p["known_for_department"].str) } }.take(15)

    /** Studios for a made row (TMDb's company search): (id, name, country). */
    fun findStudios(text: String): List<Triple<Int, String, String>> =
        browse.tmdb.get("/search/company", mapOf("query" to text), HOUR)?.get("results").objs
            .mapNotNull { c -> c["id"].int?.let { Triple(it, c["name"].str, c["origin_country"].str) } }.take(20)

    companion object {
        /** check_pictures: a server's pictures that were there are asked again after 6 h, dead ones after half an hour. */
        const val PICTURES_ALIVE_MS = 6 * 3600 * 1000L
        const val PICTURES_DEAD_MS = 30 * 60 * 1000L
        val DEAD_ANSWERS = setOf(401, 403, 404, 410)
        val OWN_PICTURES = listOf("image.tmdb.org")

        const val TYPED = "Typed links"
        const val COLLECTIONS = "Collections"
        const val FOLDER = "kfolder"

        /** A group's tile: one add-on catalogue (its link, kind and id in the reference, [SEP] between). */
        const val CATALOGUE = "acat"
        private const val CATALOGUE_MAX = 100

        /** A group entry's catalogue(s): "movie|series" + "mcu4|mcu4" is one list offered for films and shows. */
        fun splitCats(kind: String, id: String): List<List<String>> {
            val kinds = kind.split('|')
            val ids = id.split('|')
            return if (kinds.size == ids.size) kinds.zip(ids) { k, i -> listOf(k, i) } else listOf(listOf(kinds[0], id))
        }
        const val DEFAULT_COLLECTIONS = "https://gist.githubusercontent.com/ImKaptain/81cf17a4efafdd5c507c9169e73da6ea/raw"
        val SOURCE_ORDER = listOf("Nuvio", "Stremio", TYPED, COLLECTIONS)

        /** Between a collection's id and a folder's in a folder's reference. */
        const val SEP = "\u0001"
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val DAY = 24 * HOUR
        private const val EMPTY_MS = 2 * MINUTE
        private const val PER_CATALOG = 20
        private const val TRAKT_PAGE = 20
        const val MAX_TABS = 16

        private val MERGE = Regex("^(because you watched|because you liked|since you watched|more like|similar to|recommended because|you might like|based on)\\b", RegexOption.IGNORE_CASE)
        private val RANDOM = Regex("\\brandom\\b.{0,24}\\blists?\\b|\\brandom\\b.{0,40}\\bfor you\\b|\\blist of the day\\b", RegexOption.IGNORE_CASE)
        private val RANDOM_ID = Regex("random", RegexOption.IGNORE_CASE)
        private val LIVE_TITLES = mapOf("true" to "Because You Watched", "random" to "Random Lists for You")

        /** Catalogue types that aren't films or shows (live TV, music...): not offered as Home rows. */
        private val NOT_VIDEO = setOf("tv", "channel", "channels", "events", "music", "radio", "podcast", "game", "book", "adult")
        /** An add-on with this many lists (by name) is also offered as one row of all of them ([allCats]), of at most [ALL_MAX]. */
        const val ALL_FROM = 4
        const val ALL_MAX = 16
        val ALL_LIVE = setOf("all", "all:movie", "all:series")

        /**
         * A row's "live" value as its kind and the type it keeps to: "true:movie" is Because You Watched's films
         * alone, "random:series" Random Lists' shows alone (Kodi keeps them as "live" and "live_type"); [ALL_LIVE]
         * values stay whole.
         */
        fun liveParts(live: String): Pair<String, String?> {
            if (live in ALL_LIVE) return live to null
            val base = live.substringBefore(':')
            val only = live.substringAfter(':', "").takeIf { it == "movie" || it == "series" }
            return base to if (base == "true" || base == "random") only else null
        }
        private val TYPE_LABEL = mapOf("movie" to "Movies", "series" to "Shows", "all" to "Movies & Shows", "anime" to "Anime")
        private val BOTH = setOf("all", "both", "any", "movie_tv", "mixed")
        private val FIELDS = mapOf("NETWORK" to "with_networks", "COMPANY" to "with_companies", "KEYWORD" to "with_keywords", "PERSON" to "with_people")
        private val GENRE_FOR = mapOf(
            "tv" to mapOf(28 to 10759, 12 to 10759, 878 to 10765, 14 to 10765, 10752 to 10768),
            "movie" to mapOf(10759 to 28, 10765 to 878, 10768 to 10752),
        )

        private fun p(s: String) = JsonPrimitive(s)
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** A TMDb picture at a size that stays sharp on a 4K screen (collection covers are often small ones). */
        fun sharper(url: String, size: String = "w1280"): String =
            if ("image.tmdb.org/t/p/" in url) url.replaceFirst(Regex("/t/p/(w\\d+|h\\d+)/"), "/t/p/$size/") else url

        private fun year(meta: JsonObject): String {
            val text = meta["releaseInfo"].str.ifEmpty { meta["released"].str }.ifEmpty { meta["year"].str }
            return text.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()
        }

        /** Lists taking turns, each title once (kaptain._interleave). */
        fun interleave(lists: List<List<Title>>): List<Title> {
            val out = LinkedHashMap<String, Title>()
            for (n in 0 until (lists.maxOfOrNull { it.size } ?: 0)) for (l in lists) l.getOrNull(n)?.let { out.putIfAbsent("${it.kind}:${it.tmdb}:${it.title}", it) }
            return out.values.toList()
        }

        /**
         * One list from several catalogues (addon_rows.mix): when each runs in date order (franchise lists, MCU phases)
         * they are merged by date; otherwise they take turns, so neither kind is buried at the end.
         */
        fun mixCatalogues(chunks: List<List<Pair<JsonObject, String>>>): List<Pair<JsonObject, String>> {
            val full = chunks.filter { it.isNotEmpty() }
            if (full.size < 2) return full.firstOrNull().orEmpty()
            fun order(c: List<Pair<JsonObject, String>>): String? {
                val years = c.map { year(it.first) }.filter { it.isNotEmpty() }
                if (years.size < 2 || years.size < c.size * 0.8) return null
                return when {
                    years.toSet().size == 1 -> "flat"
                    years == years.sorted() -> "up"
                    years == years.sortedDescending() -> "down"
                    else -> null
                }
            }
            val orders = full.map(::order)
            val ways = orders.filter { it != "flat" }.toSet()
            if (null !in orders && ways.size <= 1) {
                val flat = full.flatten()
                val when_ = { m: JsonObject -> m["released"].str.take(10).ifEmpty { year(m) } }
                val dated = flat.filter { year(it.first).isNotEmpty() }.let { d -> if (ways == setOf("down")) d.sortedByDescending { when_(it.first) } else d.sortedBy { when_(it.first) } }
                return dated + flat.filter { year(it.first).isEmpty() }
            }
            val out = ArrayList<Pair<JsonObject, String>>()
            for (n in 0 until full.maxOf { it.size }) for (c in full) c.getOrNull(n)?.let(out::add)
            return out
        }
    }
}
