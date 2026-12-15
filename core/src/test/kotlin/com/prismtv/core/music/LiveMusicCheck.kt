package com.prismtv.core.music

import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.UrlHttp
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Asks the real services, only on CI (PRISM_LIVE=1; cloud sessions cannot reach them): YouTube Music's Up Next for a
 * well-known song and the songs found for it at Deezer. What came back goes to PRISM_LIVE_OUT (ci-results checks/), so
 * a change in YouTube's answers shows there before anyone hears it. It never fails the build: YouTube can say no.
 */
class LiveMusicCheck {
    private fun out(name: String, text: String) {
        val dir = System.getenv("PRISM_LIVE_OUT")?.takeIf { it.isNotEmpty() } ?: return println(text)
        File(dir).mkdirs()
        File(dir, name).writeText(text)
    }

    @Test
    fun youTubeMusicUpNext() {
        assumeTrue(System.getenv("PRISM_LIVE") == "1")
        val sb = StringBuilder()
        runCatching {
            val http = UrlHttp()
            val yt = YouTubeUpNext(http, { "AU" })
            for ((artist, title) in listOf("Fleetwood Mac" to "Dreams", "Dua Lipa" to "Levitating")) {
                val id = yt.songId(artist, title)
                sb.append("$artist - $title: video ${id ?: "NOT FOUND"}\n")
                val next = id?.let(yt::upNext).orEmpty()
                sb.append("  Up Next: ${next.size} songs\n")
                next.take(25).forEach { sb.append("    ${it.artist} - ${it.title} (${it.seconds} s) -> ${YouTubeUpNext.asSong(it, true)?.let { s -> "${s.artist} - ${s.title}" } ?: "left out"}\n") }
            }
            val settings = mapOf("eclipse_links" to "https://e.example/manifest.json", "yt_suggest" to "covers")
            val hub = MusicHub(http, MemoryCache(), { settings[it].orEmpty() }, { null }, MusicLibrary({ "" }, {}))
            val t0 = System.currentTimeMillis()
            val found = hub.youtubeLike(MusicItem("catalog", MusicKind.TRACK, "dz:0", title = "Dreams", artist = "Fleetwood Mac"))
            sb.append("\nFound at Deezer for Dreams: ${found.size} songs in ${System.currentTimeMillis() - t0} ms\n")
            found.forEach { sb.append("  ${it.id} ${it.artist} - ${it.title} (${it.duration} s)\n") }
        }.onFailure { sb.append("FAILED: $it\n") }
        out("youtube-up-next.txt", sb.toString())
    }

    @Test
    fun lrclibCopies() {
        assumeTrue(System.getenv("PRISM_LIVE") == "1")
        val sb = StringBuilder()
        runCatching {
            val lyrics = Lyrics(UrlHttp(), MemoryCache(), "check")
            val song = MusicItem("catalog", MusicKind.TRACK, "dz:0", title = "Dreams", artist = "Fleetwood Mac", duration = 257)
            for (s in listOf(0, 257, 270, 400)) {
                val f = lyrics.get(song, web = true, seconds = s)
                val first = f.lines.firstOrNull { it.words.isNotEmpty() }
                sb.append("Dreams at ${if (s == 0) "the listed 257" else s.toString()} s: ${f.lines.size} timed lines, first at ${first?.at} \"${first?.words}\"; words only: ${f.plain.isNotEmpty()}\n")
            }
        }.onFailure { sb.append("FAILED: $it\n") }
        out("lrclib.txt", sb.toString())
    }
}
