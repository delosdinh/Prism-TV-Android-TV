package com.prismtv.core.music

import com.prismtv.core.net.arr
import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Music for the Music page, as the add-on's music.py: one shape for albums, artists, playlists and songs from every
 * source ticked in Settings › Media › Music sources (Trung: "With both music and photos, you can pick the sources
 * (multiple)"). Sources on Android: Plex, Jellyfin, Emby, Eclipse Music add-ons by their links, and the catalogue
 * (Apple's charts and Deezer, played through the Eclipse add-ons). Kodi's own music library is Kodi's alone.
 *
 * A link with a token in it (an Eclipse link, a server's address with its token) is never logged.
 */
enum class MusicKind(val word: String) {
    ALBUM("album"), ARTIST("artist"), PLAYLIST("playlist"), TRACK("track"), GENRE("genre"), MOOD("mood"),

    /** A music video ([MusicVideos]): YouTube's, or a Jellyfin or Emby server's. */
    VIDEO("video");

    companion object {
        fun of(word: String): MusicKind = entries.firstOrNull { it.word == word } ?: TRACK
    }
}

/**
 * An album, an artist, a playlist, a song, a genre or a mood. [title] is an artist's name too. [duration] in seconds.
 * [alts]: the same song's ids at other Eclipse add-ons (a search found it at several). [via]: the add-on a song plays
 * from (Now Playing says it).
 */
data class MusicItem(
    val src: String,
    val kind: MusicKind,
    val id: String,
    val title: String = "",
    val artist: String = "",
    val artistId: String = "",
    val album: String = "",
    val albumId: String = "",
    val art: String = "",
    val year: String = "",
    val genre: String = "",
    val duration: Int = 0,
    val number: Int = 0,
    val disc: Int = 0,
    val isrc: String = "",
    val explicit: Boolean = false,
    val quality: List<String> = emptyList(),
    val streamUrl: String = "",
    val part: String = "",
    val creator: String = "",
    val query: String = "",
    val alts: List<String> = emptyList(),
    val via: String = "",
) {
    /** The same item from the same source (the library and the queue compare by it). */
    val key: String get() = "$src|${kind.word}|$id"

    val isTrack: Boolean get() = kind == MusicKind.TRACK

    /** An artist's card is round (the skin's ListItem.Property(round)). */
    val round: Boolean get() = kind == MusicKind.ARTIST

    /** The card's second line: the artist; a playlist's maker; a genre or mood says nothing. */
    val line: String get() = when (kind) {
        MusicKind.ARTIST, MusicKind.GENRE, MusicKind.MOOD -> ""
        MusicKind.PLAYLIST -> creator
        else -> artist
    }

    fun toJson(): JsonObject = JsonObject(
        buildMap {
            put("src", JsonPrimitive(src))
            put("kind", JsonPrimitive(kind.word))
            put("id", JsonPrimitive(id))
            fun s(k: String, v: String) { if (v.isNotEmpty()) put(k, JsonPrimitive(v)) }
            fun n(k: String, v: Int) { if (v != 0) put(k, JsonPrimitive(v)) }
            s("title", title); s("artist", artist); s("artist_id", artistId); s("album", album); s("album_id", albumId)
            s("art", art); s("year", year); s("genre", genre); n("duration", duration); n("number", number); n("disc", disc)
            s("isrc", isrc); if (explicit) put("explicit", JsonPrimitive(true))
            if (quality.isNotEmpty()) put("quality", JsonArray(quality.map { JsonPrimitive(it) }))
            s("stream_url", streamUrl); s("part", part); s("creator", creator); s("query", query)
            if (alts.isNotEmpty()) put("alts", JsonArray(alts.map { JsonPrimitive(it) }))
        },
    )

    companion object {
        fun of(j: JsonElement?): MusicItem? {
            val o = j as? JsonObject ?: return null
            val src = o("src").str
            val id = o("id").str
            if (src.isEmpty() || id.isEmpty()) return null
            return MusicItem(
                src, MusicKind.of(o("kind").str), id,
                title = o("title").str.ifEmpty { o("name").str }, artist = o("artist").str, artistId = o("artist_id").str,
                album = o("album").str, albumId = o("album_id").str, art = o("art").str, year = o("year").str,
                genre = o("genre").str, duration = o("duration").int ?: 0, number = o("number").int ?: 0,
                disc = o("disc").int ?: 0, isrc = o("isrc").str, explicit = o("explicit").bool == true,
                quality = o("quality").arr.map { it.str }.filter { it.isNotEmpty() }, streamUrl = o("stream_url").str,
                part = o("part").str, creator = o("creator").str, query = o("query").str,
                alts = o("alts").arr.map { it.str }.filter { it.isNotEmpty() },
            )
        }
    }
}

/** What a search finds, by kind. */
data class Found(
    val albums: List<MusicItem> = emptyList(),
    val artists: List<MusicItem> = emptyList(),
    val playlists: List<MusicItem> = emptyList(),
    val tracks: List<MusicItem> = emptyList(),
    /** Music videos (Trung, 28 Dec 2026: found by the artist or the song). */
    val videos: List<MusicItem> = emptyList(),
) {
    val isEmpty: Boolean get() = albums.isEmpty() && artists.isEmpty() && playlists.isEmpty() && tracks.isEmpty() && videos.isEmpty()

    operator fun plus(o: Found) = Found(albums + o.albums, artists + o.artists, playlists + o.playlists, tracks + o.tracks, videos + o.videos)
}

/** An artist's page: their top songs and their albums. */
data class ArtistPage(
    val top: List<MusicItem> = emptyList(),
    val albums: List<MusicItem> = emptyList(),
    /** (Kodi 0.99.143) the artist's music videos: the person's servers' first, then the artist's own on YouTube. */
    val videos: List<MusicItem> = emptyList(),
)

/** A row of cards: its title and items. */
data class MusicRow(val title: String, val items: List<MusicItem>)

/**
 * A song's playable link, the headers it needs, and what the source said of it (its quality labels, its add-on).
 * [kind]: [HLS] or [DASH] when the link is a playlist of parts rather than the file itself (Kodi's player finds that
 * out by looking; Android's must be told), "" for a plain file or when nothing said.
 */
data class MusicStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val quality: List<String> = emptyList(),
    val via: String = "",
    val kind: String = "",
    /** What the add-on says it sends, in words ("FLAC  ·  24-bit  ·  96 kHz"; MusicWords.codecWords), or "". */
    val detail: String = "",
) {
    val ok: Boolean get() = url.isNotEmpty()

    companion object {
        val NONE = MusicStream("")
        const val HLS = "hls"
        const val DASH = "dash"

        /**
         * Another copy of a song to play when [failed] would not play on the box: another add-on's, not the same
         * link; when the one that failed was Dolby Atmos, a plain one first (the box or its sound system may not take
         * Atmos). Null when there is none.
         */
        fun insteadOf(failed: MusicStream, options: List<MusicStream>): MusicStream? {
            val others = options.filter { it.ok && it.url != failed.url && (failed.via.isEmpty() || it.via != failed.via) }
            if (MusicWords.DOLBY_ATMOS in failed.quality) others.firstOrNull { MusicWords.DOLBY_ATMOS !in it.quality }?.let { return it }
            return others.firstOrNull()
        }

        /**
         * What kind of link [url] is: by the type an Eclipse add-on's /stream [answer] gives (mimeType, contentType,
         * type, format, container, manifestType, protocol), else by the link's own ending (.m3u8, .mpd).
         */
        fun kindOf(url: String, answer: JsonObject? = null): String {
            val said = listOf("mimeType", "mime", "contentType", "type", "format", "container", "manifestType", "protocol")
                .joinToString(" ") { answer(it).str }.lowercase()
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                "mpegurl" in said || "m3u8" in said || Regex("\\bhls\\b").containsMatchIn(said) -> HLS
                "dash" in said || "mpd" in said -> DASH
                path.endsWith(".m3u8") || path.endsWith(".m3u") -> HLS
                path.endsWith(".mpd") -> DASH
                else -> ""
            }
        }
    }
}

/** The words of music.py: titles, lengths, quality labels, comparing songs. */
object MusicWords {
    private val EXPLICIT = Regex("\\s*[\\[(]\\s*explicit\\s*[\\])]", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")

    /**
     * A name as a person reads it (clean_title): the marks an add-on puts in its titles taken out (symbols, emoji,
     * private-use signs, the geometric shapes block), "[Explicit]" / "(Explicit)" taken out, spaces tidied.
     * Returns (name, explicit).
     */
    fun clean(text: String?): Pair<String, Boolean> {
        var t = text.orEmpty()
        val explicit = EXPLICIT.containsMatchIn(t)
        t = EXPLICIT.replace(t, "")
        val sb = StringBuilder()
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            val type = Character.getType(cp)
            val drop = type == Character.OTHER_SYMBOL.toInt() || type == Character.PRIVATE_USE.toInt() ||
                type == Character.UNASSIGNED.toInt() || type == Character.SURROGATE.toInt() ||
                type == Character.MODIFIER_SYMBOL.toInt() || cp in 0x25A0..0x25FF
            if (!drop) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return SPACES.replace(sb.toString(), " ").trim(' ', '-', '\u2013', '\u2014', '|', '\u00b7') to explicit
    }

    fun plainTitle(text: String?): String = clean(text).first

    /** 3:05, or 1:02:03; "" for nothing. */
    fun length(seconds: Int): String = when {
        seconds <= 0 -> ""
        seconds >= 3600 -> "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        else -> "%d:%02d".format(seconds / 60, seconds % 60)
    }

    val LOSSLESS = setOf("flac", "alac", "wav", "aiff", "aif", "ape", "wv", "dsf", "dff", "pcm")
    val ATMOS = setOf(
        "eac3_joc", "truehd_atmos", "eac3_ddp_atmos", "eac3", "ec-3", "ec3", "e-ac-3", "ddp", "ddp_atmos",
        "dolby_atmos", "atmos", "atmos_ec-3",
    )
    const val DOLBY_ATMOS = "Dolby Atmos"
    const val LOSSLESS_WORD = "Lossless"
    const val HI_RES = "Hi-Res Lossless"

    /**
     * Apple Music's two labels in words (quality_of): "Dolby Atmos" for a Dolby Atmos stream (music shops send it
     * as E-AC-3), "Lossless" for a lossless codec, "Hi-Res Lossless" when also more than 16 bits or 48 kHz.
     */
    fun qualityOf(codec: String?, bits: Int = 0, rate: Int = 0, atmos: Boolean = false): List<String> {
        val c = codec.orEmpty().lowercase().replace(' ', '_')
        val out = ArrayList<String>()
        if (atmos || c in ATMOS || "atmos" in c) out += DOLBY_ATMOS
        if (c in LOSSLESS || c.startsWith("pcm")) out += if (bits > 16 || rate > 48000) HI_RES else LOSSLESS_WORD
        return out
    }

    private val CODEC_NAMES = mapOf(
        "eac3" to "E-AC-3", "ec-3" to "E-AC-3", "eac3_joc" to "E-AC-3 JOC", "ac3" to "AC-3", "flac" to "FLAC",
        "alac" to "ALAC", "aac" to "AAC", "mp3" to "MP3", "opus" to "Opus", "vorbis" to "Vorbis", "mp4a" to "AAC",
    )

    /** What an add-on's /stream answer says it sends, in words: "FLAC  ·  24-bit  ·  96 kHz", or "" (_codec_words). */
    fun codecWords(answer: JsonObject?): String {
        if (answer == null) return ""
        val codec = answer("codec").str.trim().ifEmpty { answer("container").str.trim() }.ifEmpty { answer("format").str.trim() }
        val out = ArrayList<String>()
        if (codec.isNotEmpty()) out += CODEC_NAMES[codec.lowercase()] ?: codec.uppercase()
        // as the add-on: a bit depth or rate that isn't a number drops both
        val bitsSaid = answer("bitDepth").str
        val rateSaid = answer("sampleRate").str
        val bitsRead = if (bitsSaid.isEmpty()) 0L else answer("bitDepth").long
        val rateRead = if (rateSaid.isEmpty()) 0.0 else answer("sampleRate").double
        val bad = bitsRead == null || rateRead == null
        val bits = if (bad) 0L else bitsRead!!
        val rate = if (bad) 0.0 else rateRead!!
        if (bits != 0L) out += "$bits-bit"
        if (rate != 0.0) {
            val khz = Math.round((if (rate > 1000) rate / 1000.0 else rate) * 10) / 10.0
            out += (if (khz == Math.floor(khz)) khz.toLong().toString() else khz.toString()) + " kHz"
        }
        return out.joinToString("  ·  ")
    }

    /** Labels from an Eclipse add-on's /stream answer (stream_quality). */
    fun streamQuality(answer: JsonObject?): List<String> {
        if (answer == null) return emptyList()
        val codec = answer("codec").str.ifEmpty { answer("container").str }.ifEmpty { answer("format").str }
        val out = qualityOf(codec, answer("bitDepth").int ?: 0, answer("sampleRate").int ?: 0)
        if (out.isNotEmpty()) return out
        val words = answer("quality").str.lowercase()
        return when {
            "atmos" in words -> listOf(DOLBY_ATMOS)
            ("hi" in words && "res" in words) || words in setOf("max", "master", "hires", "hi_res", "hi-res") -> listOf(HI_RES)
            "lossless" in words || words == "flac" -> listOf(LOSSLESS_WORD)
            else -> emptyList()
        }
    }

    /** The album's line: Dolby Atmos when a song has it; Lossless / Hi-Res Lossless when every song is. */
    fun albumQuality(tracks: List<MusicItem>): List<String> {
        if (tracks.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        if (tracks.any { DOLBY_ATMOS in it.quality }) out += DOLBY_ATMOS
        if (tracks.all { LOSSLESS_WORD in it.quality || HI_RES in it.quality }) {
            out += if (tracks.any { HI_RES in it.quality }) HI_RES else LOSSLESS_WORD
        }
        return out
    }

    fun sortName(m: MusicItem): String {
        val n = m.title.trim().lowercase()
        return if (n.startsWith("the ")) n.substring(4) else n
    }

    private val NOT_LETTERS = Regex("[^a-z0-9]+")

    fun plain(text: String?): String = NOT_LETTERS.replace(text.orEmpty().lowercase(), " ").trim()

    private const val NOTES = "remaster(ed)?|version|edit|mix|mono|stereo|atmos|spatial|deluxe|bonus|explicit|clean|radio|single|album"
    private val FEAT = Regex("[(\\[](feat|ft|with)\\.?\\s[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    private val NOTE_BRACKETS = Regex("[(\\[][^)\\]]*\\b($NOTES)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    private val NOTE_DASH = Regex("\\s-\\s.*\\b($NOTES)\\b.*$", RegexOption.IGNORE_CASE)

    private val FROM_BRACKETS = Regex("\\s*[(\\[]\\s*from\\s[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)

    /**
     * A title to look a song up by: as written, without "(feat. …)", "(2017 Remaster)", "(Single Version)", "- Remastered
     * 2011", "(From Barbie The Album)" and the like, which one shop writes and another does not.
     */
    fun bareTitle(text: String?): String {
        var t = FEAT.replace(text.orEmpty(), " ")
        t = NOTE_BRACKETS.replace(t, " ")
        t = NOTE_DASH.replace(t, " ")
        t = FROM_BRACKETS.replace(t, " ")
        return SPACES.replace(t, " ").trim()
    }

    /** A title to compare: no "(feat. …)", "- Remastered 2011", "(Dolby Atmos Mix)" and the like (_song_name). */
    fun songName(text: String?): String {
        var t = FEAT.replace(text.orEmpty(), " ")
        t = NOTE_BRACKETS.replace(t, " ")
        t = NOTE_DASH.replace(t, " ")
        return plain(t)
    }

    private fun firstArtist(t: MusicItem) = plain(t.artist.split(',')[0].split('&')[0])

    /**
     * The same recording for a search of another add-on (_match): the same ISRC, else the same first artist and
     * title (feat. and remaster notes aside) of about the same length.
     */
    fun match(a: MusicItem, b: MusicItem): Boolean {
        if (a.isrc.isNotEmpty() && b.isrc.isNotEmpty() && a.isrc.equals(b.isrc, ignoreCase = true)) return true
        if (songName(a.title) != songName(b.title)) return false
        val fa = firstArtist(a)
        val fb = firstArtist(b)
        if (fa != fb && fa !in plain(b.artist) && fb !in plain(a.artist)) return false
        return a.duration == 0 || b.duration == 0 || kotlin.math.abs(a.duration - b.duration) <= 5
    }

    /** The same recording from two add-ons (_same_song). */
    fun sameSong(a: MusicItem, b: MusicItem): Boolean {
        if (a.isrc.isNotEmpty() && b.isrc.isNotEmpty()) return a.isrc.equals(b.isrc, ignoreCase = true)
        if (plain(a.title) != plain(b.title) || plain(a.artist) != plain(b.artist)) return false
        return a.duration == 0 || b.duration == 0 || kotlin.math.abs(a.duration - b.duration) <= 3
    }

    /**
     * Search answers of several add-ons, the first's first (merge_found): what two add-ons both have shows once, and
     * a song keeps the other add-ons' ids ([MusicItem.alts]) to fall back on.
     */
    fun mergeFound(lists: List<Found>): Found {
        val tracks = ArrayList<MusicItem>()
        val albums = ArrayList<MusicItem>()
        val artists = ArrayList<MusicItem>()
        val playlists = ArrayList<MusicItem>()
        for (f in lists) {
            for (t in f.tracks) {
                val at = tracks.indexOfFirst { sameSong(it, t) }
                if (at < 0) tracks += t else {
                    val same = tracks[at]
                    tracks[at] = same.copy(alts = same.alts + t.id, isrc = same.isrc.ifEmpty { t.isrc })
                }
            }
            for (a in f.albums) {
                if (albums.none { plain(it.title) == plain(a.title) && plain(it.artist) == plain(a.artist) }) albums += a
            }
            for (a in f.artists) if (artists.none { plain(it.title) == plain(a.title) }) artists += a
            playlists += f.playlists
        }
        return Found(albums, artists, playlists, tracks)
    }

    /** What went wrong, without any link (_why): a link can carry a token. */
    fun why(err: Throwable): String {
        val text = Regex("\\w+://\\S+").replace(err.message.orEmpty(), "<link>").take(160)
        return err.javaClass.simpleName + if (text.isNotEmpty()) ": $text" else ""
    }
}
