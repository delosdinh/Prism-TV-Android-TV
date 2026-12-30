package com.prismtv.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * MpvPlayer on a made-up libmpv (what it asks mpv, and what it makes of mpv's events). It was also tried by hand
 * against a real libmpv built by scripts/build-mpv.sh (host), playing a made-up video: tracks, chapters, seeking, the
 * end, Play again after the end, and a missing file.
 */
class MpvPlayerTest {
    private class FakeLink : MpvLink {
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val events = LinkedBlockingQueue<Array<String?>>()
        override fun create(logLevel: String) = 7L
        override fun initialize(handle: Long) = 0
        override fun destroy(handle: Long) { calls += "destroy" }
        override fun wakeup(handle: Long) { events.put(arrayOf("0")) }
        override fun setOption(handle: Long, name: String, value: String): Int { calls += "opt $name=$value"; return 0 }
        override fun setProperty(handle: Long, name: String, value: String): Int { calls += "set $name=$value"; return 0 }
        val props: MutableMap<String, String> = Collections.synchronizedMap(mutableMapOf())
        override fun getProperty(handle: Long, name: String): String? = props[name]
        override fun command(handle: Long, args: Array<String>): Int { calls += "cmd " + args.joinToString(" "); return 0 }
        override fun observe(handle: Long, name: String, id: Long) = 0
        override fun waitEvent(handle: Long, timeout: Double): Array<String?>? = events.poll((timeout * 1000).toLong(), TimeUnit.MILLISECONDS)
        override fun errorWords(code: Int) = "error $code"
    }

    private class Heard : Engine.Listener {
        val states: MutableList<Triple<Boolean, Boolean, Boolean>> = Collections.synchronizedList(mutableListOf())
        val failures: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun state(playing: Boolean, buffering: Boolean, ended: Boolean) { states += Triple(playing, buffering, ended) }
        override fun failed(why: String, unreachable: Boolean) { failures += why }
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 3000
        while (!check()) {
            if (System.currentTimeMillis() > until) throw AssertionError("never: $what")
            Thread.sleep(10)
        }
    }

    private fun player(link: FakeLink, logs: MutableList<String> = mutableListOf()): MpvPlayer =
        MpvPlayer(link, post = { it() }, fixed = listOf("hwdec" to "mediacodec"), files = null, log = { logs += it })

    @Test
    fun `open hands mpv the box's options, the headers one by one and the start`() {
        val link = FakeLink()
        val p = player(link)
        p.open("https://example.com/v.mkv", mapOf("Authorization" to "Bearer abc, def", "User-Agent" to "Box UA"), 65_500)
        val c = link.calls.toList()
        assertTrue(c.contains("opt vo=null"))
        assertTrue(c.contains("opt hwdec=mediacodec"))
        assertTrue(c.contains("cmd change-list http-header-fields append Authorization: Bearer abc, def"))
        assertFalse(c.any { it.contains("append User-Agent") })
        assertTrue(c.contains("set user-agent=Box UA"))
        assertTrue(c.contains("set start=65.500"))
        assertEquals("cmd loadfile https://example.com/v.mkv replace", c.last { it.startsWith("cmd loadfile") })
        p.release()
        assertTrue(link.calls.contains("destroy"))
    }

    @Test
    fun `Play after the end opens the video again from the start`() {
        val link = FakeLink()
        val heard = Heard()
        val p = player(link)
        p.listener = heard
        p.open("https://example.com/v.mkv", mapOf("X-Key" to "1"), 30_000)
        link.events.put(arrayOf("8"))
        link.events.put(arrayOf("21"))
        link.events.put(arrayOf("7", "0", null, null))
        waitFor("ended") { heard.states.lastOrNull()?.third == true }
        link.calls.clear()
        p.play()
        val c = link.calls.toList()
        assertTrue(c.contains("set start=none"))
        assertTrue(c.contains("cmd change-list http-header-fields append X-Key: 1"))
        assertTrue(c.contains("cmd loadfile https://example.com/v.mkv replace"))
        assertFalse(c.any { it.startsWith("cmd seek") })
        p.release()
    }

    @Test
    fun `a video mpv can't open is told as failed, and its log lines lose their links`() {
        val link = FakeLink()
        val heard = Heard()
        val logs = Collections.synchronizedList(mutableListOf<String>())
        val p = player(link, logs)
        p.listener = heard
        p.open("https://example.com/secret/v.mkv", emptyMap(), 0)
        link.events.put(arrayOf("2", "error", "stream", "Failed to open https://example.com/secret/v.mkv?key=1."))
        link.events.put(arrayOf("7", "4", "loading failed", null))
        waitFor("failed") { heard.failures.isNotEmpty() }
        assertEquals("mpv couldn’t play this video (loading failed).", heard.failures.single())
        waitFor("log") { logs.isNotEmpty() }
        assertEquals("mpv stream: Failed to open <link>", logs.single())
        p.release()
    }

    @Test
    fun `a debug trace passes on only the decoder and picture lines, and each video says its decoder once`() {
        val link = FakeLink()
        val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val p = MpvPlayer(link, post = { it() }, fixed = emptyList(), files = null, log = { logs += it }, trace = true)
        p.open("https://example.com/v.mkv", emptyMap(), 0)
        link.events.put(arrayOf("2", "v", "cplayer", "Opening https://example.com/v.mkv?key=abc"))
        link.events.put(arrayOf("2", "v", "demux", "Trying demuxers"))
        link.events.put(arrayOf("2", "v", "vd", "Trying hardware decoding via h264-mediacodec."))
        link.events.put(arrayOf("2", "v", "vo/gpu/aimagereader", "Loaded from https://example.com/x"))
        link.props["hwdec-current"] = "no"
        link.props["video-format"] = "h264"
        link.events.put(arrayOf("22", "width", "1280"))
        link.events.put(arrayOf("21"))
        link.events.put(arrayOf("21"))
        waitFor("decoder line") { logs.any { it.startsWith("mpv video decoder") } }
        Thread.sleep(100)
        assertEquals(
            listOf(
                "mpv vd: Trying hardware decoding via h264-mediacodec.",
                "mpv vo/gpu/aimagereader: Loaded from <link>",
                "mpv video decoder: software (h264)",
            ),
            logs.toList(),
        )
        p.release()
        // without a trace, only errors (and the decoder line)
        assertTrue(MpvPlayer.traced("ffmpeg/video"))
        assertTrue(!MpvPlayer.traced("vdx") && !MpvPlayer.traced("cplayer"))
    }

    @Test
    fun `Settings › Playback as mpv's options`() {
        fun of(s: PlayerSetup) = MpvPlayer.optionsFor(s).toMap()
        val all = of(PlayerSetup())
        assertEquals("ac3,eac3,truehd,dts,dts-hd", all["audio-spdif"])
        assertEquals("auto-safe", all["audio-channels"])
        // an Amlogic box: decoded by mpv, every format (its sound output sent them as they are took the AM9 Pro down)
        assertEquals("", of(PlayerSetup(soundGuard = true))["audio-spdif"])
        assertEquals("auto-safe", of(PlayerSetup(soundGuard = true))["audio-channels"])
        val stereo = of(PlayerSetup(downmix = true))
        assertEquals("", stereo["audio-spdif"])
        assertEquals("stereo", stereo["audio-channels"])
        assertEquals("no", of(PlayerSetup(subtitles = "off"))["sid"])
        val always = of(PlayerSetup(subtitles = "always", myLanguages = listOf("vi", "en")))
        assertEquals("vi,en", always["slang"])
        assertEquals("yes", always["subs-with-matching-audio"])
        assertEquals("forced", of(PlayerSetup(subtitles = "forced"))["subs-with-matching-audio"])
    }

    @Test
    fun `track names as the Audio and Subtitles buttons list them`() {
        fun t(type: String, lang: String, title: String, codec: String = "", channels: Int = 0, forced: Boolean = false) =
            MpvPlayer.MpvTrack("1", type, lang, title, codec, "", channels, false, forced, false, false, false)
        assertEquals("English · DD+ 5.1", MpvPlayer.trackName(t("audio", "eng", "", "eac3", 6)))
        assertEquals("French · Commentary · AAC 2.0", MpvPlayer.trackName(t("audio", "fre", "Commentary", "aac", 2)))
        assertEquals("Vietnamese · Subtitles add-on", MpvPlayer.trackName(t("sub", "vi", "Vietnamese · Subtitles add-on")))
        assertEquals("English · Forced", MpvPlayer.trackName(t("sub", "en", "", forced = true)))
        assertEquals("Unknown language", MpvPlayer.trackName(t("sub", "und", "")))
    }

    private fun track(id: String, type: String, lang: String, selected: Boolean = false, forced: Boolean = false) =
        MpvPlayer.MpvTrack(id, type, lang, "", "", "", 0, selected, forced, false, false, false)

    @Test
    fun audioWithNoLanguageIsNotForeignForTheSubtitles() {
        // (Kodi 0.99.146) mpv's "subtitles when the audio isn't yours" counted audio tagged "und" as foreign
        val forcedEn = track("3", "sub", "eng", forced = true)
        val tracks = listOf(track("1", "audio", "und", selected = true), track("2", "sub", "eng", selected = true), forcedEn)
        assertEquals("3", MpvPlayer.noLanguageSubs(tracks, listOf("en")))
        assertEquals("no", MpvPlayer.noLanguageSubs(tracks - forcedEn, listOf("en")))
        assertEquals("no", MpvPlayer.noLanguageSubs(tracks, listOf("vi")))
        // audio in a language of its own, or a forced track chosen already: mpv's choice stands
        assertEquals(null, MpvPlayer.noLanguageSubs(listOf(track("1", "audio", "jpn", selected = true), track("2", "sub", "eng", selected = true)), listOf("en")))
        assertEquals(null, MpvPlayer.noLanguageSubs(listOf(track("1", "audio", "", selected = true), forcedEn.copy(selected = true)), listOf("en")))
        assertEquals(null, MpvPlayer.noLanguageSubs(listOf(track("1", "audio", "mul", selected = true)), listOf("en")))
    }
}
