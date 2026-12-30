package com.prismtv.core.music

import com.prismtv.core.net.Http
import com.prismtv.core.net.invoke
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A song YouTube suggests: its artist, its title, its length in seconds (0: not said). */
data class Suggested(val artist: String, val title: String, val seconds: Int = 0)

/**
 * YouTube's own suggestions after a song (the add-on's youtube_like; Trung, 15 Dec 2026: "the same up next algorithm
 * as Kodi", "I believe Kodi uses YouTube music algorithm"). The add-on asks Kodi's YouTube add-on for the related videos
 * of the song's video and reads each video's title back into a song. Android has no such add-on, so the app asks YouTube
 * Music itself, as its web player does: the song's video by a search of songs, then YouTube Music's Up Next for it (the
 * radio it plays after the song: the "next" answer for the playlist RDAMVM<id>). Its songs come with their artist and
 * title already apart, so no video title has to be read. No key and no sign-in.
 *
 * YouTube has no public interface for this: when an answer is missing or its shape has changed, this finds nothing and
 * Deezer's radio goes on ([MusicHub.moreLike]).
 */
class YouTubeUpNext(
    private val http: Http,
    private val country: () -> String = { "AU" },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The video of a song (YouTube Music's own song where it has it), or null. */
    fun songId(artist: String, title: String): String? {
        val body = ask("search", JsonObject(mapOf("query" to JsonPrimitive("$artist $title"), "params" to JsonPrimitive(SONGS_ONLY)))) ?: return null
        val found = searchResults(body)
        val a = MusicWords.plain(artist)
        val t = MusicWords.songName(title)
        return (found.firstOrNull { MusicWords.songName(it.second.title) == t && a.isNotEmpty() && a in MusicWords.plain(it.second.artist) }
            ?: found.firstOrNull { MusicWords.songName(it.second.title) == t }
            ?: found.firstOrNull())?.first
    }

    /** YouTube Music's Up Next after the video [id], the song itself left out. */
    fun upNext(id: String): List<Suggested> {
        val body = ask("next", JsonObject(mapOf(
            "videoId" to JsonPrimitive(id), "playlistId" to JsonPrimitive("RDAMVM$id"), "isAudioOnly" to JsonPrimitive(true),
            "enablePersistentPlaylistPanel" to JsonPrimitive(true), "tunerSettingValue" to JsonPrimitive("AUTOMIX_SETTING_NORMAL"),
        ))) ?: return emptyList()
        return queueOf(body).filter { it.first != id }.map { it.second }
    }

    /** The song's suggestions: [upNext] of [songId]; empty when YouTube found nothing. */
    fun after(artist: String, title: String): List<Suggested> = songId(artist, title)?.let(::upNext).orEmpty()

    /**
     * A YouTube or YouTube Music playlist (a link's list=…): its name and its songs as YouTube names them, up to [max],
     * a page of 100 at a time; null when YouTube gave nothing (a private list, or its answer changed shape). A mix
     * (RD…) is only ever YouTube's Up Next of its first song, so that is what it gives.
     */
    fun playlist(listId: String, max: Int = PlaylistImport.MAX): Pair<String, List<Suggested>>? {
        if (listId.startsWith("RD")) {
            val body = ask("next", JsonObject(mapOf("playlistId" to JsonPrimitive(listId), "isAudioOnly" to JsonPrimitive(true),
                "enablePersistentPlaylistPanel" to JsonPrimitive(true)))) ?: return null
            return queueOf(body).map { it.second }.takeIf { it.isNotEmpty() }?.let { "YouTube Mix" to it.take(max) }
        }
        var body = ask("browse", JsonObject(mapOf("browseId" to JsonPrimitive("VL$listId")))) ?: return null
        val songs = ArrayList(searchResults(body).map { it.second })
        if (songs.isEmpty()) return null
        val name = listName(body).ifEmpty { "YouTube playlist" }
        var token = continuation(body)
        var pages = 0
        while (token.isNotEmpty() && songs.size < max && pages++ < max / 100 + 1) {
            body = ask("browse", JsonObject(mapOf("continuation" to JsonPrimitive(token)))) ?: break
            val more = searchResults(body)
            if (more.isEmpty()) break
            songs += more.map { it.second }
            token = continuation(body)
        }
        return name to songs.take(max)
    }

    // -- music videos ([MusicVideos]; Trung, 28 Dec 2026) -------------------------------------------------------------

    /** YouTube Music's videos for [query], each with whether YouTube calls it an official music video. */
    fun videos(query: String): List<Pair<MusicItem, Boolean>> {
        if (query.isBlank()) return emptyList()
        val body = ask("search", JsonObject(mapOf("query" to JsonPrimitive(query.trim()), "params" to JsonPrimitive(VIDEOS_ONLY)))) ?: return emptyList()
        return videoResults(body)
    }

    /**
     * The song's own music video on YouTube (music.youtube_video), or null: an official music video that names it
     * ([MusicVideos.legit]), else another upload that passes the add-on's own test.
     */
    fun videoOf(track: MusicItem): MusicItem? {
        val artist = MusicWords.plainTitle(track.artist.split(',')[0]).trim()
        val title = MusicWords.plainTitle(track.title).trim()
        if (artist.isEmpty() || title.isEmpty()) return null
        val clean = track.copy(title = title, artist = artist)
        val found = videos("$artist $title")
        return (found.firstOrNull { (v, official) -> official && MusicVideos.legit(v, true, clean) }
            ?: found.firstOrNull { (v, official) -> !official && MusicVideos.legit(v, false, clean) })?.first
    }

    /**
     * (Kodi 0.99.144) One page of YouTube Music's videos for [query] ([token]: the page after one already read, as
     * [nextToken] gives it), each with whether it is an official music video, and the next page's token ("" at the
     * end). Null when YouTube did not answer.
     */
    fun videoPage(query: String, token: String = ""): Pair<List<Pair<MusicItem, Boolean>>, String>? {
        if (query.isBlank()) return emptyList<Pair<MusicItem, Boolean>>() to ""
        val search = mapOf("query" to JsonPrimitive(query.trim()), "params" to JsonPrimitive(VIDEOS_ONLY))
        val body = when {
            token.isEmpty() -> ask("search", JsonObject(search))
            // a newer answer's own way: the token in the body
            token.startsWith(COMMAND) -> ask("search", JsonObject(mapOf("continuation" to JsonPrimitive(token.removePrefix(COMMAND)))))
            // YouTube Music's search pages as its web player asks them (ytmusicapi's get_continuations)
            else -> ask("search", JsonObject(search), "&ctoken=$token&continuation=$token")
        } ?: return null
        return videoResults(body) to nextToken(body)
    }

    /**
     * (Kodi 0.99.144) New music videos: the "New music videos" shelf of YouTube Music's New releases page (for the box's
     * country), newest first. Empty when YouTube did not answer or its page has no such shelf.
     */
    fun newVideos(): List<MusicItem> {
        val body = ask("browse", JsonObject(mapOf("browseId" to JsonPrimitive(NEW_RELEASES)))) ?: return emptyList()
        return shelfVideos(body)
    }

    /**
     * (Kodi 0.99.144) Top music videos: YouTube Music's charts for the box's country, its music video chart (videos on
     * the shelf itself, or the chart's playlist read), at most [max].
     */
    fun topVideos(max: Int = 50): List<MusicItem> {
        val gl = country().take(2).uppercase().ifEmpty { "AU" }
        val body = ask("browse", JsonObject(mapOf(
            "browseId" to JsonPrimitive(CHARTS),
            "formData" to JsonObject(mapOf("selectedValues" to JsonArray(listOf(JsonPrimitive(gl))))),
        ))) ?: return emptyList()
        shelfVideos(body).takeIf { it.isNotEmpty() }?.let { return it.take(max) }
        val list = chartPlaylist(body) ?: return emptyList()
        val page = ask("browse", JsonObject(mapOf("browseId" to JsonPrimitive(list)))) ?: return emptyList()
        return videoResults(page).map { it.first }.distinctBy { it.id }.take(max)
    }

    /** The artist's own music videos (music.video_rows' "… on YouTube"). */
    fun artistVideos(artist: String): List<MusicItem> =
        videos(MusicWords.plainTitle(artist.split(',')[0])).filter { (v, official) -> MusicVideos.ofArtist(v, official, artist) }.map { it.first }

    /** Music videos found by a search, by the artist or the song ([MusicVideos.found]). */
    fun searchVideos(query: String): List<MusicItem> =
        videos(query).filter { (v, official) -> MusicVideos.found(v, official, query) }.map { it.first }

    /**
     * YouTube's picks after the video [id] (Trung: "using the YouTube algorithm"): YouTube Music's radio of it, as its
     * own player goes on after a video, each pick's official music video (a song's video, where YouTube gives the song
     * as its audio and its video), in order; picks with no video are left out.
     */
    fun videosAfter(id: String): List<MusicItem> {
        val body = ask("next", JsonObject(mapOf(
            "videoId" to JsonPrimitive(id), "playlistId" to JsonPrimitive("RDAMVM$id"),
            "enablePersistentPlaylistPanel" to JsonPrimitive(true), "tunerSettingValue" to JsonPrimitive("AUTOMIX_SETTING_NORMAL"),
        ))) ?: return emptyList()
        return videoQueue(body).filter { it.id != id }
    }

    private fun ask(what: String, extra: JsonObject, params: String = ""): JsonElement? {
        val client = JsonObject(mapOf(
            "clientName" to JsonPrimitive("WEB_REMIX"), "clientVersion" to JsonPrimitive(clientVersion()),
            "hl" to JsonPrimitive("en"), "gl" to JsonPrimitive(country().take(2).uppercase().ifEmpty { "AU" }),
        ))
        val body = JsonObject(mapOf("context" to JsonObject(mapOf("client" to client))) + extra)
        val a = http.post("$BASE/$what?prettyPrint=false$params", body.toString(), HEADERS)
        return if (a.ok) parseJson(a.body) else null
    }

    /** As YouTube Music's own web player says it: 1.<yesterday>.01.00 (a version of today may not be out everywhere yet). */
    private fun clientVersion(): String =
        "1." + DateTimeFormatter.ofPattern("yyyyMMdd").format(Instant.ofEpochMilli(clock() - 86_400_000L).atZone(ZoneOffset.UTC)) + ".01.00"

    companion object {
        const val BASE = "https://music.youtube.com/youtubei/v1"

        /** A search of songs only (YouTube Music's own filter). */
        const val SONGS_ONLY = "EgWKAQIIAWoMEA4QChADEAQQCRAF"

        /** A search of videos only (the same filter's videos: "IQ" for songs' "II"). */
        const val VIDEOS_ONLY = "EgWKAQIQAWoMEA4QChADEAQQCRAF"

        /** YouTube Music's New releases and Charts pages (their browse ids, as its web player and ytmusicapi use them). */
        const val NEW_RELEASES = "FEmusic_new_releases"
        const val CHARTS = "FEmusic_charts"

        /** [nextToken]'s mark on a token the newer way (a continuationCommand, sent in the body). */
        const val COMMAND = "cmd:"

        /**
         * The next page's token of a search answer: its shelf's nextContinuationData (sent as ctoken), else a newer
         * answer's continuationCommand (marked [COMMAND]); "" at the end.
         */
        fun nextToken(body: JsonElement?): String =
            under(body, "nextContinuationData").lastOrNull()?.let { it("continuation").str }?.ifEmpty { null }
                ?: under(body, "continuationCommand").lastOrNull()?.let { it("token").str }?.ifEmpty { null }?.let { COMMAND + it }
                ?: ""

        /** The shelves (carousels) whose heading names videos ("New music videos", "Top music videos", "Video charts"). */
        private fun videoShelves(body: JsonElement?): List<JsonObject> = under(body, "musicCarouselShelfRenderer").filter { shelf ->
            val head = under(shelf("header"), "musicCarouselShelfBasicHeaderRenderer").firstOrNull()
            runs(head?.get("title")).joinToString("").contains("video", ignoreCase = true)
        }

        /** The videos on those shelves (each card's watchEndpoint), none twice. */
        fun shelfVideos(body: JsonElement?): List<MusicItem> = videoShelves(body).flatMap { shelf ->
            under(shelf, "musicTwoRowItemRenderer").mapNotNull { r ->
                val id = under(r("navigationEndpoint"), "watchEndpoint").firstOrNull()?.let { it("videoId").str }.orEmpty()
                val title = runs(r("title")).joinToString("")
                val sub = runs(r("subtitle"))
                val line = if (sub.firstOrNull()?.trim() in KINDS && sub.size > 2) sub.drop(2) else sub
                if (id.isEmpty() || title.isEmpty()) null else MusicVideos.youtube(id, title, artistOf(line))
            }
        }.distinctBy { it.id }

        /** The charts page's music video chart, as a playlist to browse ("VL…"), or null. */
        fun chartPlaylist(body: JsonElement?): String? = videoShelves(body).flatMap { under(it, "musicTwoRowItemRenderer") }
            .firstNotNullOfOrNull { r -> under(r("navigationEndpoint"), "browseEndpoint").firstOrNull()?.let { it("browseId").str }?.takeIf { it.startsWith("VL") } }

        private val HEADERS = mapOf(
            "Origin" to "https://music.youtube.com",
            "Referer" to "https://music.youtube.com/",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0",
            "Accept" to "*/*",
            // the consent page Europe gets first, already answered "no thanks"
            "Cookie" to "SOCS=CAI",
        )

        private val TIME = Regex("^(\\d+):(\\d\\d)(?::(\\d\\d))?$")

        /** 3:05 -> 185, 1:02:03 -> 3723; 0 for anything else. */
        fun seconds(text: String): Int {
            val m = TIME.find(text.trim()) ?: return 0
            val (a, b, c) = m.destructured
            return if (c.isEmpty()) a.toInt() * 60 + b.toInt() else a.toInt() * 3600 + b.toInt() * 60 + c.toInt()
        }

        private fun runs(e: JsonElement?): List<String> = (e as? JsonObject)("runs").objs.map { it("text").str }

        /**
         * The first artist of a byline given as one text ("Artist, Other • Album • 2020" -> "Artist"). A name with "&" in
         * it is kept whole: it is more often one band ("The Mamas & The Papas") than two artists.
         */
        fun firstArtist(byline: String): String =
            byline.split(" • ")[0].split(Regex("\\s*(,|\\sfeat\\.?\\s|\\sft\\.?\\s|\\swith\\s)\\s*", RegexOption.IGNORE_CASE))[0].trim()

        /**
         * The first artist of a byline's runs: YouTube Music gives each artist a run of its own ("Daryl Hall", " & ",
         * "John Oates", " • ", "Album"), so the first run is the first artist whole; a single run is read as text.
         */
        private fun artistOf(runs: List<String>): String =
            if (runs.size > 1 && runs[0].isNotBlank() && '•' !in runs[0]) runs[0].trim() else firstArtist(runs.joinToString(""))

        /**
         * Every object under [key] anywhere in [e], in order; nothing under "counterpart" (the same song as a video)
         * unless [all].
         */
        private fun under(e: JsonElement?, key: String, out: MutableList<JsonObject> = ArrayList(), all: Boolean = false): List<JsonObject> {
            when (e) {
                is JsonObject -> for ((k, v) in e) {
                    if (k == "counterpart" && !all) continue
                    if (k == key && v is JsonObject) out += v else under(v, key, out, all)
                }
                is JsonArray -> e.forEach { under(it, key, out, all) }
                else -> {}
            }
            return out
        }

        /** What kind of video YouTube Music says [o] plays (MUSIC_VIDEO_TYPE_OMV, _ATV, _UGC…), or "". */
        private fun videoType(o: JsonObject): String =
            under(o, "watchEndpointMusicConfig").firstNotNullOfOrNull { it("musicVideoType").str.ifEmpty { null } }.orEmpty()

        /** A video search's videos: each with whether it is an official music video ([MusicVideos.OFFICIAL]). */
        fun videoResults(body: JsonElement?): List<Pair<MusicItem, Boolean>> = under(body, "musicResponsiveListItemRenderer").mapNotNull { r ->
            val id = r("playlistItemData").let { (it as? JsonObject)("videoId").str }.ifEmpty {
                under(r, "watchEndpoint").firstOrNull()?.let { it("videoId").str }.orEmpty()
            }
            val cols = r("flexColumns").objs.map { c -> runs((c("musicResponsiveListItemFlexColumnRenderer") as? JsonObject)("text")) }
            val title = cols.getOrNull(0)?.joinToString("").orEmpty()
            val second = cols.getOrNull(1).orEmpty()
            val line = if (second.firstOrNull()?.trim() in KINDS && second.size > 2) second.drop(2) else second
            val parts = line.joinToString("").split(" • ")
            if (id.isEmpty() || title.isEmpty()) null
            else MusicVideos.youtube(id, title, artistOf(line), parts.lastOrNull()?.let(::seconds) ?: 0) to (videoType(r) == MusicVideos.OFFICIAL)
        }

        /**
         * A "next" answer's official music videos, in order: each pick is given as the song (its audio) with its video as
         * a counterpart, or as the video itself; the official video of each is taken, none twice.
         */
        fun videoQueue(body: JsonElement?): List<MusicItem> {
            val seen = HashSet<String>()
            return under(body, "playlistPanelVideoRenderer", all = true).mapNotNull { r ->
                val id = r("videoId").str
                val title = runs(r("title")).joinToString("")
                if (id.isEmpty() || title.isEmpty() || videoType(r) != MusicVideos.OFFICIAL || !seen.add(id)) return@mapNotNull null
                val byline = runs(r("longBylineText")).ifEmpty { runs(r("shortBylineText")) }
                MusicVideos.youtube(id, title, artistOf(byline), seconds(runs(r("lengthText")).firstOrNull().orEmpty()))
            }
        }

        /** A search's songs: (video, the song). */
        fun searchResults(body: JsonElement?): List<Pair<String, Suggested>> = under(body, "musicResponsiveListItemRenderer").mapNotNull { r ->
            val id = r("playlistItemData").let { (it as? JsonObject)("videoId").str }.ifEmpty {
                under(r, "watchEndpoint").firstOrNull()?.let { it("videoId").str }.orEmpty()
            }
            val cols = r("flexColumns").objs.map { c -> runs((c("musicResponsiveListItemFlexColumnRenderer") as? JsonObject)("text")) }
            val title = cols.getOrNull(0)?.joinToString("").orEmpty()
            val second = cols.getOrNull(1).orEmpty()
            // the unfiltered search starts the line with what it is ("Song • Artist • …")
            val line = if (second.firstOrNull()?.trim() in KINDS && second.size > 2) second.drop(2) else second
            val parts = line.joinToString("").split(" • ")
            // a playlist's songs say their length in a column of its own
            val fixed = r("fixedColumns").objs.firstNotNullOfOrNull { c ->
                runs((c("musicResponsiveListItemFixedColumnRenderer") as? JsonObject)("text")).firstOrNull()?.let(::seconds)?.takeIf { it > 0 }
            }
            if (id.isEmpty() || title.isEmpty()) null
            else id to Suggested(artistOf(line), title, parts.lastOrNull()?.let(::seconds)?.takeIf { it > 0 } ?: fixed ?: 0)
        }

        /** A playlist page's name (its header's title). */
        fun listName(body: JsonElement?): String =
            (under(body, "musicResponsiveHeaderRenderer") + under(body, "musicDetailHeaderRenderer") + under(body, "musicEditablePlaylistDetailHeaderRenderer"))
                .firstNotNullOfOrNull { h -> runs(h("title")).joinToString("").trim().ifEmpty { null } }.orEmpty()

        /** The token for a playlist's next page of songs; "" on its last page. */
        fun continuation(body: JsonElement?): String =
            under(body, "continuationCommand").lastOrNull()?.let { it("token").str }
                ?: under(body, "nextContinuationData").lastOrNull()?.let { it("continuation").str }.orEmpty()

        /** The songs of a "next" answer's queue: (video, the song). */
        fun queueOf(body: JsonElement?): List<Pair<String, Suggested>> = under(body, "playlistPanelVideoRenderer").mapNotNull { r ->
            val id = r("videoId").str
            val title = runs(r("title")).joinToString("")
            val byline = runs(r("longBylineText")).ifEmpty { runs(r("shortBylineText")) }
            val length = runs(r("lengthText")).firstOrNull().orEmpty()
            if (id.isEmpty() || title.isEmpty()) null else id to Suggested(artistOf(byline), title, seconds(length))
        }

        private val KINDS = setOf("Song", "Video", "Episode")

        private val VIDEO_WORDS = Regex(
            "\\s*[(\\[][^)\\]]*(official|video|audio|lyric|visuali|\\bhd\\b|\\b4k\\b|\\bmv\\b|m/v|clip)[^)\\]]*[)\\]]",
            RegexOption.IGNORE_CASE,
        )
        private val NOT_SONGS = listOf("react", "tutorial", "interview", "podcast", "trailer", "teaser", "full album",
            "playlist", "mix 20", "compilation", "behind the scenes")
        private val NEVER = Regex("\\b(karaoke|instrumental|sped up|slowed|nightcore|8d audio|reverb)\\b", RegexOption.IGNORE_CASE)
        private val COVER = Regex("\\b(cover|tribute|in the style of)\\b", RegexOption.IGNORE_CASE)

        /**
         * A suggestion as a song to look for (the add-on's song_of_video): video words such as "(Official Video)" taken
         * out; null for what is not a song as sung (karaoke, instrumental, sped up, slowed, …), for videos about songs
         * (reactions, interviews, …), and for covers when [covers] is off.
         */
        fun asSong(s: Suggested, covers: Boolean): Suggested? {
            val raw = MusicWords.plainTitle(s.title)
            var title = VIDEO_WORDS.replace(raw, "")
            title = title.split(Regex("\\s\\|\\s|\\s//\\s"))[0].trim()
            val low = title.lowercase()
            if (NOT_SONGS.any { it in low }) return null
            val words = raw + " " + s.artist
            if (NEVER.containsMatchIn(words)) return null
            if (!covers && COVER.containsMatchIn(words)) return null
            var artist = s.artist.replace(Regex("\\s*-\\s*topic$|vevo$", RegexOption.IGNORE_CASE), "").trim()
            // a video's title can still say "Artist - Song"
            if (" - " in title) {
                val (a, t) = title.split(" - ", limit = 2).map { it.trim() }
                if (artist.isEmpty() || MusicWords.plain(a) == MusicWords.plain(artist)) {
                    artist = a
                    title = t
                }
            }
            title = title.replace(Regex("\\s*[(\\[]\\s*(lyrics?|audio)\\s*[)\\]]", RegexOption.IGNORE_CASE), "").trim(' ', '"', '\'')
            // version notes ("(2011 Remaster)", "(Single Version)", "(From …)") would stop an exact find in the catalogue
            title = MusicWords.bareTitle(title).ifEmpty { title }
            return if (artist.isNotEmpty() && title.isNotEmpty()) Suggested(artist, title, s.seconds) else null
        }
    }
}
