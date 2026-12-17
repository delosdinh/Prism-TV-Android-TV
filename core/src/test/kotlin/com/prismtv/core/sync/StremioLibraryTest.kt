package com.prismtv.core.sync

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.StremioAccount
import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.bool
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.play.Playing
import com.prismtv.core.play.Progress
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Writes to a Stremio account's library (the add-on's sync/stremio_account.py writes, its test_v075 cases). */
class StremioLibraryTest {
    private val kept = HashMap<String, String>()
    private val keep = Keep({ kept[it].orEmpty() }, { id, v -> kept[id] = v })

    /** Stremio's API with one library held: datastoreGet answers from it, datastorePut changes it. */
    private class Stremio : Http {
        val library = LinkedHashMap<String, JsonObject>()
        val puts = mutableListOf<List<JsonObject>>()
        var refuse = false

        override fun get(url: String, headers: Map<String, String>) = HttpAnswer(404, "")

        override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
            val ask = parseJson(body).obj
            return when {
                url.endsWith("datastoreGet") -> {
                    val ids = ask("ids").arr()
                    val rows = if (ask("all").bool == true) library.values.toList() else ids.mapNotNull { library[it] }
                    HttpAnswer(200, """{"result":[${rows.joinToString(",")}]}""")
                }
                url.endsWith("datastorePut") -> {
                    if (refuse) return HttpAnswer(200, """{"error":{"message":"no","code":1}}""")
                    val changes = ask("changes").objs
                    puts += changes
                    changes.forEach { library[it("_id").str] = it }
                    HttpAnswer(200, """{"result":{"success":true}}""")
                }
                else -> HttpAnswer(404, "")
            }
        }

        private fun kotlinx.serialization.json.JsonElement?.arr(): List<String> =
            (this as? kotlinx.serialization.json.JsonArray)?.map { it.str } ?: emptyList()
    }

    private val web = Stremio()
    private val accounts = Accounts(web, keep)
    private val clock = { 1_765_000_000_000L }      // 2025-12-06T05:46:40Z

    /** A series of 2 seasons x 3 episodes and a special, as Cinemeta lists them (out of order). */
    private val episodes: (String) -> List<JsonObject>? = { imdb ->
        val list = (listOf(0 to 1) + (1..2).flatMap { s -> (1..3).map { s to it } }).reversed()
        list.map { (s, e) -> parseJson("""{"id":"$imdb:$s:$e","season":$s,"episode":$e}""").obj!! }
    }

    private val lib = StremioLibrary(accounts.stremio, episodes, clock)

    private fun signIn() = keep.putJson(StremioAccount.TOKEN, mapOf("auth_key" to "k", "user_id" to "u"))

    @Test
    fun theWatchedFieldIsWrittenAsStremioWritesIt() {
        val ids = (1..5).map { "tt1:1:$it" }
        val field = WatchedField(ids)
        field.mark("tt1:1:2", true)
        field.mark("tt1:1:4", true)
        assertFalse(field.mark("tt1:9:9", true))
        // the add-on's (and Stremio's) text for the same marks: anchored on the last watched, zlib level 6
        assertEquals("tt1:1:4:4:eJzjAgAACwAL", field.toString())
        assertEquals(listOf("tt1:1:2", "tt1:1:4"), WatchedField.parse(field.toString(), ids).watchedIds())
    }

    @Test
    fun aPlaceIsKeptOnATitleOnlyPlayedAsStremiosAppsKeepIt() {
        signIn()
        lib.progress(StremioLibrary.Mark("tt0133093", true, title = "The Matrix"), stop = false, percent = 25.0, positionS = 1_500.0, durationS = 8_160.0)
        val item = web.library.getValue("tt0133093")
        assertEquals("movie", item("type").str)
        assertEquals("The Matrix", item("name").str)
        assertEquals(true, item("removed").bool)
        assertEquals(true, item("temp").bool)
        assertEquals("2025-12-06T05:46:40.000Z", item("_mtime").str)
        val st = item("state").obj
        assertEquals(1_500_000L, st("timeOffset").long)
        assertEquals(8_160_000L, st("duration").long)
        assertEquals("tt0133093", st("video_id").str)
        assertEquals(JsonNull, st!!["watched"])
        // no length: nothing written (Stremio keeps real times)
        web.puts.clear()
        lib.progress(StremioLibrary.Mark("tt0111161", true), stop = false, percent = 10.0, positionS = 0.0, durationS = 0.0)
        assertTrue(web.puts.isEmpty())
    }

    @Test
    fun aFinishedEpisodeIsMarkedAndThePlaceMovesOnToTheNextUnwatched() {
        signIn()
        lib.progress(StremioLibrary.Mark("tt9", false, 1, 3, "Show"), stop = false, percent = 50.0, positionS = 600.0, durationS = 1_200.0)
        lib.progress(StremioLibrary.Mark("tt9", false, 1, 3, "Show"), stop = true, percent = 95.0, positionS = 1_140.0, durationS = 1_200.0)
        val st = web.library.getValue("tt9")("state").obj
        // the special (season 0) is skipped when moving on; 1x3 is followed by 2x1
        assertEquals("tt9:2:1", st("video_id").str)
        assertEquals(1, st("timeOffset").int)
        assertEquals(1, st("timesWatched").int)
        assertEquals(listOf("tt9:1:3"), WatchedField.parse(st("watched").str, WatchedField.orderVideos(episodes("tt9")!!)).watchedIds())
        // unmarked again: the field goes back to null
        lib.watched(listOf(StremioLibrary.Mark("tt9", false, 1, 3)), on = false)
        assertEquals(JsonNull, web.library.getValue("tt9")("state").obj!!["watched"])
    }

    @Test
    fun aFilmsMarksCountAndTheLibraryIsTheWatchlist() {
        signIn()
        lib.watched(listOf(StremioLibrary.Mark("tt0133093", true, title = "The Matrix")), on = true)
        var st = web.library.getValue("tt0133093")("state").obj
        assertEquals(1, st("timesWatched").int)
        assertEquals(1, st("flaggedWatched").int)
        lib.watched(listOf(StremioLibrary.Mark("tt0133093", true)), on = false)
        st = web.library.getValue("tt0133093")("state").obj
        assertEquals(0, st("timesWatched").int)
        // only played: not in the Library; added: in it, its place kept
        assertEquals(emptyList<Pair<String, Boolean>>(), lib.libraryTitles())
        lib.library("tt0133093", film = true, add = true, title = "The Matrix")
        assertEquals(listOf("tt0133093" to true), lib.libraryTitles())
        assertEquals(false, web.library.getValue("tt0133093")("temp").bool)
        lib.library("tt0133093", film = true, add = false)
        assertEquals(emptyList<Pair<String, Boolean>>(), lib.libraryTitles())
    }

    @Test
    fun theSyncWritesAndTheScrobbleReachStremioWhenItIsSentTo() {
        signIn()
        accounts.sync.makeMain("stremio")
        val writes = SyncWrites(accounts, toTmdb = { if (it == "tt0133093") 603 else null }, clock = clock, videos = episodes)
        assertEquals(listOf("stremio"), writes.targets())
        assertEquals(emptyList<String>(), writes.watchlist(WriteRef("movie", 603, "tt0133093", title = "The Matrix"), add = true))
        assertEquals(setOf("movie:603"), writes.readWatchlist())
        assertEquals(emptyList<String>(), writes.watched(listOf(WriteRef("episode", 1, "tt9", 2, 2, "Show")), watched = true))
        assertTrue(web.library.getValue("tt9")("state").obj("watched").str.startsWith("tt9:2:2:6:"))
        // a refusal names Stremio
        web.refuse = true
        assertEquals(listOf("stremio"), writes.watched(listOf(WriteRef("movie", 603, "tt0133093")), watched = true))
        web.refuse = false
        // the player's scrobble
        val progress = Progress(keep, accounts, videos = episodes, clock = clock)
        progress.scrobble(Playing(1, "tt9", 1, 1, "Show", "https://poster"), "pause", 30.0, 300.0 to 1_000.0)
        val st = web.library.getValue("tt9")("state").obj
        assertEquals("tt9:1:1", st("video_id").str)
        assertEquals(300_000L, st("timeOffset").long)
    }
}
