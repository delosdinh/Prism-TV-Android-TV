package com.prismtv.core.sync

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Keep
import com.prismtv.core.accounts.KeyCheck
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Writes to the accounts (the add-on's SyncHub writes): where each goes, its body, and a failure that stops nothing. */
class WritesTest {
    private val kept = HashMap<String, String>()
    private val keep = Keep({ kept[it].orEmpty() }, { id, v -> kept[id] = v })

    private class Web : Http {
        val calls = mutableListOf<Triple<String, String, String>>()     // method, url, body
        var answer: (String) -> HttpAnswer = { HttpAnswer(201, "{}") }
        override fun get(url: String, headers: Map<String, String>): HttpAnswer {
            calls += Triple("GET", url, "")
            return answer(url)
        }
        override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
            calls += Triple("POST", url, body)
            return answer(url)
        }
    }

    private val web = Web()
    private val accounts = Accounts(web, keep)
    private val writes = SyncWrites(accounts, clock = { 1_765_000_000_000L })

    private fun signIn(vararg ids: String) {
        for (id in ids) when (id) {
            "trakt" -> {
                kept[Trakt.CLIENT_ID] = "app"
                keep.putJson(Trakt.TOKEN, mapOf("access_token" to "a"))
            }
            "simkl" -> {
                kept[Simkl.CLIENT_ID] = "app"
                keep.putJson(Simkl.TOKEN, mapOf("access_token" to "a"))
            }
            "mdblist" -> kept[KeyCheck.MDBLIST] = "k"
        }
    }

    @Test
    fun watchedMarksGoToEveryAccountSentToInTheSameShape() {
        signIn("trakt", "simkl", "mdblist")
        accounts.sync.makeMain("trakt")
        kept["send_mdblist"] = "true"                 // Simkl is signed in but nothing is sent to it
        val eps = listOf(WriteRef("episode", 95396, "tt11280740", 2, 3), WriteRef("episode", 95396, "tt11280740", 2, 4))
        assertEquals(emptyList<String>(), writes.watched(eps, watched = true))
        assertEquals(listOf("https://api.trakt.tv/sync/history"), web.calls.filter { "trakt" in it.second }.map { it.second })
        val mdb = web.calls.single { "mdblist" in it.second }
        assertTrue(mdb.second.startsWith(MdblistSource.API + "/sync/watched?apikey="))
        val shows = parseJson(mdb.third).obj?.get("shows").objs
        assertEquals("95396", shows.single()["ids"].obj?.get("tmdb").str)
        assertEquals(2, shows.single()["seasons"].objs.single()["episodes"].objs.size)
        assertTrue(web.calls.none { "simkl" in it.second })
        web.calls.clear()
        writes.watched(listOf(WriteRef("movie", 603)), watched = false)
        assertEquals(listOf("https://api.trakt.tv/sync/history/remove"), web.calls.filter { "trakt" in it.second }.map { it.second })
        assertTrue(""""watched_at"""" !in web.calls.first().third)
    }

    @Test
    fun aFailingAccountIsNamedAndTheRestStillGo() {
        signIn("trakt", "mdblist")
        accounts.sync.makeMain("trakt")
        kept["send_mdblist"] = "true"
        web.answer = { url -> if ("trakt" in url) HttpAnswer(503, "") else HttpAnswer(200, "{}") }
        assertEquals(listOf("trakt"), writes.rate(WriteRef("movie", 603), 9))
        val mdb = web.calls.last()
        assertTrue(mdb.second.startsWith(MdblistSource.API + "/sync/ratings?"))
        assertEquals("""{"movies":[{"ids":{"tmdb":603},"rating":9}]}""", mdb.third)
        writes.rate(WriteRef("tv", 1399), null)
        assertTrue(web.calls.last().second.startsWith(MdblistSource.API + "/sync/ratings/remove?"))
        assertEquals("""{"shows":[{"ids":{"tmdb":1399}}]}""", web.calls.last().third)
    }

    @Test
    fun simklsPlanToWatchIsOnlyTouchedWhenTheTitleIsInNoOtherList() {
        signIn("simkl")
        accounts.sync.makeMain("simkl")
        var lists = """{"movies":[{"status":"completed","movie":{"ids":{"tmdb":603}}}]}"""
        web.answer = { url -> if ("/sync/all-items/movies" in url) HttpAnswer(200, lists) else HttpAnswer(201, "{}") }
        writes.watchlist(WriteRef("movie", 603), add = true)
        assertTrue(web.calls.none { "add-to-list" in it.second })       // watched already: left where it is
        writes.watchlist(WriteRef("movie", 604), add = true)
        val add = web.calls.last()
        assertTrue(add.second.startsWith("https://api.simkl.com/sync/add-to-list?"))
        assertEquals("""{"movies":[{"ids":{"tmdb":604},"to":"plantowatch"}]}""", add.third)
        lists = """{"movies":[{"status":"plantowatch","movie":{"ids":{"tmdb":604}}}]}"""
        writes.watchlist(WriteRef("movie", 604), add = false)
        assertTrue(web.calls.last().second.startsWith("https://api.simkl.com/sync/history/remove?"))
    }

    @Test
    fun theWatchlistIsReadFromTheMainSourceFirst() {
        signIn("trakt", "mdblist")
        accounts.sync.makeMain("mdblist")
        kept["send_trakt"] = "true"
        web.answer = { url ->
            when {
                "mdblist" in url -> HttpAnswer(200, """{"movies":[{"ids":{"tmdb":603}}],"shows":[{"tmdb_id":1399}]}""")
                else -> HttpAnswer(200, "[]")
            }
        }
        assertEquals(setOf("movie:603", "tv:1399"), writes.readWatchlist())
        assertTrue(web.calls.none { "trakt" in it.second })
        // nobody signed in that keeps a watchlist: nothing to read
        assertEquals(null, SyncWrites(Accounts(web, Keep({ "" }, { _, _ -> }))).readWatchlist())
    }
}
