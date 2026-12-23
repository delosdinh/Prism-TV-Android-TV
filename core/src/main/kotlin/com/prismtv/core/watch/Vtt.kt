package com.prismtv.core.watch

/**
 * Subtitles for Watch here as WebVTT, the only kind Safari's player shows (a `<track>` on the phone's video): SRT
 * and ASS/SSA turned into it, WebVTT kept as it is. ASS's look (fonts, colours, places) is left out; its words stay.
 */
object Vtt {
    private val SRT_TIME = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val SRT_LINE = Regex("^\\s*(\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3})\\s*-->\\s*(\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3}).*$")
    private val ASS_TAG = Regex("\\{[^}]*\\}")
    /** Tags WebVTT doesn't know (SRT's <font>, stray ASS codes): their words kept. */
    private val OTHER_TAG = Regex("</?(?!(?:i|b|u)>)[a-zA-Z][^>]*>")

    /** [text] (as [AddonSubtitles.kind][com.prismtv.core.play.AddonSubtitles.kind] names it) as WebVTT; null when nothing is left. */
    fun of(text: String, kind: String): String? = when (kind) {
        "vtt" -> text.trimStart('\uFEFF').takeIf { it.trimStart().startsWith("WEBVTT") }
        "ass" -> fromAss(text)
        else -> fromSrt(text)
    }

    /**
     * [vtt] for an HLS film whose pieces start at [mpegts] (90 kHz): the header line that maps the cues' 0 to it, as
     * the HLS rules ask (without it a cue's 0 is the pieces' 0).
     */
    fun timed(vtt: String, mpegts: Long): String {
        val nl = vtt.indexOf('\n').takeIf { it >= 0 } ?: vtt.length
        return vtt.substring(0, nl) + "\nX-TIMESTAMP-MAP=MPEGTS:$mpegts,LOCAL:00:00:00.000" + vtt.substring(nl)
    }

    /** A subtitle's playlist for an HLS film: the whole subtitle ([file]) as one piece of [seconds]. */
    fun playlist(file: String, seconds: Double): String =
        "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${kotlin.math.ceil(seconds).toLong().coerceAtLeast(1)}\n" +
            "#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:${"%.3f".format(java.util.Locale.ROOT, seconds)},\n$file\n#EXT-X-ENDLIST\n"

    /** SRT: its times with a full stop, its numbers left out, tags WebVTT doesn't know taken away. */
    fun fromSrt(text: String): String? {
        val out = StringBuilder("WEBVTT\n")
        var cues = 0
        for (block in text.trimStart('\uFEFF').replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))) {
            val lines = block.split('\n').dropWhile { it.isBlank() }
            val at = lines.indexOfFirst { SRT_LINE.matches(it) }
            if (at < 0) continue
            val m = SRT_LINE.matchEntire(lines[at])!!
            val words = lines.drop(at + 1).map { clean(it) }.filter { it.isNotBlank() }
            if (words.isEmpty()) continue
            out.append('\n').append(time(m.groupValues[1])).append(" --> ").append(time(m.groupValues[2])).append('\n')
            words.forEach { out.append(it).append('\n') }
            cues++
        }
        return if (cues > 0) out.toString() else null
    }

    /** ASS/SSA: each Dialogue line's start, end and words, in the order of its [Events] Format line. */
    fun fromAss(text: String): String? {
        var start = 1
        var end = 2
        var words = 9
        var inEvents = false
        val cues = ArrayList<Triple<Long, Long, String>>()
        for (raw in text.trimStart('\uFEFF').lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[")) {
                inEvents = line.equals("[Events]", ignoreCase = true)
                continue
            }
            if (!inEvents) continue
            if (line.startsWith("Format:", ignoreCase = true)) {
                val names = line.substringAfter(':').split(',').map { it.trim().lowercase() }
                start = names.indexOf("start").takeIf { it >= 0 } ?: start
                end = names.indexOf("end").takeIf { it >= 0 } ?: end
                words = names.indexOf("text").takeIf { it >= 0 } ?: (names.size - 1)
                continue
            }
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val fields = line.substringAfter(':').split(',', limit = words + 1)
            if (fields.size <= words) continue
            val from = assMs(fields[start].trim()) ?: continue
            val to = assMs(fields[end].trim()) ?: continue
            val said = fields[words].replace(ASS_TAG, "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
                .split('\n').map { clean(it) }.filter { it.isNotBlank() }.joinToString("\n")
            if (said.isNotBlank() && to > from) cues += Triple(from, to, said)
        }
        if (cues.isEmpty()) return null
        val out = StringBuilder("WEBVTT\n")
        for ((from, to, said) in cues.sortedBy { it.first }) out.append('\n').append(stamp(from)).append(" --> ").append(stamp(to)).append('\n').append(said).append('\n')
        return out.toString()
    }

    /** A line's words: ASS codes and unknown tags out, "-->" (which would end the cue's time line) made safe. */
    private fun clean(line: String): String = line.replace(ASS_TAG, "").replace(OTHER_TAG, "").replace("-->", "->").trimEnd()

    private fun time(srt: String): String {
        val m = SRT_TIME.matchEntire(srt.trim()) ?: return srt
        val (h, mi, s, f) = m.destructured
        return "%02d:%s:%s.%s".format(h.toInt(), mi, s, f.padEnd(3, '0'))
    }

    /** "0:01:02.35" (centiseconds) in ms. */
    private fun assMs(t: String): Long? {
        val p = t.split(':')
        if (p.size != 3) return null
        val h = p[0].toLongOrNull() ?: return null
        val m = p[1].toLongOrNull() ?: return null
        val s = p[2].toDoubleOrNull() ?: return null
        return (h * 3600 + m * 60) * 1000 + Math.round(s * 1000)
    }

    private fun stamp(ms: Long): String = "%02d:%02d:%02d.%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
}
