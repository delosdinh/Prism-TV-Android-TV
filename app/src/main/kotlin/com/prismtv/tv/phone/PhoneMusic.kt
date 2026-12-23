package com.prismtv.tv.phone

import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicRow
import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.int
import com.prismtv.core.net.str
import com.prismtv.core.phone.PhoneRequest
import com.prismtv.core.phone.obj
import com.prismtv.tv.music.MusicModel
import com.prismtv.tv.music.MusicPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.CoroutineContext

/**
 * The phone's Music tab (Prism TV on the phone, stage 2; Trung, 21 Dec 2026: "All three stages"): Listen Now, the
 * library's playlists, albums and artists, an album's or a playlist's songs, an artist's page, a genre's rows and
 * search, as the TV's Music page has them. Songs chosen play on the TV. Now Playing's Up Next can be changed from the
 * phone (play now, move, remove, like), and a playlist brought in from a link or a file the phone sends.
 *
 * A song goes to the phone as the TV keeps it (its source and id, so it plays the way it was found), never with the
 * stream it played from (an add-on's link can hold a key).
 */
internal class PhoneMusic(private val tv: PhoneTv, private val main: CoroutineContext) {
    private suspend fun <T> io(f: () -> T): T = withContext(Dispatchers.IO) { f() }
    private suspend fun <T> onMain(f: () -> T): T = withContext(main) { f() }

    private val none = obj("error" to "Music isn’t ready on the TV yet.")

    suspend fun get(route: String, r: PhoneRequest): JsonObject? {
        val m = tv.music ?: return none
        return when (route) {
            "home" -> home(m)
            "shelf" -> shelf(m, r.q("what"))
            "search" -> search(m, r.q("q"))
            "queue" -> queue(m)
            "import" -> obj("busy" to m.importing, "note" to m.importNote)
            else -> null
        }
    }

    suspend fun post(route: String, b: JsonObject): JsonObject? {
        val m = tv.music ?: return none
        return when (route) {
            "open" -> open(m, b)
            "play" -> play(m, b)
            "add" -> add(m, b)
            "like" -> like(m, b)
            "queue" -> queueDo(m, b)
            "import" -> import(m, b)
            "here" -> here(m, b)
            else -> null
        }
    }

    /**
     * Music on the phone (Trung, 23 Dec 2026: "Music should also be able to played in the phone app too. Default
     * should be to the box"): a song's link for the phone's own player, found as the TV finds it. A link that wants the
     * add-on's headers is passed on by the box, so no key reaches the phone; nothing about it is logged. Dolby Atmos is
     * said, for Open in Another App (Infuse).
     */
    private suspend fun here(m: MusicPages, b: JsonObject): JsonObject {
        val w = tv.watchHere ?: return obj("ok" to false, "why" to "Music on the phone isn’t on this box.")
        val item = MusicItem.of(b["item"]) ?: return obj("ok" to false, "why" to "That song couldn’t be found.")
        val s = io { m.hub.stream(item) }
        if (!s.ok || !(s.url.startsWith("https://") || s.url.startsWith("http://"))) {
            return obj("ok" to false, "why" to "None of your music sources has this song for the phone (on the TV it may play from YouTube).")
        }
        val atmos = com.prismtv.core.music.MusicWords.DOLBY_ATMOS in s.quality
        return when (val o = io { w.openSound(s.url, s.headers, s.kind) }) {
            is com.prismtv.core.watch.WatchHere.Opened.Direct -> obj(
                "ok" to true, "url" to o.url, "external" to o.external, "atmos" to atmos, "detail" to s.detail,
                "filename" to "${item.artist} - ${item.title}".take(160),
            )
            is com.prismtv.core.watch.WatchHere.Opened.No -> obj("ok" to false, "why" to o.why, "atmos" to atmos)
            else -> obj("ok" to false, "why" to "This song can’t play on the phone.")
        }
    }

    // -- what the phone shows -------------------------------------------------------------------------------------

    /** The library's liked songs, albums and artists, by key: the hearts on the phone. */
    private fun likedKeys(m: MusicPages): Set<String> =
        runCatching { m.library.load().let { d -> (d.songs + d.albums + d.artists).map { it.key }.toSet() } }.getOrDefault(emptySet())

    private fun card(item: MusicItem, liked: Set<String>): JsonObject {
        val j = item.copy(streamUrl = "", via = "").toJson()
        val extra = buildMap<String, JsonElement> {
            put("key", JsonPrimitive(item.key))
            if (item.line.isNotEmpty()) put("line", JsonPrimitive(item.line))
            if (item.key in liked) put("liked", JsonPrimitive(true))
        }
        return JsonObject(j + extra)
    }

    private fun cards(items: List<MusicItem>, liked: Set<String>) = items.map { card(it, liked) }

    private fun rows(rows: List<MusicRow>, liked: Set<String>) =
        rows.filter { it.items.isNotEmpty() }.map { r -> obj("title" to r.title, "items" to cards(r.items.take(MAX_ROW), liked)) }

    /** Listen Now: Recently Played, your own rows, then each source's (as the TV's, kept half an hour). */
    private suspend fun home(m: MusicPages): JsonObject = io {
        val h = m.hub
        val found = runCatching { h.homeRows(false) }.getOrDefault(emptyList())
        val liked = likedKeys(m)
        val empty = when {
            found.isNotEmpty() -> ""
            !runCatching { h.anySource() }.getOrDefault(false) -> "Choose where your music comes from on the TV: Settings › Media › Music sources."
            runCatching { h.sources().none { it.kind == "catalog" } }.getOrDefault(false) -> MusicModel.NO_CATALOGUE
            else -> "Nothing came from your music sources just now. Try again in a moment."
        }
        obj("rows" to rows(found, liked), "empty" to empty)
    }

    /** The library's playlists (yours first), albums or artists, with every source's. */
    private suspend fun shelf(m: MusicPages, what: String): JsonObject {
        if (what !in SHELVES) return obj("items" to emptyList<Any>())
        return io { obj("items" to cards(runCatching { m.hub.merged(what) }.getOrDefault(emptyList()), likedKeys(m))) }
    }

    private suspend fun search(m: MusicPages, q: String): JsonObject {
        val text = q.trim().take(200)
        if (text.isEmpty()) return obj("songs" to emptyList<Any>(), "albums" to emptyList<Any>(), "artists" to emptyList<Any>(), "playlists" to emptyList<Any>())
        return io {
            val f = runCatching { m.hub.search(text) }.getOrDefault(com.prismtv.core.music.Found())
            val liked = likedKeys(m)
            obj("songs" to cards(f.tracks.take(30), liked), "albums" to cards(f.albums.take(20), liked),
                "artists" to cards(f.artists.take(20), liked), "playlists" to cards(f.playlists.take(20), liked))
        }
    }

    /** An album's or a playlist's songs, an artist's page, or a genre's or a mood's rows. */
    private suspend fun open(m: MusicPages, b: JsonObject): JsonObject {
        val item = MusicItem.of(b["item"]) ?: return obj("error" to "Nothing to open.")
        return io {
            val h = m.hub
            val liked = likedKeys(m)
            when (item.kind) {
                MusicKind.ARTIST -> {
                    val p = runCatching { h.artistPage(item) }.getOrDefault(com.prismtv.core.music.ArtistPage())
                    obj("item" to card(item, liked), "songs" to cards(p.top, liked), "albums" to cards(p.albums, liked))
                }
                MusicKind.GENRE, MusicKind.MOOD -> obj("item" to card(item, liked), "rows" to rows(runCatching { h.browse(item) }.getOrDefault(emptyList()), liked))
                else -> obj("item" to card(item, liked), "songs" to cards(runCatching { h.tracksOf(item) }.getOrDefault(emptyList()), liked),
                    "mine" to (item.src == "library"))
            }
        }
    }

    // -- what the phone does --------------------------------------------------------------------------------------

    private fun items(b: JsonObject): List<MusicItem> = b["items"].arr.mapNotNull { MusicItem.of(it) }.filter { it.isTrack }.take(MAX_PLAY)

    /** Songs play on the TV from the one tapped (or shuffled); not while a film plays there. */
    private suspend fun play(m: MusicPages, b: JsonObject): JsonObject {
        val songs = items(b)
        if (songs.isEmpty()) return obj("ok" to false, "why" to "Nothing to play.")
        if (onMain { tv.videoPlaying() }) return obj("ok" to false, "why" to "Something is playing on the TV. Stop it first.")
        val at = (b["at"].int ?: 0).coerceIn(0, songs.size - 1)
        val ok = onMain { m.playFromPhone(songs, at, b["shuffle"].bool == true) }
        return obj("ok" to ok, "why" to if (ok) "" else "That couldn’t play.")
    }

    /** Play Next or Add to Up Next; with nothing playing, the songs simply play. */
    private suspend fun add(m: MusicPages, b: JsonObject): JsonObject {
        val songs = items(b)
        if (songs.isEmpty()) return obj("ok" to false)
        return onMain {
            val p = m.player
            when {
                p.now == null -> if (tv.videoPlaying()) return@onMain obj("ok" to false, "why" to "Something is playing on the TV. Stop it first.")
                    else m.playFromPhone(songs, 0, false)
                b["where"].str == "next" -> p.playNext(songs)
                else -> p.addToEnd(songs)
            }
            m.nowPlaying.queueChanged()
            obj("ok" to true)
        }
    }

    /** A heart: the song, album or artist into the library, or out of it. */
    private suspend fun like(m: MusicPages, b: JsonObject): JsonObject {
        val item = MusicItem.of(b["item"]) ?: return obj("ok" to false)
        if (item.kind !in setOf(MusicKind.TRACK, MusicKind.ALBUM, MusicKind.ARTIST)) return obj("ok" to false)
        return io { obj("ok" to true, "liked" to m.library.toggle(item)) }
    }

    /** What plays and Up Next, each song with its heart. */
    private suspend fun queue(m: MusicPages): JsonObject {
        val (now, up, playing) = onMain { Triple(m.player.now, m.player.queue.upNext.toList(), m.player.playing) }
        val liked = io { likedKeys(m) }
        return obj(
            "now" to now?.let { card(it, liked) }, "playing" to playing, "up" to cards(up.take(MAX_QUEUE), liked),
            "more" to (up.size - MAX_QUEUE).coerceAtLeast(0),
        )
    }

    /**
     * Up Next from the phone: "jump" (play it now), "move" (by one up or down), "remove", "like". The song's key comes
     * with its place, so a list that changed meanwhile (autoplay added songs, the next song began) still finds it.
     */
    private suspend fun queueDo(m: MusicPages, b: JsonObject): JsonObject {
        val what = b["do"].str
        val key = b["key"].str
        val by = if ((b["by"].int ?: 0) < 0) -1 else 1
        val liking = onMain {
            val p = m.player
            val up = p.queue.upNext
            val i = (b["i"].int ?: -1).takeIf { it in up.indices && up[it].key == key } ?: up.indexOfFirst { it.key == key }
            if (i < 0) return@onMain null
            when (what) {
                "jump" -> p.jump(i)
                "move" -> p.move(i, by)
                "remove" -> p.remove(i)
                "like" -> return@onMain up[i]
            }
            m.nowPlaying.queueChanged()
            null
        }
        if (liking != null) io { m.library.toggle(liking) }
        return queue(m)
    }

    /** A playlist from a link (Spotify, YouTube, Deezer) or a file's text (M3U, CSV, "Artist - Title" lines). */
    private suspend fun import(m: MusicPages, b: JsonObject): JsonObject {
        val link = b["link"].str.trim()
        val text = b["text"].str
        val started = onMain {
            when {
                link.isNotEmpty() -> m.importLink(link.take(2_000))
                text.isNotBlank() -> m.importFile(b["name"].str.take(200), text.take(MAX_FILE))
                else -> false
            }
        }
        return obj("ok" to started, "busy" to m.importing, "note" to if (started) "" else if (m.importing.isNotEmpty()) "Still bringing in “${m.importing}”." else "Nothing to import.")
    }

    companion object {
        val SHELVES = setOf("playlists", "albums", "artists")
        const val MAX_ROW = 40
        const val MAX_PLAY = 500
        const val MAX_QUEUE = 100
        const val MAX_FILE = 3 * 1024 * 1024
    }
}
