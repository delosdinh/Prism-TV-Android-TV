package com.prismtv.core.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/** Links from the phone (Trung, 23 Dec 2026): pasted, or found in a file, each once, named by host. */
class LinkListsTest {
    @Test
    fun pastedLinksAndAJsonExportBothGiveTheirAddOnLinks() {
        val json = """{"addons":[{"name":"One","manifestUrl":"https:\/\/one.example\/abc123\/manifest.json","logo":"https://one.example/logo.png"},
            {"name":"Two","manifestUrl":"https://two.example/k/manifest.json?x=1"}]}"""
        assertEquals(listOf("https://one.example/abc123/manifest.json", "https://two.example/k/manifest.json?x=1"), LinkLists.find(json, manifests = true))
        assertEquals(listOf("https://a.example/manifest.json", "https://b.example/manifest.json"), LinkLists.find("https://a.example/manifest.json\nhttps://b.example/manifest.json, https://a.example/manifest.json", true))
        // no manifest links: every link is taken (a playlist's own link)
        assertEquals(listOf("http://tv.example:8080/get.php?u=1"), LinkLists.find("my list: http://tv.example:8080/get.php?u=1.", true))
        assertEquals(emptyList<String>(), LinkLists.find("not a link", false))
    }

    @Test
    fun linksAreAddedOnceTakenAwayByPlaceAndNamedByHost() {
        val kept = LinkLists.add("https://a.example/1/manifest.json", listOf("https://b.example/2/manifest.json", "https://a.example/1/manifest.json"))
        assertEquals("https://a.example/1/manifest.json https://b.example/2/manifest.json", kept)
        assertEquals("https://b.example/2/manifest.json", LinkLists.remove(kept, 0))
        assertEquals(listOf("a.example", "b.example"), LinkLists.links(kept).map(LinkLists::host))
        assertEquals("tv.example", LinkLists.host("https://www.tv.example/secret/path"))
        // the Eclipse list as the TV keeps it (commas or spaces)
        assertEquals(2, LinkLists.links("https://a.example/m.json,https://b.example/m.json").size)
    }

    @Test
    fun aLinkMovesUpDownToTheTopOrGoesAndTheFocusFollowsIt() {
        val (a, b, c) = listOf("https://a.example/manifest.json", "https://b.example/manifest.json", "https://c.example/manifest.json")
        val kept = listOf(a, b, c).joinToString(" ")
        assertEquals(listOf(b, a, c), LinkLists.links(LinkLists.move(kept, "", 1, LinkLists.Move.UP)))
        assertEquals(listOf(a, c, b), LinkLists.links(LinkLists.move(kept, "", 1, LinkLists.Move.DOWN)))
        assertEquals(listOf(c, a, b), LinkLists.links(LinkLists.move(kept, "", 2, LinkLists.Move.TOP)))
        assertEquals(listOf(a, c), LinkLists.links(LinkLists.move(kept, "", 1, LinkLists.Move.REMOVE)))
        // nothing happens out of range
        assertEquals(listOf(a, b, c), LinkLists.links(LinkLists.move(kept, "", 5, LinkLists.Move.UP)))
        // what each place offers: first can't go up, last can't go down, first only from the third
        assertEquals(listOf(LinkLists.Move.DOWN, LinkLists.Move.REMOVE), LinkLists.moves(0, 3))
        assertEquals(listOf(LinkLists.Move.UP, LinkLists.Move.TOP, LinkLists.Move.REMOVE), LinkLists.moves(2, 3))
        assertEquals(0, LinkLists.focusAfter(LinkLists.Move.TOP, 2, 3))
        assertEquals(1, LinkLists.focusAfter(LinkLists.Move.REMOVE, 2, 3))
        assertEquals(LinkLists.Move.TOP, LinkLists.Move.of("top"))
    }
}

