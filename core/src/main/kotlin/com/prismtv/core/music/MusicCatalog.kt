package com.prismtv.core.music

import com.prismtv.core.music.MusicWords.clean
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.bool
import com.prismtv.core.net.fetch
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The music catalogue (catalog.py, Trung: "Can use publicly sourced things like top billboard, trending. New."): what
 * to browse when the person's own sources only find and play. Two free sources with no key: Apple's charts (the RSS
 * feed generator: Top Songs and Top Albums in the person's region) and Deezer's public API (its chart, new releases,
 * genres, playlists, search, albums, artists, a song's ISRC, an artist's radio). A song from here plays through the
 * Eclipse add-ons ([EclipseMusic]), by its ISRC and its title, artist and length, as Eclipse itself asks.
 */
class CatalogMusic(
    private val http: Http,
    private val cache: Cache,
    private val eclipse: () -> EclipseMusic,
    private val region: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    /** A question that got no answer, by host and code (these are public charts: no key or name in them). */
    private val log: (String) -> Unit = {},
    /** YouTube as the last resort is on (Settings › Music): a song no add-on has plays from there. */
    private val orYoutube: () -> Boolean = { false },
) : MusicSource {
    override val kind = "catalog"

    /**
     * It plays through the Eclipse add-ons, or else from YouTube when that is on: nothing to play with neither. (The AM9
     * Pro's empty Listen Now, 22 Dec 2026: no add-on links on that box, so the charts were hidden although YouTube could
     * play them.)
     */
    override fun ready() = eclipse().ready() || orYoutube()

    fun country(): String = region().trim().lowercase().take(2).takeIf { it.length == 2 && it.all(Char::isLetter) } ?: "au"

    private fun get(url: String, ttlMs: Long = 6 * HOUR): JsonElement? {
        val text = runCatching {
            cache.fetch("cat:$url", ttlMs, clock()) {
                var answer: String? = null
                for (attempt in 0 until 3) {
                    val a = http.get(url)
                    if (!a.ok) {
                        log("Music catalogue: ${hostOf(url)} answered ${if (a.status == 0) "nothing (${a.failure.ifEmpty { "no connection" }})" else a.status.toString()}")
                        break
                    }
                    val err = (parseJson(a.body) as? JsonObject)?.get("error")
                    if (err == null) { answer = a.body; break }
                    // Deezer's codes 4 (too many questions) and 700 (busy): asked again a moment later
                    val code = (err as? JsonObject)("code").int
                    if ((code == 4 || code == 700) && attempt < 2) pause(1500L * (attempt + 1)) else {
                        log("Music catalogue: ${hostOf(url)} said error ${code ?: "?"}")
                        break
                    }
                }
                answer
            }
        }.onFailure { log("Music catalogue: ${hostOf(url)} failed (${it.javaClass.simpleName})") }.getOrNull()
        return parseJson(text)
    }

    private fun hostOf(url: String) = runCatching { java.net.URI(url).host }.getOrNull() ?: "?"

    private fun dz(path: String, params: Map<String, Any?> = emptyMap(), ttlMs: Long = 6 * HOUR) = get(withQuery(DEEZER + path, params), ttlMs)

    private fun data(e: JsonElement?) = (e as? JsonObject)("data").objs

    fun track(m: JsonObject, albumIn: JsonObject? = null): MusicItem {
        val album = albumIn ?: (m("album") as? JsonObject)
        val (title, explicit) = clean(m("title").str)
        val artist = m("artist") as? JsonObject
        return MusicItem(
            kind, MusicKind.TRACK, "dz:${m("id").str}", title = title, explicit = explicit || m("explicit_lyrics").bool == true,
            artist = clean(artist("name").str).first, artistId = "dz:${artist("id").str}", album = clean(album("title").str).first,
            albumId = album("id").str.let { if (it.isEmpty()) "" else "dz:$it" }, duration = m("duration").int ?: 0,
            number = m("track_position").int ?: 0, disc = m("disk_number").int ?: 0, isrc = m("isrc").str,
            art = album("cover_xl").str.ifEmpty { album("cover_big").str },
        )
    }

    fun album(m: JsonObject): MusicItem {
        val (title, explicit) = clean(m("title").str)
        return MusicItem(kind, MusicKind.ALBUM, "dz:${m("id").str}", title = title, explicit = explicit || m("explicit_lyrics").bool == true,
            artist = clean((m("artist") as? JsonObject)("name").str).first, year = m("release_date").str.take(4),
            art = m("cover_xl").str.ifEmpty { m("cover_big").str })
    }

    fun artist(m: JsonObject) = MusicItem(kind, MusicKind.ARTIST, "dz:${m("id").str}", title = clean(m("name").str).first,
        art = m("picture_xl").str.ifEmpty { m("picture_big").str })

    fun playlist(m: JsonObject) = MusicItem(kind, MusicKind.PLAYLIST, "dz:${m("id").str}", title = clean(m("title").str).first,
        art = m("picture_xl").str.ifEmpty { m("picture_big").str }, creator = (m("user") as? JsonObject)("name").str.ifEmpty { "Deezer" })

    private fun appleArt(url: String) = url.replace("100x100bb", "1000x1000bb")

    private fun amSong(r: JsonObject): MusicItem {
        val (title, explicit) = clean(r("name").str)
        return MusicItem(kind, MusicKind.TRACK, "am:${r("id").str}", title = title, explicit = explicit || r("contentAdvisoryRating").str == "Explicit",
            artist = clean(r("artistName").str).first, art = appleArt(r("artworkUrl100").str))
    }

    private fun amAlbum(r: JsonObject): MusicItem {
        val (title, explicit) = clean(r("name").str)
        return MusicItem(kind, MusicKind.ALBUM, "am:${r("id").str}", title = title, explicit = explicit,
            artist = clean(r("artistName").str).first, year = r("releaseDate").str.take(4), art = appleArt(r("artworkUrl100").str))
    }

    private fun appleChart(what: String, n: Int = 50): List<JsonObject> =
        ((get(APPLE.format(country(), n, what)) as? JsonObject)("feed") as? JsonObject)("results").objs

    fun genres(): List<MusicItem> = data(dz("/genre", ttlMs = 7 * DAY)).filter { it("id").str.isNotEmpty() && it("id").str != "0" }.map {
        MusicItem(kind, MusicKind.GENRE, "dz:${it("id").str}", title = clean(it("name").str).first, art = it("picture_xl").str.ifEmpty { it("picture_big").str })
    }

    /** Moods: Deezer has no mood list, so each is its playlists for the word (the first one's picture on the card). */
    fun moods(): List<MusicItem> = parallel(MOODS.map { (title, q) ->
        {
            data(dz("/search/playlist", mapOf("q" to q, "limit" to 1), 7 * DAY)).firstOrNull()?.let {
                MusicItem(kind, MusicKind.MOOD, "mood:$q", title = title, query = q, art = it("picture_xl").str.ifEmpty { it("picture_big").str })
            }
        }
    }, atOnce = 5).filterNotNull()

    override fun rows(): List<MusicRow> {
        val place = COUNTRIES[country()] ?: country().uppercase()
        val found = parallel(listOf(
            { appleChart("songs").map(::amSong) },
            { appleChart("albums").map(::amAlbum) },
            { data(dz("/editorial/0/releases", mapOf("limit" to 50))).map(::album) },
            { dz("/chart/0", mapOf("limit" to 50)) },
            { genres() },
            { moods() },
        ))
        @Suppress("UNCHECKED_CAST")
        fun list(i: Int) = (found[i] as? List<MusicItem>).orEmpty()
        val chart = found[3] as? JsonObject
        return listOf(
            MusicRow("Top Songs in $place", list(0)),
            MusicRow("Top Albums in $place", list(1)),
            MusicRow("New Releases", list(2)),
            MusicRow("Moods", list(5)),
            MusicRow("Genres", list(4)),
            MusicRow("Trending Songs", data(chart("tracks")).map { track(it) }),
            MusicRow("Popular Artists", data(chart("artists")).map(::artist)),
            MusicRow("Popular Playlists", data(chart("playlists")).map(::playlist)),
        ).filter { it.items.isNotEmpty() }
    }

    /** A genre's or a mood's page: rows. */
    fun browse(item: MusicItem): List<MusicRow> {
        val own = item.id.substringAfter(':')
        if (item.kind == MusicKind.GENRE) {
            val calls: List<Pair<String, () -> List<MusicItem>>> = listOf(
                "Top Songs" to { data(dz("/chart/$own/tracks", mapOf("limit" to 50))).map { track(it) } },
                "New Releases" to { data(dz("/editorial/$own/releases", mapOf("limit" to 40))).map(::album) },
                "Top Albums" to { data(dz("/chart/$own/albums", mapOf("limit" to 40))).map(::album) },
                "Artists" to { data(dz("/genre/$own/artists")).map(::artist) },
                "Playlists" to { data(dz("/chart/$own/playlists", mapOf("limit" to 40))).map(::playlist) },
            )
            val got = parallel(calls.map { it.second }, atOnce = 3)
            return calls.mapIndexed { i, c -> MusicRow(c.first, got[i].orEmpty()) }.filter { it.items.isNotEmpty() }
        }
        val q = item.query.ifEmpty { item.title }
        val lists = data(dz("/search/playlist", mapOf("q" to q, "limit" to 30), DAY)).map(::playlist)
        if (lists.isEmpty()) return emptyList()
        val songs = tracksOf(lists[0]).take(50)
        return listOfNotNull(songs.takeIf { it.isNotEmpty() }?.let { MusicRow("Songs for ${item.title}", it) }, MusicRow("Playlists", lists))
    }

    override fun search(q: String): Found {
        val got = parallel(listOf(
            { data(dz("/search", mapOf("q" to q, "limit" to 25), HOUR)).map { track(it) } },
            { data(dz("/search/album", mapOf("q" to q, "limit" to 25), HOUR)).map(::album) },
            { data(dz("/search/artist", mapOf("q" to q, "limit" to 15), HOUR)).map(::artist) },
            { data(dz("/search/playlist", mapOf("q" to q, "limit" to 15), HOUR)).map(::playlist) },
        ))
        return Found(got[1].orEmpty(), got[2].orEmpty(), got[3].orEmpty(), got[0].orEmpty())
    }

    private fun same(a: String?, b: String?) = MusicWords.plain(a) == MusicWords.plain(b)

    /** An album of Apple's chart found at Deezer (the same title by the same artist). */
    private fun deezerAlbum(item: MusicItem): String {
        data(dz("/search/album", mapOf("q" to "${item.artist} ${item.title}", "limit" to 10), 7 * DAY)).firstOrNull {
            same(it("title").str, item.title) && same((it("artist") as? JsonObject)("name").str, item.artist)
        }?.let { return it("id").str }
        return data(dz("/search/album", mapOf("q" to item.title, "limit" to 10), 7 * DAY))
            .firstOrNull { same((it("artist") as? JsonObject)("name").str, item.artist) }?.let { it("id").str }.orEmpty()
    }

    override fun tracksOf(item: MusicItem): List<MusicItem> {
        var own = item.id
        return when (item.kind) {
            MusicKind.ALBUM -> {
                if (own.startsWith("am:")) own = deezerAlbum(item).ifEmpty { return emptyList() }.let { "dz:$it" }
                val album = dz("/album/${own.substring(3)}", ttlMs = 7 * DAY) as? JsonObject
                data(album("tracks")).map { track(it, album) }
            }
            MusicKind.PLAYLIST -> data((dz("/playlist/${own.substring(3)}") as? JsonObject)("tracks")).map { track(it) }
            else -> emptyList()
        }
    }

    override fun artistPage(item: MusicItem): ArtistPage {
        val own = item.id.substring(3)
        val got = parallel(listOf({ dz("/artist/$own/top", mapOf("limit" to 20), DAY) }, { dz("/artist/$own/albums", mapOf("limit" to 60), DAY) }))
        return ArtistPage(data(got[0]).map { track(it) }, data(got[1]).map { album(it).copy(artist = item.title) })
    }

    /**
     * The song's loudness from Deezer ("gain", about LUFS), for Sound check: by its Deezer id, else its ISRC (found
     * from Apple's charts by name). Kept 30 days; null when Deezer has none.
     */
    fun loudness(track: MusicItem): Double? {
        val own = if (track.id.startsWith("dz:")) dz("/track/${track.id.substring(3)}", ttlMs = 30 * DAY) as? JsonObject else null
        own?.get("gain")?.let { g -> (g as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.let { return it } }
        val isrc = track.isrc.ifEmpty { runCatching { complete(track).isrc }.getOrDefault("") }
        if (isrc.isEmpty()) return null
        val m = dz("/track/isrc:$isrc", ttlMs = 30 * DAY) as? JsonObject
        return (m?.get("gain") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
    }

    /** The ISRC, length and album of a song (what the add-ons are asked with), from Deezer. */
    fun complete(track: MusicItem): MusicItem {
        if (track.isrc.isNotEmpty()) return track
        if (track.id.startsWith("dz:")) {
            val m = dz("/track/${track.id.substring(3)}", ttlMs = 30 * DAY) as? JsonObject
            if (m("isrc").str.isNotEmpty()) return track.copy(isrc = m("isrc").str, duration = track.duration.takeIf { it > 0 } ?: (m("duration").int ?: 0))
        } else if (track.id.startsWith("am:")) {
            val q = "artist:\"${track.artist}\" track:\"${track.title}\""
            data(dz("/search", mapOf("q" to q, "limit" to 5), 7 * DAY)).firstOrNull { same(it("title_short").str.ifEmpty { it("title").str }, track.title) }?.let { m ->
                val full = track(m)
                val detail = dz("/track/${m("id").str}", ttlMs = 30 * DAY) as? JsonObject
                return track.copy(
                    album = track.album.ifEmpty { full.album }, albumId = track.albumId.ifEmpty { full.albumId },
                    duration = track.duration.takeIf { it > 0 } ?: full.duration, artistId = track.artistId.ifEmpty { full.artistId },
                    isrc = detail("isrc").str,
                )
            }
        }
        return track
    }

    override fun stream(track: MusicItem) = eclipse().stream(complete(track))

    /**
     * A song of the catalogue by its artist and title (a YouTube suggestion's; the add-on's find_song), or null. The
     * artist must be the same too: Deezer's artist filter is loose, and another artist's version is not the song.
     */
    fun findSong(artist: String, title: String): MusicItem? {
        // the same song whatever version notes either side writes ("(2017 Remaster)", "(feat. …)")
        val name = MusicWords.songName(title)
        data(dz("/search", mapOf("q" to "artist:\"$artist\" track:\"$title\"", "limit" to 5), 7 * DAY)).firstOrNull {
            (MusicWords.songName(it("title_short").str.ifEmpty { it("title").str }) == name || MusicWords.songName(it("title").str) == name) &&
                same((it("artist") as? JsonObject)("name").str, artist)
        }?.let { return track(it) }
        return data(dz("/search", mapOf("q" to "$artist $title", "limit" to 5), 7 * DAY))
            .firstOrNull { same((it("artist") as? JsonObject)("name").str, artist) }?.let { track(it) }
    }

    /** Songs like this one, the free way: Deezer's radio of its artist, the song itself left out. */
    fun radio(track: MusicItem, limit: Int = 25): List<MusicItem> {
        val artist = track.artistId.takeIf { it.startsWith("dz:") && it != "dz:" } ?: artistIdOf(track.artist.split(',')[0])
        if (artist.isEmpty()) return emptyList()
        return artistRadio(artist, 40, HOUR).filter { !same(it.title, track.title) }.take(limit)
    }

    /** The catalogue's id of an artist by name ("dz:…"), the same name only; "" when there is none. */
    fun artistIdOf(name: String): String {
        val n = name.trim()
        if (n.isEmpty()) return ""
        return data(dz("/search/artist", mapOf("q" to n, "limit" to 3), 7 * DAY)).firstOrNull { same(it("name").str, n) }
            ?.let { "dz:${it("id").str}" }.orEmpty()
    }

    /** An artist's radio: their songs and songs of artists like them, as Deezer mixes it. */
    fun artistRadio(id: String, limit: Int = 25, ttlMs: Long = 12 * HOUR): List<MusicItem> =
        data(dz("/artist/${id.removePrefix("dz:")}/radio", mapOf("limit" to limit), ttlMs)).map { track(it) }

    /** Artists like this one (Deezer's related artists). */
    fun related(id: String, limit: Int = 20): List<MusicItem> =
        data(dz("/artist/${id.removePrefix("dz:")}/related", mapOf("limit" to limit), DAY)).map(::artist)

    /** An artist's albums, EPs and singles with the day each came out ("2026-11-28"); compilations left out. */
    fun releases(id: String, artistName: String = ""): List<Pair<MusicItem, String>> =
        data(dz("/artist/${id.removePrefix("dz:")}/albums", mapOf("limit" to 50), 12 * HOUR))
            .filter { it("record_type").str != "compile" }
            .map { m -> album(m).let { a -> if (a.artist.isEmpty()) a.copy(artist = artistName) else a } to m("release_date").str }

    /**
     * A Deezer playlist by its number (a link's): its name and its songs, up to [max]; null when Deezer has no such
     * playlist (or it is private). Deezer gives the first songs with the playlist and the rest 100 at a time.
     */
    fun deezerPlaylist(id: String, max: Int = PlaylistImport.MAX): Pair<String, List<MusicItem>>? {
        val p = dz("/playlist/$id", ttlMs = HOUR) as? JsonObject ?: return null
        if (p("id").str.isEmpty()) return null
        val songs = ArrayList(data(p("tracks")).map { track(it) })
        val total = minOf(p("nb_tracks").int ?: songs.size, max)
        while (songs.size < total) {
            val more = data(dz("/playlist/$id/tracks", mapOf("index" to songs.size, "limit" to 100), HOUR)).map { track(it) }
            if (more.isEmpty()) break
            songs += more
        }
        return clean(p("title").str).first to songs.take(max)
    }

    /** A song of the catalogue by its ISRC (a playlist file's), or null. */
    fun byIsrc(isrc: String): MusicItem? {
        val code = isrc.trim().uppercase().filter(Char::isLetterOrDigit)
        if (code.length != 12) return null
        val m = dz("/track/isrc:$code", ttlMs = 30 * DAY) as? JsonObject ?: return null
        return if (m("id").str.isEmpty() || m("id").str == "0") null else track(m)
    }

    companion object {
        const val DEEZER = "https://api.deezer.com"
        const val APPLE = "https://rss.marketingtools.apple.com/api/v2/%s/music/most-played/%d/%s.json"
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
        val COUNTRIES = mapOf(
            "au" to "Australia", "us" to "the US", "gb" to "the UK", "nz" to "New Zealand", "ca" to "Canada", "ie" to "Ireland",
            "de" to "Germany", "fr" to "France", "nl" to "the Netherlands", "jp" to "Japan", "vn" to "Vietnam",
        )
        val MOODS = listOf(
            "Chill" to "chill", "Feel Good" to "feel good", "Workout" to "workout", "Party" to "party", "Focus" to "focus",
            "Sleep" to "sleep", "Romance" to "love songs", "Heartbreak" to "sad songs", "Throwback" to "throwback", "Road Trip" to "road trip",
        )
    }
}
