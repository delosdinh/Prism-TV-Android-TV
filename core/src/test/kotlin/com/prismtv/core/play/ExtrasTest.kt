package com.prismtv.core.play

import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trailers & Extras, on the Kodi add-on's own cases (test_v099141_extras.py). */
class ExtrasTest {
    private fun node(id: String, name: String, kind: String, length: Int = 120) =
        """{"node":{"id":"$id","name":{"value":"${name.replace("\"", "\\\"")}"},"runtime":{"value":$length},"contentType":{"id":"amzn1.imdb.video.contenttype.$kind"},"thumbnail":{"url":"https://m.media-amazon.com/images/M/MV5Babc._V1_.jpg"}}}"""

    private fun list(vararg nodes: String) = (parseJson("""{"edges":[${nodes.joinToString(",")}]}""") as JsonObject)["edges"].objs

    @Test
    fun imdbsStripWithoutItsOwnPiecesAdvertsAndOtherMarketsCopies() {
        val out = Extras.fromImdb(
            list(
                node("vi1000009", "Dune: Desert Visions (Featurette)", "featurette", 66), node("vi1000001", "Final Trailer", "trailer", 155), node("vi1000002", "Main Trailer", "trailer", 214),
                node("vi1000003", "How \"Prophecy\" Takes Us to New Worlds in the Dune-iverse", "clip", 402), node("vi1000004", "The Rise of Timothée Chalamet", "clip", 206),
                node("vi1000005", "Dune: Join Me In Death", "clip", 170), node("vi1000006", "Dune: Becoming Duncan Idaho (UK Behind The Scenes)", "featurette", 184),
                node("vi1000007", "Dune: Celestial Sounds (International Featurette)", "featurette", 228), node("vi1000008", "Dune: Desert Visions (Australia Featurette)", "featurette", 66),
                node("vi1000010", "Dune: Visiones Del Desierto (Latin America Market Featurette Subtitled)", "featurette", 65), node("vi1000011", "Book Tickets", "featurette", 61),
                node("vi1000012", "New on HBO Max", "promotional", 61), node("vi1000013", "Where Could Dune Go Next?", "other", 185),
                node("vi1000014", "Rachel Bloom on the Success of \"Crazy Ex-Girlfriend\"", "interview", 132),
            ),
            "Dune",
        )
        assertEquals(listOf("Final Trailer", "Main Trailer", "Desert Visions", "Becoming Duncan Idaho", "Celestial Sounds", "Join Me In Death"), out.map { it.name })
        assertTrue(out.none { it.youtube })
        assertEquals("https://m.media-amazon.com/images/M/MV5Babc._V1_UX480_.jpg", out[0].picture)
        assertEquals("Trailer  ·  2:35", out[0].line)
    }

    @Test
    fun theSameVideoUnderTwoNamesOnce() {
        val out = Extras.fromImdb(
            list(node("vi1000001", "Dune", "featurette", 228), node("vi1000002", "Dune: Celestial Sounds", "featurette", 228), node("vi1000003", "Dune: Celestial Sounds", "featurette", 226)), "Dune",
        )
        assertEquals(listOf("Celestial Sounds"), out.map { it.name })
    }

    @Test
    fun tmdbsListOnYoutube() {
        val videos = parseJson(
            """{"results":[
            {"site":"YouTube","key":"aaaaaaaaaaa","type":"Featurette","name":"Dune | Official Featurette","official":true,"published_at":"2021-09-01"},
            {"site":"YouTube","key":"bbbbbbbbbbb","type":"Trailer","name":"Dune Official Main Trailer","official":true,"published_at":"2021-07-22"},
            {"site":"YouTube","key":"ccccccccccc","type":"Trailer","name":"Fan trailer","official":false,"published_at":"2021-09-10"},
            {"site":"Vimeo","key":"12345678","type":"Trailer","name":"On Vimeo"},
            {"site":"YouTube","key":"ddddddddddd","type":"Behind the Scenes","name":"Dune: Behind the Scenes"}]}""",
        ) as JsonObject
        val out = Extras.fromTmdb(videos, "Dune")
        assertEquals(listOf("bbbbbbbbbbb", "ccccccccccc", "aaaaaaaaaaa", "ddddddddddd"), out.map { it.id })
        assertEquals("https://img.youtube.com/vi/bbbbbbbbbbb/hqdefault.jpg", out[0].picture)
        assertEquals("Behind the Scenes", out[3].name)
        assertEquals("Behind the Scenes", out[3].line)
    }

    @Test
    fun words() {
        assertEquals("1:02:05", Extras.clock(3725))
        assertEquals("", Extras.clock(0))
        assertEquals("The Royal Houses", Extras.plainName("Dune: The Royal Houses (Featurette)", "Dune"))
        assertEquals("Hela Good", Extras.plainName("Marvel Studios' Thor: Ragnarok - Hela Good", "Thor: Ragnarok"))
        assertEquals("Dune", Extras.plainName("Dune", "Dune"))
        assertTrue(Extras.isImdbVideo("vi1234567"))
        assertFalse(Extras.isImdbVideo("tt1234567"))
    }
}
