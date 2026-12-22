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
    private class Session(val token: String, val film: WatchFilm?, val blocks: Blocks, @Volatile var used: Long) {
        val ahead = Executors.newSingleThreadExecutor { r -> Thread(r, "PrismWatchAhead").apply { isDaemon = true } }
        @Volatile var lastAhead = -1
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val rng = SecureRandom()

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
        private val PASSED = Regex("file\\.(mkv|mp4|m3u8|bin)")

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
                val s = keep(Session(token(), film, blocks, clock()))
                log("watch here: MKV ${film.videoCodec.hls}, ${film.sounds.size} sound(s), ${film.pieces.size} pieces, ${file.size / (1 shl 20)} MB")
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
        while (sessions.size > MAX_FILMS) sessions.values.filter { it !== s }.minByOrNull { it.used }?.let { close(it) } ?: break
        return s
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
    }

    /** Closes every film (the phone app was turned off). */
    fun closeAll() = sessions.values.toList().forEach(::close)

    /** The answer to a GET of /watch/<token>/<file>, or null when it isn't one of ours. [range]: the Range header. */
    fun answer(path: String, range: String? = null): Pair<PhoneAnswer, List<Pair<String, String>>>? {
        val parts = path.removePrefix(PREFIX).split('/')
        if (parts.size != 2) return null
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
        val (type, body) = try {
            when {
                name == "main" && tail == ".m3u8" -> M3U8 to f.mainPlaylist().toByteArray()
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
        }
        return ranged(type, body, range)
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
}
