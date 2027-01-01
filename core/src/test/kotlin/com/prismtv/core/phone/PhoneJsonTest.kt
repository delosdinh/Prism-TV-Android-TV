package com.prismtv.core.phone

import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed
import com.prismtv.core.browse.Shape
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.sync.SampleStats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneJsonTest {
    private fun o(text: String) = parseJson(text) as JsonObject

    @Test
    fun cardsAndLinks() {
        val c = PhoneJson.card(SampleFeed.title(0, Kind.MOVIE))
        assertEquals("movie", c["kind"].str)
        assertEquals("prism://title?kind=movie&tmdb=900000", c["url"].str)
        assertEquals("https://image.tmdb.org/t/p/w342/abc.jpg", PhoneJson.small("https://image.tmdb.org/t/p/original/abc.jpg", "w342"))
        val t = PhoneLink.read("prism://play?kind=episode&tmdb=1399&season=2&episode=5&resume=1")!!
        assertEquals(PhoneLink.Target("play", Kind.EPISODE, 1399, 2, 5, true), t)
        assertEquals(Kind.PERSON, PhoneLink.read("prism://person?id=287")!!.kind)
        assertNull(PhoneLink.read("plugin://plugin.video.x/?action=play"))
        assertNull(PhoneLink.read("prism://delete?kind=movie&tmdb=1"))
    }

    @Test
    fun rowsEdits() {
        val lay = HomeLayout.read("")
        val hubs = PhoneJson.hubs(lay) { true }["hubs"] as JsonArray
        assertEquals(HomeLayout.HUBS.size, hubs.size)
        val watch = lay.getValue("watch")
        val moved = PhoneJson.rowsOp(lay, o("""{"hub":"watch","op":"down","index":0}"""))!!
        assertEquals(watch[0].id, moved.getValue("watch")[1].id)
        val order = (watch.indices.reversed()).joinToString(",")
        val turned = PhoneJson.rowsOp(lay, o("""{"hub":"watch","op":"order","order":[$order]}"""))!!
        assertEquals(watch.reversed().map { it.id }, turned.getValue("watch").map { it.id })
        assertNull("a wrong order is refused", PhoneJson.rowsOp(lay, o("""{"hub":"watch","op":"order","order":[0,0]}""")))
        val big = PhoneJson.rowsOp(lay, o("""{"hub":"watch","op":"shape_big","index":0}"""))!!
        assertEquals(Shape.BIG, big.getValue("watch")[0].shape)
        val addable = PhoneJson.addable(lay, "watch")["choices"] as JsonArray
        assertTrue(addable.isNotEmpty())
        val id = (addable[0] as JsonObject)["id"].str
        val added = PhoneJson.add(lay, o("""{"hub":"watch","choice":{"type":"builtin","id":"$id"}}"""))!!
        assertEquals(id, added.getValue("watch").last().id)
    }

    @Test
    fun statsInTheAddOnsShape() {
        val s = PhoneJson.stats(SampleStats.stats())
        assertEquals("1342", s["hours"].str)
        assertEquals("Sat", s["busiest"].str)
        assertEquals(7, (s["by_day"] as JsonArray).size)
        assertEquals("214", (s["split"] as JsonObject)["movies"].str)
        assertEquals("0", PhoneJson.stats(null)["movies"].str)
    }

    @Test
    fun settingsPageAndChanges() {
        val values = HashMap(AndroidCatalogue.defaults)
        val page = PhoneSettings.page { values[it].orEmpty() }
        val tabs = page["tabs"] as JsonArray
        assertTrue(tabs.any { (it as JsonObject)["id"].str == "accounts" })
        val text = page.toString()
        assertFalse("the phone app's own switch stays on the TV", text.contains("\"phone_app\""))
        assertFalse("Kodi's own pages are left out", text.contains("kodi:"))
        assertNotNull((page["values"] as JsonObject)["lite_mode"])
        var wrote: Pair<String, String>? = null
        val ok = PhoneSettings.change(o("""{"id":"lite_mode","value":true}""")) { k, v -> wrote = k to v }
        assertEquals("true", ok["ok"].str)
        assertEquals("lite_mode" to "true", wrote)
        assertEquals("false", PhoneSettings.change(o("""{"id":"phone_app","value":false}""")) { _, _ -> }["ok"].str)
        assertEquals("false", PhoneSettings.change(o("""{"id":"tmdb_api_key","value":"x"}""")) { _, _ -> }["ok"].str)
    }

    @Test
    fun theAddOnsAndMadeRowsAreAddedFromThePhoneWithoutTheirLinks() {
        val one = com.prismtv.core.browse.RowSpec.addon("https://one.example/secret-key/manifest.json", listOf(listOf("movie", "trend")), "Trending", srcName = "Add-on One")
        val extra = listOf(com.prismtv.core.browse.RowChoice("Trending (Movies)", "Add-on One", "Nuvio", one))
        val l = HomeLayout.read("")
        val offered = PhoneJson.addable(l, "movies", extra).toString()
        assertFalse("an add-on's link never goes to the phone", "secret-key" in offered)
        val added = PhoneJson.add(l, o("""{"hub":"movies","choice":{"type":"extra","k":"${one.uid}"}}""")) { extra }!!
        assertEquals(one.uid, added.getValue("movies").last().uid)
        assertNull(PhoneJson.add(l, o("""{"hub":"movies","choice":{"type":"extra","k":"addon:nope"}}""")) { extra })
        // Group Catalogues Into One Row from the phone (Kodi's phone page): by the rows' keys, links kept on the TV
        val two = com.prismtv.core.browse.RowSpec.addon("https://one.example/secret-key/manifest.json", listOf(listOf("movie", "mcu2")), "MCU Phase 2", srcName = "Add-on One")
        val three = com.prismtv.core.browse.RowSpec.addon("https://one.example/secret-key/manifest.json", listOf(listOf("movie", "mcu3")), "MCU Phase 3", srcName = "Add-on One")
        val live = com.prismtv.core.browse.RowSpec.addon("https://one.example/secret-key/manifest.json", listOf(listOf("movie", "byw")), "Because You Watched", live = "true")
        val cats = extra + listOf(two, three, live).map { com.prismtv.core.browse.RowChoice(it.name, "Add-on One", "Nuvio", it) }
        val choices = (PhoneJson.addable(l, "movies", cats)["choices"] as JsonArray).map { it as kotlinx.serialization.json.JsonObject }
        assertEquals(listOf(true, true, true, false), choices.filter { it["type"].str == "extra" }.map { it["groupable"].str == "true" })
        val grouped = PhoneJson.add(l, o("""{"hub":"movies","choice":{"type":"group","ks":["${three.uid}","${two.uid}","${live.uid}"],"title":""}}""")) { cats }!!
        val g = grouped.getValue("movies").last()
        assertTrue(g.isGroup)
        assertEquals("MCU", g.name)
        assertEquals(listOf("mcu3", "mcu2"), g.cats.map { it[1] })     // in the order ticked, the changing list left out
        assertNull(PhoneJson.add(l, o("""{"hub":"movies","choice":{"type":"group","ks":["addon:nope"],"title":"X"}}""")) { cats })
        // Make Your Own from the phone, then renamed there
        val made = PhoneJson.add(l, o("""{"hub":"movies","choice":{"type":"custom","q":{"type":"filters","media":"movie","genre":18,"genre_name":"Drama"},"title":"","shape":"landscape"}}"""))!!
        val row = made.getValue("movies").last()
        assertEquals("Drama Movies", row.title)
        assertEquals(Shape.LANDSCAPE, row.shape)
        val hubs = PhoneJson.hubs(made) { true }["hubs"] as JsonArray
        val listed = ((hubs.first { (it as JsonObject)["id"].str == "movies" } as JsonObject)["rows"] as JsonArray).last() as JsonObject
        assertEquals("Your filters", listed["source"].str)
        assertEquals("true", listed["named"].toString())
        val renamed = PhoneJson.rowsOp(made, o("""{"hub":"movies","op":"rename","index":${made.getValue("movies").size - 1},"title":"Dramas"}"""))!!
        assertEquals("Dramas", renamed.getValue("movies").last().title)
    }

    @Test
    fun aTitlesPageOnThePhoneSaysWherePlayStarts() {
        val show = com.prismtv.core.browse.Title(
            Kind.TV, tmdb = 1399, title = "The Long Night", logo = "https://image.tmdb.org/t/p/original/logo.png",
            fanart = "https://image.tmdb.org/t/p/original/back.jpg", plot = "Winter comes.", directors = listOf("A. Maker"),
            cast = listOf(com.prismtv.core.browse.Credit(7, "Sam Player", "Jon", "https://image.tmdb.org/t/p/original/sam.jpg")),
            facts = listOf("Status" to "Ended"),
            seasonList = listOf(com.prismtv.core.browse.SeasonInfo(0, "", 3, "", ""), com.prismtv.core.browse.SeasonInfo(1, "", 10, "", ""),
                com.prismtv.core.browse.SeasonInfo(2, "", 10, "", "")),
        )
        // stopped part-way through S2 E4: Resume it, the seasons in the TV's order (Specials last), what was watched
        val page = PhonePages.title(show, com.prismtv.core.sync.PlayTarget(2, 4, 40.0), setOf(1 to 1, 1 to 2, 2 to 1))
        assertEquals("Resume S2 E4", page["play"].str)
        assertEquals("prism://play?kind=tv&tmdb=1399&season=2&episode=4&resume=1", page["play_url"].str)
        assertEquals("Created by A. Maker", page["made"].str)
        assertEquals("https://image.tmdb.org/t/p/w500/logo.png", page["logo"].str)
        val seasons = page["seasons"] as JsonArray
        assertEquals(listOf("Season 1", "Season 2", "Specials"), seasons.map { (it as JsonObject)["name"].str })
        assertEquals("2", (seasons[0] as JsonObject)["watched"].toString())
        assertEquals("https://image.tmdb.org/t/p/w185/sam.jpg", ((page["cast"] as JsonArray)[0] as JsonObject)["photo"].str)
        // nothing watched yet: the first episode; a film: Play, or Resume where it was stopped
        assertEquals("Play S1 E1", PhonePages.title(show, null, emptySet())["play"].str)
        val film = com.prismtv.core.browse.Title(Kind.MOVIE, tmdb = 5, title = "A Film", directors = listOf("B. Maker"))
        assertEquals("Play", PhonePages.title(film, com.prismtv.core.sync.PlayTarget(), emptySet())["play"].str)
        val resumed = PhonePages.title(film, com.prismtv.core.sync.PlayTarget(percent = 30.0), emptySet())
        assertEquals("Resume", resumed["play"].str)
        assertEquals("Directed by B. Maker", resumed["made"].str)
        assertEquals("prism://play?kind=movie&tmdb=5&resume=1", resumed["play_url"].str)
        // what the TV plays, for the phone's bar
        val now = PhoneNow("video", "A Film", art = "https://image.tmdb.org/t/p/original/a.jpg", positionMs = 5000, durationMs = 60000, playing = true).toJson()
        assertEquals("https://image.tmdb.org/t/p/w780/a.jpg", now["art"].str)
        assertEquals("5000", now["position"].toString())
        assertEquals("true", now["playing"].toString())
    }
}
