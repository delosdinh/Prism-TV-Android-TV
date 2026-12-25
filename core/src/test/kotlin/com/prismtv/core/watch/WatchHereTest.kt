package com.prismtv.core.watch

import com.prismtv.core.phone.PhoneAnswer
import com.prismtv.core.phone.PhoneServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer

/** Watch here: MKV films repackaged for the iPhone (the test films' origin: resources/watch/README.md). */
class WatchHereTest {
    private fun film(name: String): ByteArray = javaClass.getResourceAsStream("/watch/$name")!!.use { it.readBytes() }

    /** A source file served from memory, counting the bytes asked for. */
    private class Local(url: String, val bytes: ByteArray, headers: Map<String, String> = emptyMap(), ranged: Boolean = true) :
        WebFile(url, bytes.size.toLong(), "", headers, ranged) {
        var asked = 0L
        override fun stream(from: Long, to: Long): InputStream {
            asked += to - from
            return ByteArrayInputStream(bytes, from.toInt(), (to - from).toInt())
        }
    }

    /** One fragment's times: the decode time (tfdt), each sample's duration and composition offset. */
    private class Fragment(val decodeTime: Long, val durations: List<Int>, val offsets: List<Int>, val keys: List<Boolean>)

    private fun fragment(b: ByteArray): Fragment {
        val buf = ByteBuffer.wrap(b)
        var tfdt = -1L
        val durations = ArrayList<Int>()
        val offsets = ArrayList<Int>()
        val keys = ArrayList<Boolean>()
        fun walk(from: Int, to: Int) {
            var at = from
            while (at + 8 <= to) {
                val size = buf.getInt(at)
                val type = String(b, at + 4, 4, Charsets.ISO_8859_1)
                when (type) {
                    "moof", "traf" -> walk(at + 8, at + size)
                    "tfdt" -> tfdt = if (b[at + 8].toInt() == 1) buf.getLong(at + 12) else buf.getInt(at + 12).toLong()
                    "trun" -> {
                        val flags = buf.getInt(at + 8) and 0xFFFFFF
                        val n = buf.getInt(at + 12)
                        var p = at + 16 + (if (flags and 1 != 0) 4 else 0) + (if (flags and 4 != 0) 4 else 0)
                        repeat(n) {
                            if (flags and 0x100 != 0) { durations += buf.getInt(p); p += 4 }
                            if (flags and 0x200 != 0) p += 4
                            if (flags and 0x400 != 0) { keys += buf.getInt(p) == 0x02000000; p += 4 }
                            if (flags and 0x800 != 0) { offsets += buf.getInt(p); p += 4 }
                        }
                    }
                }
                at += size
            }
        }
        walk(0, b.size)
        return Fragment(tfdt, durations, offsets, keys)
    }

    /** An answer's bytes, written as the server would. */
    private fun PhoneAnswer.all(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val s = streamed
        if (s != null) s.write(out) else out.write(body)
        return out.toByteArray()
    }

    @Test
    fun anH264FilmIsCutIntoPiecesThatJoinExactly() {
        val f = WatchFilm(Matroska(MemoryRange(film("h264-aac.mkv"))))
        assertEquals("avc1", f.videoCodec.hls.substringBefore('.'))
        assertEquals(listOf("mp4a.40.2"), f.sounds.map { it.codec.hls })
        assertTrue(f.left.isEmpty())
        // keyframes every two seconds: three pieces of at most six seconds (6 + 2)
        assertEquals(2, f.pieces.size)
        assertTrue(f.pieces.all { it.endNs - it.startNs <= 6_000_000_000L })
        val main = f.mainPlaylist()
        assertTrue(main, main.contains("CODECS=\"avc1.") && main.contains("mp4a.40.2") && main.contains("LANGUAGE=\"en\"") && main.contains("RESOLUTION=128x72"))
        val v = f.videoPlaylist()
        assertTrue(v, v.contains("#EXT-X-MAP:URI=\"v-init.mp4\"") && v.contains("v-0.m4s") && v.contains("v-1.m4s") && v.contains("#EXT-X-ENDLIST"))

        // every frame once, decode times running on from piece to piece, never shown before it is decoded
        var next = -1L
        var frames = 0
        for (i in f.pieces.indices) {
            val p = fragment(f.videoPiece(i))
            if (next >= 0) assertEquals("piece $i starts where the last ended", next, p.decodeTime)
            next = p.decodeTime + p.durations.sum()
            frames += p.durations.size
            assertTrue("a piece starts on a keyframe", p.keys.first())
            assertTrue("no frame shown before it is decoded", p.offsets.all { it >= 0 })
        }
        assertEquals(8 * 24, frames)

        // the sound: 1024 samples a frame, the pieces end to end, starting with the picture (both 0.2 s late)
        next = -1L
        for (i in f.pieces.indices) {
            val p = fragment(f.soundPiece(0, i))
            if (next >= 0) assertEquals(next, p.decodeTime)
            next = p.decodeTime + p.durations.sum()
            assertTrue(p.durations.all { it == 1024 })
        }
        assertEquals(48_000L * WatchFilm.DELAY_NS / 1_000_000_000L, fragment(f.soundPiece(0, 0)).decodeTime)
        val first = fragment(f.videoPiece(0))
        assertEquals(90_000L * WatchFilm.DELAY_NS / 1_000_000_000L, first.decodeTime + first.offsets[0])
    }

    @Test
    fun anHevcFilmWithDtsKeepsItsOtherSoundAndSaysWhatIsLeftOut() {
        val f = WatchFilm(Matroska(MemoryRange(film("hevc-dts-eac3.mkv"))))
        assertTrue(f.videoCodec.hls, f.videoCodec.hls.startsWith("hvc1.2."))
        assertEquals(listOf("ec-3"), f.sounds.map { it.codec.hls })
        assertEquals(listOf("DTS"), f.left)
        val main = f.mainPlaylist()
        assertTrue(main, main.contains("LANGUAGE=\"fr\"") && main.contains("hvc1.") && main.contains("ec-3"))
        // open GOPs: the pictures shown before a keyframe but decoded after it stay with it, and the times still join
        var next = -1L
        var frames = 0
        for (i in f.pieces.indices) {
            val p = fragment(f.videoPiece(i))
            if (next >= 0) assertEquals("piece $i", next, p.decodeTime)
            next = p.decodeTime + p.durations.sum()
            frames += p.durations.size
            assertTrue(p.offsets.all { it >= 0 })
        }
        assertEquals(192, frames)
    }

    @Test
    fun aPictureIsSentAsItIsWrittenWholeOrInPartAndAFilmTooHeavyIsRefused() {
        val watch = WatchHere(null)
        val mkv = Local("https://debrid.example/f/film.mkv", film("h264-aac.mkv"))
        val opened = watch.open(mkv.url, emptyMap()) { _, _ -> mkv } as WatchHere.Opened.Repackaged
        val base = opened.path.substringBeforeLast('/')
        val f = WatchFilm(Matroska(MemoryRange(film("h264-aac.mkv"))))
        val whole = f.videoPiece(1)
        // streamed: the same bytes as the piece built whole, and its length told first
        val (piece, _) = watch.answer("$base/v-1.m4s")!!
        assertEquals(whole.size.toLong(), piece.streamed!!.length)
        assertArrayEquals(whole, piece.all())
        // a part of it, as Safari may ask
        val (part, headers) = watch.answer("$base/v-1.m4s", "bytes=100-299")!!
        assertEquals(206, part.status)
        assertArrayEquals(whole.copyOfRange(100, 300), part.all())
        assertTrue(headers.contains("Content-Range" to "bytes 100-299/${whole.size}"))
        val (tail, _) = watch.answer("$base/v-1.m4s", "bytes=-50")!!
        assertArrayEquals(whole.copyOfRange(whole.size - 50, whole.size), tail.all())
        // pieces bigger than the box can hold beside the TV's player: refused in plain words, another app offered
        val said = ArrayList<String>()
        val small = WatchHere(null, log = { said += it }, pieceMost = 1024)
        val heavy = small.open(mkv.url, emptyMap()) { _, _ -> mkv } as WatchHere.Opened.No
        assertTrue(heavy.why, heavy.why.startsWith("This video is too heavy for the box to pass on to the phone"))
        assertEquals(mkv.url, heavy.external)
        assertTrue(said.any { it.startsWith("watch here: MKV too heavy to repackage") })
    }

    @Test
    fun theBoxServesTheFilmUnderItsTokenAndPassesOnOrRefusesTheRest() {
        val watch = WatchHere(null)
        val mkv = Local("https://debrid.example/f/film.mkv", film("h264-aac.mkv"))
        val opened = watch.open(mkv.url, emptyMap()) { _, _ -> mkv } as WatchHere.Opened.Repackaged
        assertTrue(opened.path, opened.path.matches(Regex("/watch/[a-z0-9]{32}/main\\.m3u8")))
        assertEquals(1, opened.sounds)
        // another app (Infuse, VLC) gets the source's own whole file
        assertEquals(mkv.url, opened.external)
        val base = opened.path.substringBeforeLast('/')

        val (main, _) = watch.answer(opened.path)!!
        assertEquals(200, main.status)
        assertEquals("application/vnd.apple.mpegurl", main.type)
        val (piece, headers) = watch.answer("$base/v-1.m4s")!!
        assertEquals("video/mp4", piece.type)
        assertTrue(headers.contains("Accept-Ranges" to "bytes"))
        // a part of a piece, as Safari may ask
        val (part, partHeaders) = watch.answer("$base/a0-0.m4s", "bytes=0-99")!!
        assertEquals(206, part.status)
        assertEquals(100, part.body.size)
        assertTrue(partHeaders.any { it.first == "Content-Range" && it.second.startsWith("bytes 0-99/") })
        // only its own files, under its own token
        assertNull(watch.answer("$base/v-9.m4s"))
        assertNull(watch.answer("$base/a3.m3u8"))
        assertNull(watch.answer("$base/../secret"))
        assertNull(watch.answer("/watch/${"x".repeat(32)}/main.m3u8"))
        // the whole film fetched about once, though the picture and the sound are asked for apart
        assertTrue("fetched ${mkv.asked} of ${mkv.bytes.size}", mkv.asked <= mkv.bytes.size + 2L * Blocks.BLOCK)

        // an MP4 plays as it is; one wanting headers is passed on by the box, a part at a time
        val mp4 = ByteArray(5000).also { System.arraycopy(byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()), 0, it, 0, 8) }
        val plain = watch.open("https://cdn.example/a.mp4", emptyMap()) { u, _ -> Local(u, mp4) }
        assertEquals("https://cdn.example/a.mp4", (plain as WatchHere.Opened.Direct).url)
        val signed = watch.open("https://cdn.example/b.mp4", mapOf("Authorization" to "x")) { u, h -> Local(u, mp4, h) }
        val at = (signed as WatchHere.Opened.Direct).url
        assertTrue(at, at.matches(Regex("/watch/[a-z0-9]{32}/file\\.mp4")))
        val (tail, tailHeaders) = watch.answer(at, "bytes=4000-")!!
        assertEquals(206, tail.status)
        assertEquals(1000, tail.all().size)
        assertTrue(tailHeaders.contains("Content-Range" to "bytes 4000-4999/5000"))
        val (whole, _) = watch.answer(at)!!
        assertEquals(200, whole.status)
        assertTrue(whole.all().contentEquals(mp4))
        // two films at most (one played as it is takes no place): the least used is closed when a third opens
        assertTrue(watch.answer(opened.path) != null)
        Thread.sleep(5)
        watch.answer(at)
        watch.open("https://cdn.example/c.mp4", mapOf("Authorization" to "y")) { u, h -> Local(u, mp4, h) }
        assertNull(watch.answer(opened.path))
        assertTrue(watch.answer(at) != null)

        // a playlist plays as it is; a host that sends only whole files can't be read from the middle
        val m3u8 = "#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray()
        assertTrue(watch.open("https://cdn.example/x.m3u8", emptyMap()) { u, _ -> Local(u, m3u8, ranged = false) } is WatchHere.Opened.Direct)
        assertTrue(watch.open("https://cdn.example/y.mkv", emptyMap()) { u, _ -> Local(u, film("h264-aac.mkv"), ranged = false) } is WatchHere.Opened.No)
        val avi = watch.open("https://cdn.example/z.avi", emptyMap()) { u, _ -> Local(u, ByteArray(5000) { 7 }) }
        assertTrue(avi is WatchHere.Opened.No)
        // what the phone can't play itself still goes to another app whole
        assertEquals("https://cdn.example/z.avi", avi.external)
    }

    @Test
    fun aFilmTheIphoneCantPlayGoesToAnotherAppWholeAndASignedOneThroughTheBox() {
        val watch = WatchHere(null)
        // a source wanting headers: the phone's own player gets the box's playlist, another app the whole file
        // through the box (the add-on's headers stay on the box)
        val bytes = film("hevc-dts-eac3.mkv")
        val signed = watch.open("https://debrid.example/f/film.mkv", mapOf("Authorization" to "x")) { u, h -> Local(u, bytes, h) }
        val opened = signed as WatchHere.Opened.Repackaged
        assertTrue(opened.external, opened.external.matches(Regex("/watch/[a-z0-9]{32}/file\\.mkv")))
        val (head, headers) = watch.answer(opened.external, "bytes=0-3")!!
        assertEquals(206, head.status)
        assertEquals("video/x-matroska", head.type)
        assertTrue(head.all().contentEquals(bytes.copyOfRange(0, 4)))
        assertTrue(headers.contains("Content-Range" to "bytes 0-3/${bytes.size}"))
        // the whole of it streams through, block after block
        assertTrue(watch.answer(opened.external)!!.first.all().contentEquals(bytes))
        // a signed file of a kind the phone can't play: refused, but passed on whole for another app
        val odd = watch.open("https://debrid.example/f/film.avi", mapOf("Authorization" to "x")) { u, h -> Local(u, ByteArray(3000) { 9 }, h) }
        assertTrue(odd is WatchHere.Opened.No)
        assertTrue(odd.external, odd.external.matches(Regex("/watch/[a-z0-9]{32}/file\\.bin")))
        assertEquals(3000, watch.answer(odd.external)!!.first.all().size)
    }

    @Test
    fun subtitlesAreKeptForThePhonesPlayerAsWebVtt() {
        var now = 0L
        val watch = WatchHere(null, clock = { now })
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHi\n"
        val tracks = watch.subtitles(listOf(Triple("en", "English · OpenSubtitles", vtt), Triple("fr", "French · OpenSubtitles", vtt.replace("Hi", "Salut"))))
        assertEquals(listOf("en", "fr"), tracks.map { it.language })
        assertTrue(tracks[0].path, tracks[0].path.matches(Regex("/watch/[a-z0-9]{32}/0\\.vtt")))
        val (a, _) = watch.answer(tracks[1].path)!!
        assertEquals(200, a.status)
        assertEquals("text/vtt; charset=utf-8", a.type)
        assertTrue(String(a.body).endsWith("Salut\n"))
        assertNull(watch.answer(tracks[0].path.replace("0.vtt", "7.vtt")))
        assertNull(watch.answer(tracks[0].path.replace("0.vtt", "main.m3u8")))
        assertTrue(watch.subtitles(emptyList()).isEmpty())
        // two films' at most, and none after three idle hours
        now = 10
        val second = watch.subtitles(listOf(Triple("en", "English", vtt)))
        now = 20
        val third = watch.subtitles(listOf(Triple("en", "English", vtt)))
        assertNull(watch.answer(tracks[0].path))
        assertTrue(watch.answer(second[0].path) != null && watch.answer(third[0].path) != null)
        now += 4 * 60 * 60 * 1000L
        watch.tidy()
        assertNull(watch.answer(third[0].path))
    }

    @Test
    fun anHdrFilmSaysSoInItsPlaylistAndTheViewersLanguagePlaysFirst() {
        val hdr = WatchFilm(Matroska(MemoryRange(film("hdr10-aac-ac3.mkv"))))
        // the SPS's colour description says PQ (HDR10); the test films without one are SDR
        assertEquals(16, HevcSps.transfer((hdr.videoCodec as Codec.Hevc).config))
        assertEquals("PQ", hdr.videoRange)
        val sdr = WatchFilm(Matroska(MemoryRange(film("hevc-dts-eac3.mkv"))))
        assertEquals("SDR", sdr.videoRange)
        assertEquals("SDR", WatchFilm(Matroska(MemoryRange(film("h264-aac.mkv")))).videoRange)

        // the file's default sound (English AAC) leads when nothing is said
        val plain = hdr.mainPlaylist()
        assertTrue(plain, plain.contains("VIDEO-RANGE=PQ") && plain.contains("FRAME-RATE=24.000"))
        val firstVariant = plain.lines().indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }
        assertTrue(plain, plain.lines()[firstVariant].contains("mp4a.40.2"))
        assertTrue(plain, plain.lines().any { it.contains("LANGUAGE=\"en\"") && it.contains("DEFAULT=YES") })
        // a French viewer: the French sound's group comes first, and it is that group's default
        val french = hdr.mainPlaylist(listOf("fr", "en"))
        val lines = french.lines()
        assertTrue(french, lines[lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }].contains("ac-3"))
        val fr = lines.first { it.contains("LANGUAGE=\"fr\"") }
        assertTrue(fr, fr.contains("GROUP-ID=\"a0\"") && fr.contains("DEFAULT=YES"))
        // a language the film doesn't have changes nothing
        assertEquals(plain, hdr.mainPlaylist(listOf("vi")))
    }

    @Test
    fun anHlsFilmsSubtitlesAreNamedInItsPlaylistAndTimedToItsPieces() {
        val watch = WatchHere(null)
        val mkv = Local("https://debrid.example/f/film.mkv", film("hdr10-aac-ac3.mkv"))
        val opened = watch.open(mkv.url, emptyMap()) { _, _ -> mkv } as WatchHere.Opened.Repackaged
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHi\n"
        val tracks = watch.subtitles(listOf(Triple("en", "English · OpenSubtitles", vtt)), opened.path)
        val main = String(watch.answer(opened.path)!!.first.body)
        val media = main.lines().first { it.startsWith("#EXT-X-MEDIA:TYPE=SUBTITLES") }
        val list = tracks[0].path.replace("0.vtt", "0.m3u8")
        assertTrue(media, media.contains("LANGUAGE=\"en\"") && media.contains("URI=\"$list\""))
        assertTrue(main, main.lines().filter { it.startsWith("#EXT-X-STREAM-INF") }.all { it.contains("SUBTITLES=\"s\"") })
        // its playlist: the whole subtitle as one piece the film's length
        val sub = String(watch.answer(list)!!.first.body)
        assertTrue(sub, sub.contains("#EXTINF:4.") && sub.contains("0-hls.vtt") && sub.endsWith("#EXT-X-ENDLIST\n"))
        // the film's pieces start 0.2 s in: the subtitle says so (90 kHz), the plain one for a <track> doesn't
        val timed = String(watch.answer(tracks[0].path.replace("0.vtt", "0-hls.vtt"))!!.first.body)
        assertTrue(timed, timed.startsWith("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:18000,LOCAL:00:00:00.000\n\n00:00:01.000"))
        assertEquals(vtt, String(watch.answer(tracks[0].path)!!.first.body))
        // subtitles kept without a film (one played as it is) have no playlist
        val loose = watch.subtitles(listOf(Triple("en", "English", vtt)))
        assertNull(watch.answer(loose[0].path.replace("0.vtt", "0.m3u8")))
    }

    @Test
    fun aSongForThePhoneGoesAsItIsOrThroughTheBox() {
        val watch = WatchHere(null)
        val opened = watch.openSound("https://music.example/a.flac", emptyMap())
        assertEquals("https://music.example/a.flac", (opened as WatchHere.Opened.Direct).url)
        assertTrue(watch.openSound("https://music.example/a.mpd", emptyMap(), "dash") is WatchHere.Opened.No)
        assertTrue(watch.openSound("https://music.example/a.m3u8", mapOf("Authorization" to "x"), "hls") is WatchHere.Opened.No)
        // a song wanting the add-on's headers: passed on by the box, sent as what it is
        val flac = ByteArray(3000).also { "fLaC".toByteArray().copyInto(it) }
        val signed = watch.openSound("https://music.example/b", mapOf("Authorization" to "x")) { u, h -> Local(u, flac, h) }
        val at = (signed as WatchHere.Opened.Direct).url
        assertTrue(at, at.matches(Regex("/watch/[a-z0-9]{32}/file\\.flac")))
        val (part, headers) = watch.answer(at, "bytes=0-3")!!
        assertEquals("audio/flac", part.type)
        assertTrue(part.all().contentEquals("fLaC".toByteArray()))
        assertTrue(headers.contains("Content-Range" to "bytes 0-3/3000"))
        val mp3 = ByteArray(2000).also { "ID3".toByteArray().copyInto(it) }
        val other = watch.openSound("https://music.example/c", mapOf("Authorization" to "x")) { u, h -> Local(u, mp3, h) } as WatchHere.Opened.Direct
        assertTrue(other.url.endsWith("/file.mp3"))
        assertTrue(watch.openSound("https://music.example/d", mapOf("Authorization" to "x")) { u, h -> Local(u, mp3, h, ranged = false) } is WatchHere.Opened.No)
        // songs are kept apart from films: a film open stays open while songs come and go
        val mkv = Local("https://debrid.example/f/film.mkv", film("h264-aac.mkv"))
        val filmAt = (watch.open(mkv.url, emptyMap()) { _, _ -> mkv } as WatchHere.Opened.Repackaged).path
        repeat(5) { n -> watch.openSound("https://music.example/s$n", mapOf("Authorization" to "x")) { u, h -> Local(u, flac, h) } }
        assertTrue(watch.answer(filmAt) != null)
        assertNull(watch.answer(at))
    }

    @Test
    fun thePhonesPlayerErrorIsLoggedWithoutLinks() {
        val said = ArrayList<String>()
        val watch = WatchHere(null, log = { said += it })
        watch.phoneSaid(4, "Failed to load https://debrid.example/f/x.mkv?token=abc because\nreasons")
        assertEquals(listOf("watch here: the phone's player stopped, error 4 (Failed to load (link) because reasons)"), said)
    }

    @Test
    fun aFilmWithOnlyDtsOrTrueHdIsRefusedInPlainWords() {
        val why = WatchFilm.noSound(listOf("DTS-HD MA", "Dolby TrueHD", "DTS-HD MA"))
        assertTrue(why, why.startsWith("Its sound is DTS-HD MA and Dolby TrueHD, which the phone’s own player can’t play. Open it in another app"))
    }

    @Test
    fun thePhoneServerHandsWatchPathsToTheFilmsAndChecksTheHost() {
        val watch = WatchHere(null)
        val mkv = Local("https://debrid.example/f/film.mkv", film("h264-aac.mkv"))
        val opened = watch.open(mkv.url, emptyMap()) { _, _ -> mkv } as WatchHere.Opened.Repackaged
        val server = PhoneServer({ "abc123def456ghi789jkl012" }, { PhoneAnswer.NOT_FOUND }, allowLoopback = true, media = watch::answer)
        try {
            assertTrue(server.start(InetAddress.getLoopbackAddress()))
            fun ask(raw: String): String = Socket(InetAddress.getLoopbackAddress(), server.port).use { s ->
                s.getOutputStream().write(raw.toByteArray())
                s.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            }
            val host = "127.0.0.1:${server.port}"
            val main = ask("GET ${opened.path} HTTP/1.1\r\nHost: $host\r\n\r\n")
            assertTrue(main, main.startsWith("HTTP/1.1 200") && main.contains("application/vnd.apple.mpegurl") && main.contains("#EXTM3U"))
            val part = ask("GET ${opened.path.replace("main.m3u8", "v-0.m4s")} HTTP/1.1\r\nHost: $host\r\nRange: bytes=0-7\r\n\r\n")
            assertTrue(part, part.startsWith("HTTP/1.1 206") && part.contains("Content-Length: 8"))
            assertTrue(ask("GET /watch/nothing/main.m3u8 HTTP/1.1\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 404"))
            assertTrue(ask("GET ${opened.path} HTTP/1.1\r\nHost: evil.example:${server.port}\r\n\r\n").startsWith("HTTP/1.1 421"))
        } finally {
            server.stop()
        }
    }
}
