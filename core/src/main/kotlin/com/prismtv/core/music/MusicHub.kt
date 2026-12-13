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

    private val catalog by lazy { CatalogMusic(http, cache, ::eclipse, { setting("region").ifEmpty { "AU" } }, clock) }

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
            else -> null
        }
    }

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

    /** Listen Now: Recently Played (the library), then each source's rows, in [KINDS] order. */
    fun homeRows(fresh: Boolean = false): List<MusicRow> {
        val out = ArrayList<MusicRow>()
        library.recentRow().takeIf { it.isNotEmpty() }?.let { out += MusicRow("Recently Played", it) }
        val srcs = sources()
        parallel(srcs.map { s -> { rowsOf(keptText("music:rows:${s.kind}", fresh) { rowsText(s.rows()) }) } }).forEach { out += it.orEmpty() }
        return out
    }

    /** The library's albums / artists / playlists and every source's, sorted by name (the library's playlists first). */
    fun merged(what: String, fresh: Boolean = false): List<MusicItem> {
        val mine = library.shelf(what)
        val found = parallel(sources().map { s ->
            {
                keptItems("music:$what:${s.kind}", fresh) {
                    when (what) {
                        "albums" -> s.albums()
                        "artists" -> s.artists()
                        else -> s.playlists()
                    }
                }
            }
        }).flatMap { it.orEmpty() }.sortedBy(MusicWords::sortName)
        return if (what == "playlists") mine + found else (mine + found).sortedBy(MusicWords::sortName)
    }

    fun search(q: String): Found = parallel(sources().map { s -> { s.search(q) } }).fold(Found()) { acc, f -> acc + (f ?: Found()) }

    /** A genre's or a mood's page (the catalogue's). */
    fun browse(item: MusicItem): List<MusicRow> = rowsOf(keptText("music:browse:${item.id}", false) { rowsText(catalog.browse(item)) })

    fun tracksOf(item: MusicItem): List<MusicItem> =
        if (item.src == "library") library.tracksOf(item)
        else keptItems("music:tracks:${item.src}:${item.kind.word}:${item.id}") { source(item.src)?.tracksOf(item).orEmpty() }

    fun artistPage(item: MusicItem): ArtistPage {
        val text = keptText("music:artist:${item.src}:${item.id}", false) {
            val p = source(item.src)?.artistPage(item) ?: ArtistPage()
            JsonObject(mapOf("top" to parseJson(itemsText(p.top))!!, "albums" to parseJson(itemsText(p.albums))!!)).toString()
        }
        val o = parseJson(text) as? JsonObject
        return ArtistPage(o("top").arr.mapNotNull { MusicItem.of(it) }, o("albums").arr.mapNotNull { MusicItem.of(it) })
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

    /** Songs to go on with when the queue runs out (Up Next's autoplay): Deezer's radio of the artist. */
    fun moreLike(track: MusicItem): List<MusicItem> = if (eclipse().ready()) runCatching { catalog.radio(track) }.getOrDefault(emptyList()) else emptyList()

    /** The add-on keys a song can be asked of ("Play from…" picks one). */
    fun addonKey(name: String): String? = eclipse().let { e -> e.order(MusicItem("eclipse", MusicKind.TRACK, "")).firstOrNull { it.name == name }?.key }

    /** Rows and lists of every source dropped (the Eclipse links changed, Refresh). */
    fun forget() {
        eclipseKept = null
    }

    companion object {
        /** The catalogue's rows first, as the add-on (Kodi's own library is Kodi's alone). */
        val KINDS = listOf("catalog", "plex", "jellyfin", "emby", "eclipse")
        val NAMES = mapOf("plex" to "Plex", "jellyfin" to "Jellyfin", "emby" to "Emby", "eclipse" to "Eclipse", "catalog" to "Catalogue", "library" to "Your Library")
        const val ECLIPSE_LINKS = "eclipse_links"
        const val KEEP_MS = 30 * 60_000L
        const val STALE_MS = 3 * 24 * 3_600_000L

        /** The links in the setting: one or more, spaces, commas or new lines between. */
        fun eclipseLinks(text: String): List<String> =
            text.replace(',', ' ').split(Regex("\\s+")).map { it.trim() }.filter { it.startsWith("http") }.distinct()

        /** The links of [old] then those of [new] not in it yet. */
        fun mergeLinks(old: String, new: String): String = eclipseLinks("$old $new").joinToString(" ")
    }
}
