package com.prismtv.core.music

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.arr
import com.prismtv.core.net.invoke
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/**
 * Every music source the person ticked, together (music.py's home_rows, merged, search, tracks_of, artist_page,
 * stream). What a source answered is kept half an hour; an older copy, up to three days, is shown at once and the
 * source is asked again behind it, so the page never waits for the slowest source twice.
 */
class MusicHub(
    private val http: Http,
    private val cache: Cache,
    private val setting: (String) -> String,
    private val accounts: () -> Accounts?,
    val library: MusicLibrary,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Runs a refresh behind the page (a worker thread in the app). */
    private val behind: (() -> Unit) -> Unit = { f -> Thread(f).apply { isDaemon = true }.start() },
    /** Sources standing in for the real ones, by kind (tests, the debug build's made-up music). */
    private val standIns: Map<String, MusicSource> = emptyMap(),
    /** Why Listen Now came back empty, for the box's log (sources by kind, hosts and codes; never a link or a name). */
    private val log: (String) -> Unit = {},
    /** The music among the box's own files and its USB drives ([FilesMusic]); null where there is none to read. */
    private val files: com.prismtv.core.files.BoxFiles? = null,
) {
    private var eclipseLinks = ""
    private var eclipseKept: EclipseMusic? = null

    /** The Eclipse add-ons of the links in Settings (the same objects while the links stay). */
    @Synchronized
    fun eclipse(): EclipseMusic {
        val links = setting(ECLIPSE_LINKS)
        eclipseKept?.let { if (links == eclipseLinks) return it }
        eclipseLinks = links
        return EclipseMusic(eclipseLinks(links).map { EclipseAddon(it, http) }, clock).also { eclipseKept = it }
    }

    private val catalog by lazy { CatalogMusic(http, cache, ::eclipse, { setting("region").ifEmpty { "AU" } }, clock, log = log, orYoutube = { on("youtube") }) }

    private fun on(kind: String) = setting("music_$kind") != "false"

    /** A song's loudness from Deezer, for Sound check (null: none, or the made-up music's). Network. */
    fun loudness(track: MusicItem): Double? = if (standIns.isNotEmpty()) null else runCatching { catalog.loudness(track) }.getOrNull()

    /** The source of [kind], or null. */
    fun source(kind: String): MusicSource? {
        standIns[kind]?.let { return it }
        val a = accounts()
        return when (kind) {
            "catalog" -> catalog
            "plex" -> a?.let { PlexMusic(http, it.plex) }
            "jellyfin" -> a?.let { ServerMusic(it.jellyfin) }
            "emby" -> a?.let { ServerMusic(it.emby) }
            "eclipse" -> eclipse()
            FilesMusic.KIND -> files?.let { FilesMusic(it) }
            else -> null
        }
    }

    /**
     * The box's own files are read afresh each time (Android keeps their list; a minute's copy in [files]): a USB drive
     * put in shows at the next look, not after the half hour the other sources' answers are kept.
     */
    private fun local(kind: String) = kind == FilesMusic.KIND

    /** The ticked sources that have something to read (signed in, links typed), in [KINDS] order. */
    fun sources(): List<MusicSource> = KINDS.filter(::on).mapNotNull { k -> source(k)?.takeIf { runCatching { it.ready() }.getOrDefault(false) } }

    /** Anything to play at all? (Listen Now's empty words say what is missing otherwise.) */
    fun anySource(): Boolean = sources().isNotEmpty()

    /** Eclipse add-ons that refused Prism TV (set to Eclipse-only), each said once. */
    fun refused(): List<String> = eclipse().locked.toList().also { eclipse().locked.clear() }

    // -- keeping answers ------------------------------------------------------------------------------------------

    private val asking = ConcurrentHashMap.newKeySet<String>()

    private fun keptText(key: String, fresh: Boolean, produce: () -> String): String {
        val now = clock()
        val kept = if (fresh) null else cache.read(key)
        if (kept != null) {
            if (kept.until >= now) return kept.body
            if (kept.until + STALE_MS > now) {
                if (asking.add(key)) behind {
                    try {
                        val v = produce()
                        cache.write(key, Kept(v, clock() + ttlOf(v)))
                    } catch (_: Exception) {
                    } finally {
                        asking.remove(key)
                    }
                }
                return kept.body
            }
        }
        val v = produce()
        cache.write(key, Kept(v, now + ttlOf(v)))
        return v
    }

    /** Nothing found: asked again in two minutes. */
    private fun ttlOf(v: String) = if (v.length <= 2) 120_000L else KEEP_MS

    private fun itemsText(items: List<MusicItem>) = JsonArray(items.map { it.toJson() }).toString()

    private fun itemsOf(text: String) = parseJson(text).arr.mapNotNull { MusicItem.of(it) }

    private fun rowsText(rows: List<MusicRow>) = JsonArray(rows.map { r ->
        JsonObject(mapOf("title" to JsonPrimitive(r.title), "items" to JsonArray(r.items.map { it.toJson() })))
    }).toString()

    private fun rowsOf(text: String) = parseJson(text).objs.map { o -> MusicRow(o("title").str, o("items").arr.mapNotNull { MusicItem.of(it) }) }

    private fun keptItems(key: String, fresh: Boolean = false, produce: () -> List<MusicItem>) = itemsOf(keptText(key, fresh) { itemsText(produce()) })

    // -- the pages ------------------------------------------------------------------------------------------------

    /**
     * Listen Now: Recently Played (the library), your own rows (For You, New from Your Artists, Artists Like Yours:
     * [yourRows]), then each source's rows, in [KINDS] order.
     */
    fun homeRows(fresh: Boolean = false): List<MusicRow> = com.prismtv.core.diag.Busy.run("music: listen now") { homeRowsNow(fresh) }

    private fun homeRowsNow(fresh: Boolean): List<MusicRow> {
        val out = ArrayList<MusicRow>()
        library.recentRow().takeIf { it.isNotEmpty() }?.let { out += MusicRow("Recently Played", it) }
        val srcs = sources()
        val asks: List<() -> List<MusicRow>> = listOf<() -> List<MusicRow>>({ yourRows(fresh) }) + srcs.map { s ->
            {
                try {
                    if (local(s.kind)) s.rows() else rowsOf(keptText("music:rows:${s.kind}", fresh) { rowsText(s.rows()) })
                } catch (e: Exception) {
                    log("Listen Now: ${s.kind} failed (${e.javaClass.simpleName})")
                    throw e
                }
            }
        }
        val got = parallel(asks)
        out += got[0].orEmpty()
        got.drop(1).forEachIndexed { i, rows ->
            out += rows.orEmpty()
            if (rows.isNullOrEmpty()) log("Listen Now: ${srcs[i].kind} gave ${if (rows == null) "no answer in time" else "no rows"}")
        }
        if (srcs.isEmpty()) log("Listen Now: no music source ready")
        return out
    }

    /**
     * Your own rows from what you like ([ForYou]): For You (your artists' radios in turns), New from Your Artists (the
     * last four months) and Artists Like Yours. They play from the catalogue, so only with it ticked and the Eclipse
     * add-ons there; none until you like or play something. Kept as the other rows, under your artists' names, so a
     * newly liked artist asks again.
     */
    fun yourRows(fresh: Boolean = false): List<MusicRow> {
        // the made-up music of tests and the debug build: only a stand-in catalogue is asked, never Deezer itself
        val cat = if (standIns.isEmpty()) catalog.takeIf { on("catalog") && runCatching { it.ready() }.getOrDefault(false) }
        else standIns["catalog"] as? CatalogMusic
        cat ?: return emptyList()
        val data = library.load()
        val seeds = ForYou.seeds(data)
        if (seeds.isEmpty()) return emptyList()
        val key = "music:yours:" + MusicWords.plain(seeds.joinToString("|") { it.name })
        return rowsOf(keptText(key, fresh) { rowsText(findYourRows(cat, seeds, data)) })
    }

    private fun findYourRows(cat: CatalogMusic, seeds: List<ForYou.Seed>, data: MusicLibrary.Data): List<MusicRow> {
        val ids = parallel(seeds.map { s -> { s.id.ifEmpty { cat.artistIdOf(s.name) } } }, atOnce = 4).map { it.orEmpty() }
        val known = seeds.zip(ids).filter { it.second.isNotEmpty() }
        if (known.isEmpty()) return emptyList()
        val radios = parallel(known.map { (_, id) -> { cat.artistRadio(id, 15) } }, atOnce = 4).map { it.orEmpty() }
        val related = parallel(known.map { (_, id) -> { cat.related(id) } }, atOnce = 4).map { it.orEmpty() }
        val releases = parallel(known.map { (s, id) -> { cat.releases(id, s.name) } }, atOnce = 4).flatMap { it.orEmpty() }
        val today = java.time.Instant.ofEpochMilli(clock()).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return listOf(
            MusicRow("For You", ForYou.mix(radios, data.songs)),
            MusicRow("New from Your Artists", ForYou.fresh(releases, today)),
            MusicRow("Artists Like Yours", ForYou.likeYours(related, seeds)),
        ).filter { it.items.isNotEmpty() }
    }

    /** The library's albums / artists / playlists and every source's, sorted by name (the library's playlists first). */
    fun merged(what: String, fresh: Boolean = false): List<MusicItem> {
        val mine = library.shelf(what)
        val found = parallel(sources().map { s ->
            {
                val read: () -> List<MusicItem> = {
                    when (what) {
                        "albums" -> s.albums()
                        "artists" -> s.artists()
                        else -> s.playlists()
                    }
                }
                if (local(s.kind)) read() else keptItems("music:$what:${s.kind}", fresh, read)
            }
        }).flatMap { it.orEmpty() }.sortedBy(MusicWords::sortName)
        return if (what == "playlists") mine + found else (mine + found).sortedBy(MusicWords::sortName)
    }

    /**
     * Every source's finds, then YouTube's official music videos for the words (Trung, 28 Dec 2026: "it seems I can't
     * search for music videos either by artist or by song"); a server's own music videos come with its search.
     */
    fun search(q: String): Found {
        val videos: () -> Found = { Found(videos = if (standIns.isNotEmpty()) SampleMusic.searchVideos(q) else youtube.searchVideos(q)) }
        val found = parallel(sources().map { s -> { s.search(q) } } + listOf(videos)).fold(Found()) { acc, f -> acc + (f ?: Found()) }
        // the person's own videos first (their servers'), then YouTube's, at most a row's 24 (music.search, 0.99.139)
        return found.copy(videos = found.videos.distinctBy { it.key }.take(MusicVideos.SEARCH_ROW))
    }

    // -- music videos ([MusicVideos]) ---------------------------------------------------------------------------------

    /**
     * The Music Videos tab (Kodi 0.99.144, music.video_rows; his test of Kodi 0.99.143: "the music video page seems to be
     * locked at 9 titles. Also can flesh out the music video page a little? Right now it only populates if you're
     * playing something [...] can it show more than that even if nothing is playing?"). Rows, each left out when it has
     * nothing:
     *  - "<[artist]> on YouTube": the artist playing (or played last), their own videos from the first page of
     *    YouTube's search (Kodi 0.99.145: his box took 15.6 s to open the tab when rows read up to three pages);
     *  - Recently Watched: the music videos played ([MusicLibrary.watchedVideos]; never kept here);
     *  - his own: Jellyfin and Emby;
     *  - the [VIDEO_ARTISTS] artists he listens to most ([MusicLibrary.topArtists]), their own videos (one page each);
     *  - New Music Videos: YouTube Music's New releases page, its music video shelf (Kodi asks the YouTube add-on for
     *    official videos of the last week: Android has no such add-on);
     *  - Top Music Videos: YouTube Music's charts for the box's country, its video chart, none of New's.
     * An artist's row takes its next videos near its end ([rowMore]). YouTube's pages are kept [VIDEO_KEEP_MS]. Network.
     */
    fun videoRows(artist: String, fresh: Boolean = false): List<MusicRow> {
        val a = MusicWords.plainTitle(artist.split(',')[0]).trim()
        nextPages.clear()
        if (standIns.isNotEmpty()) return SampleMusic.videoRows(a, library.watchedVideos()).also { rows ->
            rows.firstOrNull { it.title.endsWith(ON_YOUTUBE) }?.let { nextPages[it.title] = "sample:${it.items.size}" to "" }
        }
        val others = library.topArtists(VIDEO_ARTISTS + 1).map { MusicWords.plainTitle(it).trim() }
            .filter { it.isNotEmpty() && MusicWords.plain(it) != MusicWords.plain(a) }.take(VIDEO_ARTISTS)
        val playing = { if (a.isEmpty()) null else tubePages(a, "", a, VIDEO_MORE, pages = VIDEO_FIRST, fresh = fresh) }
        val own = {
            rowsOf(keptText("music:videos:own", fresh) {
                val servers = sources().filter { it.kind == "jellyfin" || it.kind == "emby" }
                rowsText(parallel(servers.map { s -> { MusicRow("Music Videos on ${if (s.kind == "emby") "Emby" else "Jellyfin"}", s.videos(VIDEOS)) } })
                    .filterNotNull().filter { it.items.isNotEmpty() })
            })
        }
        val theirs = others.map { o -> { tubePages(o, "", o, VIDEO_MORE, pages = VIDEO_FIRST, fresh = fresh) } }
        val new = { keptFor("music:videos:new", fresh) { youtube.newVideos() } }
        val top = { keptFor("music:videos:top", fresh) { youtube.topVideos() } }
        val got = parallel(listOf(playing, own, new, top) + theirs)
        val out = ArrayList<MusicRow>()
        fun tubeRow(who: String, page: Any?) {
            @Suppress("UNCHECKED_CAST") val got = page as? Pair<List<MusicItem>, String> ?: return
            val (items, next) = got
            if (items.isEmpty()) return
            val title = "$who$ON_YOUTUBE"
            out += MusicRow(title, items)
            if (next.isNotEmpty()) nextPages[title] = next to who
        }
        tubeRow(a, got[0])
        library.watchedVideos().takeIf { it.isNotEmpty() }?.let { out += MusicRow(RECENTLY_WATCHED, it) }
        @Suppress("UNCHECKED_CAST") (got[1] as? List<MusicRow>)?.let { out += it }
        others.forEachIndexed { i, o -> tubeRow(o, got[4 + i]) }
        @Suppress("UNCHECKED_CAST") val newOnes = (got[2] as? List<MusicItem>).orEmpty()
        if (newOnes.isNotEmpty()) out += MusicRow(NEW_VIDEOS, newOnes)
        @Suppress("UNCHECKED_CAST") val topOnes = (got[3] as? List<MusicItem>).orEmpty().filter { t -> newOnes.none { it.id == t.id } }
        if (topOnes.isNotEmpty()) out += MusicRow(TOP_VIDEOS, topOnes)
        return out
    }

    /** A YouTube row of the Music Videos tab's next page, by its title: (the page's token, the artist whose videos it keeps). */
    private val nextPages = ConcurrentHashMap<String, Pair<String, String>>()

    /** (Kodi 0.99.144, music.row_has_more) The row [title] has more videos to load. */
    fun rowHasMore(title: String): Boolean = nextPages.containsKey(title)

    /** (Kodi 0.99.144, music.row_more) The next videos of the row [title], none it [have]s already (none at its end). Network. */
    fun rowMore(title: String, have: List<MusicItem>): List<MusicItem> {
        val (token, who) = nextPages.remove(title) ?: return emptyList()
        if (token.startsWith("sample:")) {
            val from = token.removePrefix("sample:").toInt()
            if (from + VIDEO_MORE < SAMPLE_VIDEOS_MAX) nextPages[title] = "sample:${from + VIDEO_MORE}" to who
            return (from until from + VIDEO_MORE).map(SampleMusic::video).filter { v -> have.none { it.id == v.id } }
        }
        val (items, next) = tubePages(who, token, who, VIDEO_MORE, have.mapTo(HashSet()) { it.id })
        if (next.isNotEmpty()) nextPages[title] = next to who
        return items
    }

    /**
     * Videos of YouTube's search for [query] from the page [token] on, at most [pages] pages until [want] are found:
     * [artist]'s own ([MusicVideos.ofArtist]), none [have] holds. (videos, the next page's token or "").
     */
    private fun tubePages(
        query: String, token: String, artist: String, want: Int, have: Set<String> = emptySet(), pages: Int = VIDEO_PAGES, fresh: Boolean = false,
    ): Pair<List<MusicItem>, String> {
        val out = ArrayList<MusicItem>()
        val seen = HashSet(have)
        var t = token
        for (n in 0 until pages) {
            val (found, next) = keptPage(query, t, fresh) ?: return out to ""
            for ((v, official) in found) if (v.id !in seen && MusicVideos.ofArtist(v, official, artist)) {
                seen += v.id
                out += v
            }
            t = next
            if (out.size >= want || t.isEmpty()) break
        }
        return out to t
    }

    /** One page of YouTube's videos for [query] (and whether each is official), kept [VIDEO_KEEP_MS]; null: no answer. */
    private fun keptPage(query: String, token: String, fresh: Boolean): Pair<List<Pair<MusicItem, Boolean>>, String>? {
        val key = "music:ytpage:${MusicWords.plain(query)}|$token"
        val now = clock()
        if (!fresh) cache.read(key)?.takeIf { it.until >= now }?.let { k ->
            runCatching {
                val o = parseJson(k.body) as JsonObject
                o("items").arr.mapNotNull { e -> MusicItem.of(e)?.let { it to ((e as? JsonObject)("official").str == "true") } } to o("next").str
            }.getOrNull()?.let { return it }
        }
        val page = runCatching { youtube.videoPage(query, token) }.getOrNull() ?: return null
        val text = JsonObject(mapOf(
            "next" to JsonPrimitive(page.second),
            "items" to JsonArray(page.first.map { (v, official) -> JsonObject(v.toJson() + ("official" to JsonPrimitive(official.toString()))) }),
        )).toString()
        cache.write(key, Kept(text, now + if (page.first.isEmpty()) 120_000L else VIDEO_KEEP_MS))
        return page
    }

    /** Videos kept [VIDEO_KEEP_MS] (none found: asked again in two minutes). */
    private fun keptFor(key: String, fresh: Boolean, produce: () -> List<MusicItem>): List<MusicItem> {
        val now = clock()
        if (!fresh) cache.read(key)?.takeIf { it.until >= now }?.let { k -> runCatching { itemsOf(k.body) }.getOrNull()?.let { return it } }
        val items = runCatching(produce).getOrDefault(emptyList())
        cache.write(key, Kept(itemsText(items), now + if (items.isEmpty()) 120_000L else VIDEO_KEEP_MS))
        return items
    }

    /**
     * The song's own music video (music.video_for): at its own server, else on YouTube; null when it has none (the
     * Music Video button then is not shown: 0.97.0, his "Only songs with legit music videos should have that option").
     * Kept a day, a miss too, as the add-on keeps YouTube's answer. Network.
     */
    fun videoOf(track: MusicItem): MusicItem? {
        if (standIns.isNotEmpty()) return SampleMusic.videoOf(track)
        if (track.kind == MusicKind.VIDEO) return track
        val key = "music:video:${MusicWords.plain(track.artist.split(',')[0])}|${MusicWords.plain(track.title)}"
        val now = clock()
        cache.read(key)?.takeIf { it.until >= now }?.let { return MusicItem.of(parseJson(it.body)) }
        val found = source(track.src)?.let { s -> runCatching { s.videoOf(track) }.getOrNull() } ?: runCatching { youtube.videoOf(track) }.getOrNull()
        cache.write(key, Kept(found?.toJson()?.toString() ?: "{}", now + 86_400_000L))
        return found
    }

    /**
     * YouTube's picks to play after [video] ([YouTubeUpNext.videosAfter]): a YouTube video's own; a server's video
     * goes by its song's video on YouTube. Network.
     */
    fun videosAfter(video: MusicItem): List<MusicItem> {
        if (standIns.isNotEmpty()) return SampleMusic.videosAfter(video)
        val id = if (video.src == MusicVideos.YOUTUBE) video.id
            else runCatching { youtube.videoOf(video.copy(kind = MusicKind.TRACK)) }.getOrNull()?.id ?: return emptyList()
        return runCatching { youtube.videosAfter(id) }.getOrDefault(emptyList())
    }

    /** A server's music video to play ([MusicStream.NONE]: none). */
    fun videoStream(video: MusicItem): MusicStream =
        runCatching { source(video.src)?.videoStream(video) }.getOrNull() ?: MusicStream.NONE

    /** A genre's or a mood's page (the catalogue's). */
    fun browse(item: MusicItem): List<MusicRow> = rowsOf(keptText("music:browse:${item.id}", false) { rowsText(catalog.browse(item)) })

    fun tracksOf(item: MusicItem): List<MusicItem> =
        if (item.src == "library") library.tracksOf(item)
        else if (local(item.src)) source(item.src)?.tracksOf(item).orEmpty()
        else keptItems("music:tracks:${item.src}:${item.kind.word}:${item.id}") { source(item.src)?.tracksOf(item).orEmpty() }

    fun artistPage(item: MusicItem): ArtistPage {
        val page: () -> String = {
            keptText("music:artist:${item.src}:${item.id}", local(item.src)) {
                val p = source(item.src)?.artistPage(item) ?: ArtistPage()
                JsonObject(mapOf("top" to parseJson(itemsText(p.top))!!, "albums" to parseJson(itemsText(p.albums))!!)).toString()
            }
        }
        val videos: () -> List<MusicItem> = { artistVideos(item.title) }
        val (text, found) = parallel(listOf(page, videos))
        val o = parseJson(text as? String ?: "") as? JsonObject
        @Suppress("UNCHECKED_CAST")
        return ArtistPage(o("top").arr.mapNotNull { MusicItem.of(it) }, o("albums").arr.mapNotNull { MusicItem.of(it) }, (found as? List<MusicItem>).orEmpty())
    }

    /**
     * An artist's music videos for its page (Kodi 0.99.143, his test of 30 Dec 2026: "music video appears in search but
     * still missing in the artist page"; music.artist_videos): his servers' (Jellyfin, Emby) videos whose artist it is
     * first, then the artist's own official videos on YouTube ([YouTubeUpNext.artistVideos], as the Music Videos tab
     * takes them); one of each song, at most a row's [MusicVideos.SEARCH_ROW]. Kept as the page is. Network.
     */
    fun artistVideos(name: String): List<MusicItem> {
        val artist = MusicWords.plainTitle(name.split(',')[0]).trim()
        if (artist.isEmpty()) return emptyList()
        if (standIns.isNotEmpty()) return SampleMusic.searchVideos(artist)
        val who = MusicWords.plain(artist)
        return keptItems("music:artistvideos:$who") {
            val servers = sources().filter { it.kind == "jellyfin" || it.kind == "emby" }
            val own: List<() -> List<MusicItem>> = servers.map { s -> { s.search(artist).videos.filter { who in MusicWords.plain(it.artist) } } }
            val tube: () -> List<MusicItem> = { youtube.artistVideos(artist) }
            val got = parallel(own + listOf(tube)).map { it.orEmpty() }
            val seen = HashSet<String>()
            got.flatten().filter { v ->
                val song = "${MusicWords.plain(v.artist.split(',')[0])}|${MusicWords.plain(v.title)}"
                seen.add(v.key) && seen.add(song)
            }.take(MusicVideos.SEARCH_ROW)
        }
    }

    /** A playable link for a song ([MusicStream.NONE] when there is none). [prefer]: the add-on chosen with "Play from…". */
    fun stream(track: MusicItem, prefer: String? = null): MusicStream = try {
        when {
            prefer != null -> eclipse().stream(if (track.src == "catalog") catalog.complete(track) else track, prefer)
            track.src == "library" -> MusicStream.NONE
            else -> source(track.src)?.stream(track) ?: MusicStream.NONE
        }
    } catch (_: Exception) {
        MusicStream.NONE
    }

    /** "Play from…": each Eclipse add-on's stream for the song. */
    fun streamOptions(track: MusicItem): List<MusicStream> =
        eclipse().options(if (track.src == "catalog") catalog.complete(track) else track)

    private val youtube by lazy { YouTubeUpNext(http, { setting("region").ifEmpty { "AU" } }, clock) }
    private val liking = ConcurrentHashMap<String, Any>()

    /**
     * Songs to go on with when the queue runs out (Up Next's autoplay) and for Start Radio (music.py more_like):
     * YouTube's suggestions for the song ([youtubeLike]), else Deezer's radio of its artist, else the artist's other
     * songs from the song's own source. Kept ten minutes (a minute when none), and asked once at a time per song:
     * Start Radio and autoplay can ask for the same song together.
     */
    fun moreLike(track: MusicItem): List<MusicItem> {
        val key = "music:like:${track.src}:${track.id.ifEmpty { MusicWords.plain(track.title + " " + track.artist) }}"
        synchronized(liking.computeIfAbsent(key) { Any() }) {
            val now = clock()
            cache.read(key)?.takeIf { it.until >= now }?.let { return itemsOf(it.body) }
            val found = findMoreLike(track)
            cache.write(key, Kept(itemsText(found), clock() + if (found.isEmpty()) 60_000L else 600_000L))
            return found
        }
    }

    private fun findMoreLike(track: MusicItem): List<MusicItem> {
        val catalogue = runCatching { eclipse().ready() }.getOrDefault(false)
        if (catalogue) {
            // an artist's station (Start Radio on an artist) is Deezer's radio of the artist, as the add-on's artist_radio
            if (track.title.isNotEmpty()) runCatching { youtubeLike(track) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            runCatching { catalog.radio(track) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return runCatching { artistsSongs(track) }.getOrDefault(emptyList())
    }

    /**
     * YouTube's own suggestions for the song (youtube_like), each found in the catalogue so it plays from the Eclipse
     * add-ons, five asked of Deezer at a time (its limit of questions a second). Off with Settings › Music › YouTube
     * suggestions; Original songs leaves covers out.
     */
    fun youtubeLike(track: MusicItem, limit: Int = 25): List<MusicItem> {
        val how = setting(YT_SUGGEST).ifEmpty { "covers" }
        if (how == "off") return emptyList()
        val artist = MusicWords.plainTitle(track.artist.split(',')[0])
        val seen = hashSetOf(MusicWords.songName(track.title))
        val songs = youtube.after(artist, MusicWords.plainTitle(track.title)).mapNotNull { YouTubeUpNext.asSong(it, how == "covers") }
            .filter { seen.add(MusicWords.songName(it.title)) }
        return parallel(songs.take(limit + 10).map { s -> { catalog.findSong(s.artist, s.title) } }, atOnce = 5)
            .filterNotNull().filter { it.id != track.id }.distinctBy { it.id }.take(limit)
    }

    /**
     * The song on YouTube (music's last resort when no source has it): YouTube Music's own copy of it, found by its
     * first artist and title; null when YouTube has none. Network.
     */
    fun youtubeVideo(t: MusicItem): String? {
        val artist = MusicWords.plainTitle(t.artist.split(',')[0]).trim()
        val title = MusicWords.plainTitle(t.title).trim()
        if (title.isEmpty()) return null
        return youtube.songId(artist, title)
    }

    // -- importing a playlist -------------------------------------------------------------------------------------

    /**
     * A playlist link read ([PlaylistImport]): Deezer's songs as they are, YouTube's and Spotify's as songs to look
     * for. A short link (deezer.page.link, spotify.link) is opened first to find the playlist it leads to. Network.
     */
    fun readLink(text: String): ReadList {
        var link = PlaylistImport.linkOf(text)
        if (link == null && PlaylistImport.isShort(text)) {
            val a = http.get(PlaylistImport.firstLink(text), BROWSER)
            link = if (a.ok) PlaylistImport.linkOf(a.body) else null
        }
        val (kind, id) = link ?: return ReadList(why = "That is not a Spotify, YouTube or Deezer playlist link.")
        return when (kind) {
            "deezer" -> catalog.deezerPlaylist(id)?.let { (name, songs) ->
                ReadList(name, found = songs, why = if (songs.isEmpty()) "Deezer showed no songs in this playlist." else "", cut = songs.size >= PlaylistImport.MAX)
            } ?: ReadList(why = "Deezer did not show this playlist (is it public?).")
            "spotify" -> {
                val a = http.get("https://open.spotify.com/embed/playlist/$id", BROWSER)
                if (a.ok) PlaylistImport.spotifyEmbed(a.body) else ReadList(why = "Spotify did not answer (is the playlist public?).")
            }
            else -> youtube.playlist(id)?.let { (name, songs) -> PlaylistImport.fromYouTube(name, songs).let { if (songs.size >= PlaylistImport.MAX) it.copy(cut = true) else it } }
                ?: ReadList(why = "YouTube did not show this playlist (is it public or unlisted?).")
        }
    }

    /** A song a list names, found in the catalogue: by its ISRC, else each artist and title to try, else null. */
    fun findWanted(w: Wanted): MusicItem? {
        if (w.isrc.isNotEmpty()) catalog.byIsrc(w.isrc)?.let { return it }
        for (artist in PlaylistImport.artistsToTry(w.artist)) for (title in PlaylistImport.titlesToTry(w.title)) {
            catalog.findSong(artist, title)?.let { return it }
        }
        return null
    }

    /**
     * Makes the person's playlist from a list read ([readLink], [PlaylistImport.file]): its songs looked for in the
     * catalogue, five at a time (Deezer's limit), a playlist of the person's own made with the first found and filled
     * as more are. [progress] hears (songs done, songs in all) after each batch. Network; minutes for a long list.
     */
    fun importList(list: ReadList, progress: (Int, Int) -> Unit = { _, _ -> }): Imported {
        if (list.why.isNotEmpty() && list.total == 0) return Imported(list.name, "", 0, 0, why = list.why)
        val name = list.name.ifEmpty { "Imported playlist" }
        var id = ""
        var found = 0
        val missed = ArrayList<Wanted>()
        fun keep(songs: List<MusicItem>) {
            if (songs.isEmpty()) return
            if (id.isEmpty()) id = library.newPlaylist(name).orEmpty()
            if (id.isNotEmpty()) library.addToPlaylist(id, songs)
            found += songs.size
        }
        keep(list.found)
        val total = list.total
        var done = list.found.size
        progress(done, total)
        for (batch in list.songs.chunked(IMPORT_BATCH)) {
            val got = parallel(batch.map { w -> { runCatching { findWanted(w) }.getOrNull() } }, atOnce = 5, waitS = 90)
            batch.forEachIndexed { i, w -> if (got.getOrNull(i) == null) missed += w }
            keep(got.filterNotNull())
            done += batch.size
            progress(done, total)
        }
        return Imported(name, id, total, found, missed, if (found == 0) "None of its songs could be found in the catalogue." else "", list.cut)
    }

    /** The artist's other songs from the song's own source: their top songs, then four albums (the add-on's last way). */
    private fun artistsSongs(track: MusicItem): List<MusicItem> {
        val src = (if (track.src == "library") null else source(track.src)) ?: return emptyList()
        val name = track.artist.split(',')[0].trim()
        if (name.isEmpty()) return emptyList()
        val found = src.search(name)
        val artist = found.artists.firstOrNull { it.title.equals(track.artist, ignoreCase = true) || it.title.equals(name, ignoreCase = true) }
        val out = ArrayList<MusicItem>()
        if (artist != null) {
            val page = src.artistPage(artist)
            out += page.top
            for (album in page.albums.take(4)) {
                if (out.size >= 25) break
                out += src.tracksOf(album)
            }
        }
        if (out.isEmpty()) out += found.tracks
        return out.filter { it.id != track.id }.take(25)
    }


    /** The add-on keys a song can be asked of ("Play from…" picks one). */
    fun addonKey(name: String): String? = eclipse().let { e -> e.order(MusicItem("eclipse", MusicKind.TRACK, "")).firstOrNull { it.name == name }?.key }

    /** Rows and lists of every source dropped (the Eclipse links changed, Refresh). */
    fun forget() {
        eclipseKept = null
        (files as? com.prismtv.core.files.KeptBoxFiles)?.forget()
    }

    companion object {
        /** The catalogue's rows first, then the box's own files (where the add-on has Kodi's own library), as the add-on. */
        val KINDS = listOf("catalog", FilesMusic.KIND, "plex", "jellyfin", "emby", "eclipse")
        val NAMES = mapOf(
            "plex" to "Plex", "jellyfin" to "Jellyfin", "emby" to "Emby", "eclipse" to "Eclipse", "catalog" to "Catalogue",
            "library" to "Your Library", FilesMusic.KIND to "Your Files",
        )
        const val ECLIPSE_LINKS = "eclipse_links"
        /** Settings › Music › YouTube suggestions: off, originals, covers (the default, as the add-on). */
        const val YT_SUGGEST = "yt_suggest"
        const val KEEP_MS = 30 * 60_000L

        /** A server's music videos on the Music Videos tab (music.video_rows: 60). */
        const val VIDEOS = 60

        /** The Music Videos tab (Kodi 0.99.144): the artists played most, a row each. */
        const val VIDEO_ARTISTS = 3
        /** (Kodi 0.99.145) A YouTube row's first fill: one page of its search; the rest as he scrolls. */
        const val VIDEO_FIRST = 1
        /** At most this many of YouTube's pages for one "more", until it brings [VIDEO_MORE] new ones. */
        const val VIDEO_PAGES = 3
        const val VIDEO_MORE = 12
        /** A page of YouTube's videos is kept six hours. */
        const val VIDEO_KEEP_MS = 6 * 3_600_000L
        const val ON_YOUTUBE = " on YouTube"
        const val RECENTLY_WATCHED = "Recently Watched"
        const val NEW_VIDEOS = "New Music Videos"
        const val TOP_VIDEOS = "Top Music Videos"
        /** The made-up "… on YouTube" row stops loading more here (tests, CI). */
        const val SAMPLE_VIDEOS_MAX = 48
        /** Songs looked for together while importing a playlist (progress is said after each batch). */
        const val IMPORT_BATCH = 25
        /** What a browser sends: Spotify's and the short links' pages are for browsers. */
        private val BROWSER = mapOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0", "Accept-Language" to "en")
        const val STALE_MS = 3 * 24 * 3_600_000L

        /** The links in the setting: one or more, spaces, commas or new lines between. */
        fun eclipseLinks(text: String): List<String> =
            text.replace(',', ' ').split(Regex("\\s+")).map { it.trim() }.filter { it.startsWith("http") }.distinct()

        /** The links of [old] then those of [new] not in it yet. */
        fun mergeLinks(old: String, new: String): String = eclipseLinks("$old $new").joinToString(" ")
    }
}
