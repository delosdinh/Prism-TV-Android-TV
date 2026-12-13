package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Group rows (Add a Row › Group catalogues into one row: rows.add_group_row, addon_rows.group_tiles). */
class GroupRowsTest {
    private val link = "https://one.example/manifest.json"
    private val manifest = """{"id": "one", "name": "Add-on One", "catalogs": [
        {"type": "movie", "id": "p1", "name": "MCU Phase 1"}, {"type": "movie", "id": "p2", "name": "MCU Phase 2"},
        {"type": "series", "id": "p2", "name": "MCU Phase 2"}]}"""

    private fun web() = FakeWeb { url ->
        when (url) {
            link -> HttpAnswer(200, manifest)
            "https://one.example/catalog/movie/p1.json" -> HttpAnswer(200, """{"metas": [
                {"id": "tmdb:1", "type": "movie", "name": "A", "background": "https://pic.example/a-back.jpg", "poster": "https://pic.example/a.jpg"},
                {"id": "tmdb:2", "type": "movie", "name": "B"}]}""")
            "https://one.example/catalog/movie/p2.json" -> HttpAnswer(200, """{"metas": [{"id": "tmdb:3", "type": "movie", "name": "C", "poster": "https://pic.example/c.jpg"}]}""")
            "https://one.example/catalog/series/p2.json" -> HttpAnswer(200, """{"metas": [{"id": "tmdb:tv:4", "type": "series", "name": "D"}]}""")
            else -> HttpAnswer(404, "")
        }
    }

    private fun rows(web: FakeWeb) = SourceRows(
        web, MemoryCache(), Browse(Tmdb(web, { TmdbKey(apiKey = "k") }, MemoryCache())),
        links = { listOf(link) }, sourceOf = { "Nuvio" }, setting = { "" },
    )

    private fun group(r: SourceRows): RowSpec {
        val c = r.catalogChoices()
        val picked = listOf(c.first { it.title == "MCU Phase 1 (Movies)" }, c.first { it.title == "MCU Phase 2 (Movies & Shows)" })
        val entries = picked.map { RowSpec.entryOf(it.row) }
        return RowSpec.group(entries, RowSpec.groupName(entries.map { it[2] }))
    }

    @Test
    fun aGroupIsOneTilePerCatalogueAndATileOpensItsCatalogue() = runBlocking {
        val r = rows(web())
        val g = group(r)
        assertEquals("MCU", g.title)
        assertEquals(listOf(listOf("movie", "p1", "MCU Phase 1", link), listOf("movie|series", "p2|p2", "MCU Phase 2", link)), g.cats)
        assertTrue(g.isGroup)
        assertFalse(HomeLayout.canTop10(g))
        val tiles = r.row(g)
        assertEquals(listOf("MCU Phase 1", "MCU Phase 2"), tiles.map { it.title })
        assertTrue(tiles.all { it.kind == Kind.FOLDER && it.folder?.target == SourceRows.CATALOGUE })
        // the first title's backdrop on the tile (its poster when it has none)
        assertEquals("https://pic.example/a-back.jpg", tiles[0].landscape)
        assertEquals("https://pic.example/c.jpg", tiles[1].landscape)
        // a tile's page: the catalogue's titles (films and shows of a list offered for both), one page
        assertEquals(listOf(3, 4), r.catalogue(tiles[1].folder!!.id, 1).map { it.tmdb })
        assertEquals(emptyList<Int>(), r.catalogue(tiles[1].folder!!.id, 2).map { it.tmdb })
        // as posters: every catalogue's titles in one row, taking turns
        val posters = HomeLayout.setGroupPosters(mapOf("watch" to listOf(g)), "watch", 0, true).getValue("watch")[0]
        assertEquals(Shape.POSTER, posters.shape)
        assertEquals(listOf(1, 3, 2, 4), r.row(posters).map { it.tmdb })
    }

    @Test
    fun aGroupIsKeptInTheLayoutAsTheAddOnKeepsIt() {
        val g = RowSpec.group(listOf(listOf("movie", "mcu1", "MCU Phase 1", "https://a.invalid/manifest.json"),
            listOf("movie|series", "mcu2|mcu2", "MCU Phase 2", "https://a.invalid/manifest.json")), "MCU")
        // the add-on's addon_key over "group|type/id/name/link,..."
        assertEquals("bcc0c39b54", g.k)
        var l = HomeLayout.addRow(HomeLayout.read(""), "movies", g)
        l = HomeLayout.setGroupPosters(l, "movies", l.getValue("movies").size - 1, true)
        val text = HomeLayout.write(l)
        val back = HomeLayout.read(text).getValue("movies").last()
        assertEquals(g.uid, back.uid)
        assertEquals(g.cats, back.cats)
        assertTrue(back.group && back.posters)
        assertEquals("Group", back.srcName)
        // the add-on's own layout: a group row as it writes it, and a Kodi add-on's folder (left out on Android)
        val kodi = """{"watch": [{"id": "addon", "src": "group", "group": true, "title": "MCU", "shape": "landscape",
            "cats": [["movie", "mcu1", "MCU Phase 1", "https://a.invalid/manifest.json"], ["movie", "x"]], "k": "abc"},
            {"id": "addon", "src": "kodi:plugin.video.x", "cats": [["folder", "plugin://x"]], "title": "X"}]}"""
        val rows = HomeLayout.read(kodi).getValue("watch")
        assertEquals(1, rows.size)
        assertEquals(listOf(listOf("movie", "mcu1", "MCU Phase 1", "https://a.invalid/manifest.json")), rows[0].cats)
        assertFalse(rows[0].posters)
    }

    @Test
    fun aGroupsNameIsWhatItsCataloguesNamesShare() {
        assertEquals("MCU", RowSpec.groupName(listOf("MCU Phase 1", "MCU Phase 2")))
        assertEquals("Trending", RowSpec.groupName(listOf("Trending", "Trending")))
        assertEquals("Star", RowSpec.groupName(listOf("Star Wars", "Star Trek")))
        assertEquals("The Office", RowSpec.groupName(listOf("The Office", "The Crown")))
        assertEquals("Solo", RowSpec.groupName(listOf("Solo")))
        assertEquals("My Group", RowSpec.groupName(emptyList()))
        assertEquals(listOf(listOf("movie", "a"), listOf("series", "b")), SourceRows.splitCats("movie|series", "a|b"))
        assertEquals(listOf(listOf("movie", "a|b")), SourceRows.splitCats("movie", "a|b"))
    }
}
