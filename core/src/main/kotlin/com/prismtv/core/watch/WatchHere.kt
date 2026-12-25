package com.prismtv.core.watch

import com.prismtv.core.phone.PhoneAnswer
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Watch here (Prism TV on the phone, stage 3; Trung, 21 Dec 2026: "All three stages"): a film from the box's
 * sources played on the phone. A file the phone plays as it is (MP4, HLS) goes to it directly; an MKV is
 * repackaged by the box ([WatchFilm]) and served at /watch/<token>/main.m3u8 on the phone app's own address. The
 * token is long and random and is the only key to the film: the pieces are fetched by Safari's own player, which
 * can't seal its requests as the page does. A film unused for three hours is closed, and two at most are kept.
 */
class WatchHere(
    /** Where the films' pieces are kept while they play (the box's cache folder); null keeps them in memory. */
    private val folder: File?,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Never the link or the title: kinds, sizes and codes only. */
    private val log: (String) -> Unit = {},
    /**
     * The biggest piece an MKV may have to be repackaged: a piece is held whole while it is read and sent, beside the
     * TV's own player (his 4K file of 109 Mbit/s had 117 MB pieces and ran the box out of memory, 23 Dec 2026).
     */
    private val pieceMost: Long = Runtime.getRuntime().maxMemory() / 5,
) {
    /**
     * What the phone gets: a link it plays as it is, the box's playlist, or why it can't. [external]: the whole file
     * for another app on the phone (Infuse, VLC: they play DTS and TrueHD), the source's own link or, when the source
     * wants headers sent, the box's address for it; empty when there is none.
     */
    sealed class Opened(val external: String) {
        /** [url]: the source's own link, or the box's address for it when the source wants headers sent. */
        class Direct(val url: String, external: String = url) : Opened(external)
        class Repackaged(val path: String, val sounds: Int, val left: List<String>, val durationNs: Long, external: String) : Opened(external)
        class No(val why: String, external: String = "") : Opened(external)
    }

    /** One film open for the phone: repackaged ([film]) or passed on as it is ([film] null, an MP4 wanting headers). */
    private class Session(
        val token: String,
        val film: WatchFilm?,
        val blocks: Blocks,
        @Volatile var used: Long,
        /** The viewer's languages, best first: the sound Safari starts with. */
        val languages: List<String> = emptyList(),
        /** A song passed on for the phone's music (kept apart from films, more of them). */
        val sound: Boolean = false,
    ) {
        val ahead = Executors.newSingleThreadExecutor { r -> Thread(r, "PrismWatchAhead").apply { isDaemon = true } }
        @Volatile var lastAhead = -1
        /** What the phone has asked for so far, for the log's first lines: playlists, first piece. */
        val said: MutableSet<String> = ConcurrentHashMap.newKeySet()
        /** Subtitles the main playlist names. */
        @Volatile var subs: List<WatchFilm.Sub> = emptyList()
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val rng = SecureRandom()

    /**
     * A film's subtitles for the phone's player, as WebVTT, under their own token: [seconds], the film's length, for
     * the one-piece playlists an HLS film names them in (0 for a file played as it is).
     */
    private class Subtitles(val texts: List<String>, val seconds: Double, @Volatile var used: Long)

    private val subtitles = ConcurrentHashMap<String, Subtitles>()

    /** One subtitle on the phone: where it is on the box, its language (ISO 639-1) and the name its menu shows. */
    data class Track(val path: String, val language: String, val label: String)

    /**
     * Keeps a film's subtitles ([language], [label], WebVTT text) for the phone's player, served at
     * /watch/<token>/<n>.vtt (for a `<track>`); the last [MAX_FILMS] films' are kept. For a film the box repackages
     * ([film]: its main playlist's path), Safari's player shows only the subtitles its playlist names, so they go in
     * there too, each as a playlist of one piece.
     */
    fun subtitles(list: List<Triple<String, String, String>>, film: String = ""): List<Track> {
        if (list.isEmpty()) return emptyList()
        val t = token()
        val session = sessions[film.removePrefix(PREFIX).substringBefore('/')]?.takeIf { film.isNotEmpty() && it.film != null }
        subtitles[t] = Subtitles(list.map { it.third }, session?.film?.let { it.durationNs / 1e9 } ?: 0.0, clock())
        while (subtitles.size > MAX_FILMS) subtitles.entries.filter { it.key != t }.minByOrNull { it.value.used }?.let { subtitles.remove(it.key) } ?: break
        val tracks = list.mapIndexed { n, (lang, label, _) -> Track("$PREFIX$t/$n.vtt", lang, label) }
        session?.subs = tracks.mapIndexed { n, k -> WatchFilm.Sub(k.language, k.label, "$PREFIX$t/$n.m3u8") }
        return tracks
    }

    init {
        // pieces left on the disk by a film open when the app last closed
        folder?.listFiles()?.forEach { it.deleteRecursively() }
    }

    companion object {
        const val PREFIX = "/watch/"
        private const val IDLE_MS = 3 * 60 * 60 * 1000L
        private const val MAX_FILMS = 2
        private val FILE = Regex("(main|v|a\\d{1,2})(\\.m3u8|-init\\.mp4|-(\\d{1,6})\\.m4s)")
        /** A passed-on file is fetched from the source this far ahead of what is sent (one request each). */
        private const val AHEAD = 32L * Blocks.BLOCK
        private val PASSED = Regex("file\\.(mkv|mp4|m3u8|bin|flac|mp3|m4a|aac|ogg|wav)")
        private const val MAX_SOUNDS = 3
        private val SUBTITLE = Regex("(\\d{1,2})(\\.vtt|-hls\\.vtt|\\.m3u8)")
        private const val SLOW_PIECE_MS = 4_000L
        private const val SAID_MAX = 120

        fun isWatch(path: String) = path.startsWith(PREFIX)
    }

    private fun token(): String {
        val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
        return String(CharArray(32) { abc[rng.nextInt(abc.length)] })
    }

    /** Opens [url] (a source's link, with its add-on's [headers]) for the phone. Blocking (network). */
    fun open(
        url: String,
        headers: Map<String, String>,
        /** The viewer's languages (ISO 639-1), best first: an MKV's sound in the first of them plays first. */
        languages: List<String> = emptyList(),
        /** Reaches the file (tests give their own). */
        webFile: (String, Map<String, String>) -> WebFile = { u, h -> WebFile.open(u, h) },
    ): Opened {
        tidy()
        val file = try {
            webFile(url, headers)
        } catch (e: Exception) {
            log("watch here: the file did not open (${e.javaClass.simpleName})")
            return Opened.No("The source didn’t answer. Try another.")
        }
        val dir = folder?.let { File(it, "w" + System.nanoTime()) }
        val blocks = Blocks(file.size, file::stream, dir)
        val head = try {
            blocks.read(0, 4096)
        } catch (e: Exception) {
            blocks.forget()
            return Opened.No("The source didn’t answer. Try another.")
        }
        val text = String(head, 0, minOf(head.size, 16), Charsets.ISO_8859_1).removePrefix("\u00EF\u00BB\u00BF").trimStart()
        val hls = text.startsWith("#EXTM3U")
        val mp4 = head.size > 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp"
        val mkv = Matroska.looksLike(head)
        val kind = when {
            hls -> "m3u8"
            mp4 -> "mp4"
            mkv -> "mkv"
            else -> "bin"
        }
        // the whole file for another app: the source's own link, or the box passing it on when it wants headers
        // (a playlist's pieces would want them too, so a signed playlist goes to no other app)
        var passing: Session? = null
        fun passed(): String {
            if (headers.isEmpty()) return file.url
            if (hls || !file.ranged) return ""
            val s = passing ?: keep(Session(token(), null, blocks, clock())).also { passing = it }
            return "$PREFIX${s.token}/file.$kind"
        }
        fun no(why: String, external: String = passed()): Opened {
            if (passing == null) blocks.forget()
            return Opened.No(why, external)
        }
        return when {
            !file.ranged && !hls -> no("This source’s host sends only the whole file, so it can’t be played from the box. Try another.")
            hls && headers.isNotEmpty() -> no("This source needs the box to sign each request, which the phone can’t do. Try another source.")
            (hls || mp4) && headers.isEmpty() -> {
                blocks.forget()
                log("watch here: ${if (mp4) "MP4" else "HLS"} plays as it is")
                Opened.Direct(file.url)
            }
            mp4 -> {
                val at = passed()
                log("watch here: MP4 passed on by the box, ${file.size / (1 shl 20)} MB")
                Opened.Direct(at, at)
            }
            mkv -> try {
                val film = WatchFilm(Matroska(blocks))
                if (film.biggestPiece > pieceMost) {
                    val mbit = file.size * 8 / maxOf(1L, film.durationNs / 1_000_000_000L) / 1_000_000
                    log("watch here: MKV too heavy to repackage (about $mbit Mbit/s, pieces up to ${film.biggestPiece / (1 shl 20)} MB, ${file.size / (1 shl 20)} MB)")
                    return no("This video is too heavy for the box to pass on to the phone (about $mbit Mbit/s). Open it in another app, or choose a smaller source.")
                }
                val s = keep(Session(token(), film, blocks, clock(), languages))
                log("watch here: MKV ${film.videoCodec.hls} ${film.videoRange}, ${film.sounds.size} sound(s), ${film.pieces.size} pieces, ${file.size / (1 shl 20)} MB")
                val external = if (headers.isEmpty()) file.url else "$PREFIX${s.token}/file.mkv"
                Opened.Repackaged("$PREFIX${s.token}/main.m3u8", film.sounds.size, film.left, film.durationNs, external)
            } catch (e: WatchFilm.NotPlayable) {
                log("watch here: the MKV can't play on the phone itself")
                no(e.why)
            } catch (e: Exception) {
                log("watch here: the MKV could not be read (${e.javaClass.simpleName})")
                no("This file couldn’t be read for the phone. Try another source.")
            }
            else -> no("This kind of file can’t play on the phone. Try another source.")
        }
    }

    private fun keep(s: Session): Session {
        sessions[s.token] = s
        val most = if (s.sound) MAX_SOUNDS else MAX_FILMS
        while (sessions.values.count { it.sound == s.sound } > most) {
            sessions.values.filter { it !== s && it.sound == s.sound }.minByOrNull { it.used }?.let { close(it) } ?: break
        }
        return s
    }

    /**
     * A song for the phone's own player (music on the phone, Trung 23 Dec 2026): its link as it is when it needs no
     * headers, else the box passes the file on. [kind]: the stream's [com.prismtv.core.music.MusicStream.kind] ("hls",
     * "dash" or ""). Blocking (network) only when the box passes it on.
     */
    fun openSound(
        url: String,
        headers: Map<String, String>,
        kind: String = "",
        webFile: (String, Map<String, String>) -> WebFile = { u, h -> WebFile.open(u, h) },
    ): Opened {
        tidy()
        if (kind == "dash") return Opened.No("This song comes in DASH pieces, which the phone’s player can’t play.")
        if (headers.isEmpty()) return Opened.Direct(url, url)
        if (kind == "hls") return Opened.No("This song’s source needs the box to sign each request, which the phone can’t do.")
        val file = try {
            webFile(url, headers)
        } catch (e: Exception) {
            log("music here: the song did not open (${e.javaClass.simpleName})")
            return Opened.No("The song’s source didn’t answer.")
        }
        if (!file.ranged) return Opened.No("This song’s host sends only the whole file, so the box can’t pass it on.")
        val blocks = Blocks(file.size, file::stream, null)
        val head = try {
            blocks.read(0, 16)
        } catch (e: Exception) {
            blocks.forget()
            return Opened.No("The song’s source didn’t answer.")
        }
        val s = keep(Session(token(), null, blocks, clock(), sound = true))
        val path = "$PREFIX${s.token}/file.${soundKind(head)}"
        return Opened.Direct(path, path)
    }

    /** A song file's kind by its first bytes (the ending its passed-on link gets, and the type it is sent as). */
    private fun soundKind(h: ByteArray): String {
        fun at(i: Int) = h.getOrNull(i)?.toInt()?.and(0xFF) ?: -1
        val four = String(h, 0, minOf(4, h.size), Charsets.ISO_8859_1)
        return when {
            four == "fLaC" -> "flac"
            four == "OggS" -> "ogg"
            four == "RIFF" -> "wav"
            h.size > 8 && String(h, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "m4a"
            four.startsWith("ID3") -> "mp3"
            at(0) == 0xFF && (at(1) and 0xF6) == 0xF0 -> "aac"
            at(0) == 0xFF && (at(1) and 0xE0) == 0xE0 -> "mp3"
            else -> "bin"
        }
    }

    private fun close(s: Session) {
        sessions.remove(s.token)
        s.ahead.shutdownNow()
        s.blocks.forget()
    }

    /** True while the phone has asked for a film's pieces in the last ten minutes (the box keeps serving it). */
    val watching: Boolean get() = clock().let { now -> sessions.values.any { now - it.used < 10 * 60 * 1000L } }

    /** Closes films unused for three hours. */
    fun tidy() {
        val now = clock()
        sessions.values.filter { now - it.used > IDLE_MS }.forEach(::close)
        subtitles.entries.filter { now - it.value.used > IDLE_MS }.forEach { subtitles.remove(it.key) }
    }

    /** Closes every film (the phone app was turned off). */
    fun closeAll() {
        sessions.values.toList().forEach(::close)
        subtitles.clear()
    }

    /** The answer to a GET of /watch/<token>/<file>, or null when it isn't one of ours. [range]: the Range header. */
    fun answer(path: String, range: String? = null): Pair<PhoneAnswer, List<Pair<String, String>>>? {
        val parts = path.removePrefix(PREFIX).split('/')
        if (parts.size != 2) return null
        subtitles[parts[0]]?.let { sub ->
            sub.used = clock()
            val m = SUBTITLE.matchEntire(parts[1]) ?: return null
            val n = m.groupValues[1].toInt()
            val text = sub.texts.getOrNull(n) ?: return null
            return when (m.groupValues[2]) {
                ".vtt" -> PhoneAnswer(200, VTT, text.toByteArray()) to emptyList()
                // in an HLS film the box shows everything DELAY_NS late: the cues' 0 is the pieces' 0.2 s
                "-hls.vtt" -> PhoneAnswer(200, VTT, Vtt.timed(text, WatchFilm.DELAY_NS * 9 / 100_000).toByteArray()) to emptyList()
                else -> if (sub.seconds <= 0) null else PhoneAnswer(200, M3U8, Vtt.playlist("$n-hls.vtt", sub.seconds).toByteArray()) to emptyList()
            }
        }
        val s = sessions[parts[0]] ?: return null
        s.used = clock()
        PASSED.matchEntire(parts[1])?.let { return passOn(s, range, it.groupValues[1]) }
        val f = s.film ?: return null
        val m = FILE.matchEntire(parts[1]) ?: return null
        val name = m.groupValues[1]
        val tail = m.groupValues[2]
        val piece = m.groupValues[3].toIntOrNull()
        val sound = if (name.startsWith("a")) name.drop(1).toInt().takeIf { it < f.sounds.size } ?: return null else -1
        if (piece != null && piece >= f.pieces.size) return null
        val started = clock()
        if (piece != null && sound < 0) return videoPiece(s, f, piece, parts[1], range, started)
        val (type, body) = try {
            when {
                name == "main" && tail == ".m3u8" -> M3U8 to f.mainPlaylist(s.languages, s.subs).toByteArray()
                tail == ".m3u8" -> M3U8 to (if (sound < 0) f.videoPlaylist() else f.soundPlaylist(sound)).toByteArray()
                name == "main" -> return null
                tail == "-init.mp4" -> (if (sound < 0) "video/mp4" else "audio/mp4") to (if (sound < 0) f.videoInit() else f.soundInit(sound))
                else -> {
                    val i = piece!!
                    val bytes = if (sound < 0) f.videoPiece(i) else f.soundPiece(sound, i)
                    ahead(s, i + 1)
                    (if (sound < 0) "video/mp4" else "audio/mp4") to bytes
                }
            }
        } catch (e: Exception) {
            log("watch here: piece ${parts[1].substringBefore('.')} failed (${e.javaClass.simpleName})")
            return PhoneAnswer.text(502, "The film's source stopped answering.") to emptyList()
        } catch (e: OutOfMemoryError) {
            return shortOfMemory(f, parts[1])
        }
        // what the phone asked for, in the log: each playlist and the first piece once, then only slow pieces
        val took = clock() - started
        val what = if (tail == ".m3u8" || piece == null) parts[1] else if (s.said.none { it.endsWith(".m4s") }) parts[1] else ""
        if (what.isNotEmpty() && s.said.add(what)) log("watch here: the phone asked for $what, ${body.size / 1024} KB in $took ms")
        else if (piece != null && took > SLOW_PIECE_MS) log("watch here: piece ${parts[1].substringBefore('.')} took $took ms (${body.size / 1024} KB)")
        return ranged(type, body, range)
    }

    /** A piece of the picture, written to the phone as it goes: only its frames are held, not a copy of the whole. */
    private fun videoPiece(s: Session, f: WatchFilm, i: Int, name: String, range: String?, started: Long): Pair<PhoneAnswer, List<Pair<String, String>>> {
        val out = try {
            f.videoPieceOut(i).also { ahead(s, i + 1) }
        } catch (e: Exception) {
            log("watch here: piece ${name.substringBefore('.')} failed (${e.javaClass.simpleName})")
            return PhoneAnswer.text(502, "The film's source stopped answering.") to emptyList()
        } catch (e: OutOfMemoryError) {
            return shortOfMemory(f, name)
        }
        val took = clock() - started
        if (s.said.none { it.endsWith(".m4s") } && s.said.add(name)) log("watch here: the phone asked for $name, ${out.length / 1024} KB in $took ms")
        else if (took > SLOW_PIECE_MS) log("watch here: piece ${name.substringBefore('.')} took $took ms (${out.length / 1024} KB)")
        return rangedOut("video/mp4", out, range)
    }

    /** The box ran short of memory for a piece: the pieces read go, and the phone is told (the TV app stays up). */
    private fun shortOfMemory(f: WatchFilm, name: String): Pair<PhoneAnswer, List<Pair<String, String>>> {
        f.forgetFrames()
        log("watch here: piece ${name.substringBefore('.')} needed more memory than the box had")
        return PhoneAnswer.text(503, "The box ran short of memory for this video.") to emptyList()
    }

    /** [body] written as it goes: the part asked for, or all of it. */
    private fun rangedOut(type: String, body: Fmp4.Out, range: String?): Pair<PhoneAnswer, List<Pair<String, String>>> {
        val size = body.length
        val r = range?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it.trim()) }
        if (r == null || size == 0L) return PhoneAnswer(200, type, ByteArray(0), streamed = PhoneAnswer.Streamed(size, body.write)) to listOf("Accept-Ranges" to "bytes")
        val (a, b) = r.destructured
        val start = if (a.isEmpty()) (size - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0) else a.toLong()
        val end = if (a.isEmpty() || b.isEmpty()) size - 1 else minOf(b.toLong(), size - 1)
        if (start > end || start >= size) return PhoneAnswer(416, type, ByteArray(0)) to listOf("Content-Range" to "bytes */$size")
        val part = PhoneAnswer.Streamed(end - start + 1) { out -> body.write(Window(out, start, end)) }
        return PhoneAnswer(206, type, ByteArray(0), streamed = part) to listOf("Accept-Ranges" to "bytes", "Content-Range" to "bytes $start-$end/$size")
    }

    /** Passes on only bytes [from] to [to] (counted from 0) of what is written to it. */
    private class Window(private val out: java.io.OutputStream, private val from: Long, private val to: Long) : java.io.OutputStream() {
        private var at = 0L

        override fun write(b: Int) {
            if (at in from..to) out.write(b)
            at++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            val start = maxOf(at, from)
            val end = minOf(at + len - 1, to)
            if (start <= end) out.write(b, off + (start - at).toInt(), (end - start + 1).toInt())
            at += len
        }
    }

    /**
     * What the phone's player said when it gave up (MediaError's code and message), for the log: no link, no title,
     * at most [SAID_MAX] characters.
     */
    fun phoneSaid(code: Int, message: String) {
        val words = message.replace(Regex("\\S*://\\S*"), "(link)").replace(Regex("\\s+"), " ").trim().take(SAID_MAX)
        log("watch here: the phone's player stopped, error $code${if (words.isNotEmpty()) " ($words)" else ""}")
    }

    /** The next piece is read while this one plays. */
    private fun ahead(s: Session, i: Int) {
        val f = s.film ?: return
        if (i >= f.pieces.size || s.lastAhead >= i) return
        s.lastAhead = i
        runCatching { s.ahead.execute { runCatching { f.frames(i) } } }
    }

    /** The file as it is, the part asked for (all of it without a Range), sent as it comes from the source. */
    private fun passOn(s: Session, range: String?, kind: String): Pair<PhoneAnswer, List<Pair<String, String>>> {
        val type = when (kind) {
            "mkv" -> "video/x-matroska"
            "mp4" -> "video/mp4"
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            else -> "application/octet-stream"
        }
        val size = s.blocks.size
        val r = range?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it.trim()) }
        var start = 0L
        var end = size - 1
        if (r != null) {
            val (a, b) = r.destructured
            if (a.isEmpty()) start = (size - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0) else {
                start = a.toLong()
                if (b.isNotEmpty()) end = minOf(b.toLong(), size - 1)
            }
        }
        if (start > end || start >= size) return PhoneAnswer(416, type, ByteArray(0)) to listOf("Content-Range" to "bytes */$size")
        val from = start
        val to = end
        val body = PhoneAnswer.Streamed(to - from + 1) { out ->
            var at = from
            while (at <= to) {
                s.used = clock()
                s.blocks.want(at, minOf(to + 1, at + AHEAD))
                val n = minOf(Blocks.BLOCK - at % Blocks.BLOCK, to + 1 - at).toInt()
                out.write(s.blocks.read(at, n))
                at += n
            }
        }
        val headers = listOf("Accept-Ranges" to "bytes") + if (r == null) emptyList() else listOf("Content-Range" to "bytes $from-$to/$size")
        return PhoneAnswer(if (r == null) 200 else 206, type, ByteArray(0), streamed = body) to headers
    }

    private fun ranged(type: String, body: ByteArray, range: String?): Pair<PhoneAnswer, List<Pair<String, String>>> {
        val r = range?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it.trim()) }
        if (r == null || body.isEmpty()) return PhoneAnswer(200, type, body) to listOf("Accept-Ranges" to "bytes")
        val (a, b) = r.destructured
        val start = if (a.isEmpty()) (body.size - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0) else a.toLong()
        val end = if (a.isEmpty() || b.isEmpty()) body.size - 1L else minOf(b.toLong(), body.size - 1L)
        if (start > end || start >= body.size) return PhoneAnswer(416, type, ByteArray(0)) to listOf("Content-Range" to "bytes */${body.size}")
        return PhoneAnswer(206, type, body.copyOfRange(start.toInt(), end.toInt() + 1)) to
            listOf("Accept-Ranges" to "bytes", "Content-Range" to "bytes $start-$end/${body.size}")
    }

    private val M3U8 = "application/vnd.apple.mpegurl"
    private val VTT = "text/vtt; charset=utf-8"
}
