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
}
