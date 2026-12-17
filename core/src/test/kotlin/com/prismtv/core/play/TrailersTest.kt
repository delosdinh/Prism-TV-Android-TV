package com.prismtv.core.play

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Trailers as the add-on finds them (trailers.py): IMDb's links, the stream picked, YouTube's key from TMDb. */
class TrailersTest {
    private fun list(json: String) = (parseJson(json) as JsonObject)["urls"].objs

    @Test fun picksTheBestMp4UnderTheHeight() {
        val urls = list(
            """{"urls":[{"videoDefinition":"DEF_1080p","videoMimeType":"MP4","url":"https://v/1080.mp4"},
            {"videoDefinition":"DEF_720p","videoMimeType":"MP4","url":"https://v/720.mp4"},
            {"videoDefinition":"DEF_AUTO","videoMimeType":"M3U8","url":"https://v/a.m3u8"},
            {"videoDefinition":"DEF_480p","videoMimeType":"MP4","url":"http://v/plain.mp4"}]}""",
        )
        assertEquals("https://v/1080.mp4", Trailers.pickStream(urls, 1080))
        assertEquals("https://v/720.mp4", Trailers.pickStream(urls, 720))
        assertEquals("https://v/720.mp4", Trailers.pickStream(urls, 480))      // none under: the smallest MP4
        assertEquals("https://v/a.m3u8", Trailers.pickStream(list("""{"urls":[{"videoMimeType":"M3U8","url":"https://v/a.m3u8"}]}"""), 1080))
        assertEquals(720, Trailers.maxHeight("imdb720"))
        assertEquals(1080, Trailers.maxHeight("imdb1080"))
    }

    @Test fun youtubeKeyPrefersAnOfficialTrailer() {
        val videos = parseJson(
            """{"results":[{"site":"YouTube","type":"Teaser","key":"teaser00001","official":true,"size":2160},
            {"site":"YouTube","type":"Trailer","key":"fanmade0001","official":false,"size":2160},
            {"site":"YouTube","type":"Trailer","key":"official001","official":true,"size":1080,"published_at":"2024-01-01"},
            {"site":"Vimeo","type":"Trailer","key":"vimeo000001","official":true}]}""",
        ) as JsonObject
        assertEquals("official001", Trailers.youtubeKey(videos))
        assertEquals("", Trailers.youtubeKey(null))
    }

    @Test fun findsAtImdbPassingOverARefusingHost() {
        val asked = mutableListOf<String>()
        val web = object : Http {
            override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")
            override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
                asked += url
                if (url == Trailers.ENDPOINTS[0]) return HttpAnswer(403, "")
                return HttpAnswer(200, """{"data":{"title":{"latestTrailer":{"id":"vi1","playbackURLs":[{"videoDefinition":"DEF_1080p","videoMimeType":"MP4","url":"https://v/t.mp4"}]}}}}""")
            }
        }
        val finder = TrailerFinder(web)
        assertEquals("https://v/t.mp4", finder.find("tt0133093"))
        assertEquals(listOf(Trailers.ENDPOINTS[0], Trailers.ENDPOINTS[1]), asked)
        // kept: not asked again; a bad id is never asked
        assertEquals("https://v/t.mp4", finder.find("tt0133093"))
        assertNull(finder.find("603"))
        assertEquals(2, asked.size)
    }
}
