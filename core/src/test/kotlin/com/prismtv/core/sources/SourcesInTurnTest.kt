package com.prismtv.core.sources

import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Row
import com.prismtv.core.stremio.Stream
import com.prismtv.core.words.WordLanguage
import com.prismtv.core.words.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Switch sources automatically (Trung, 2 Jan 2027): "it will go down the list of sources until one works (except the
 * secondary language priority unless they’re genuinely the next recommended)".
 */
class SourcesInTurnTest {
    private fun src(desc: String, gb: Int, name: String = "[TB+]") =
        Sources.describe(Stream("https://example.invalid/$gb.mkv", emptyMap(), name, "$desc $gb GB", "", "$desc.$gb.mkv", 0, "AIOStreams"))

    private val best = src("Movie.2160p.BluRay.REMUX.DV.HDR10.TrueHD.7.1.Atmos", 60)
    private val hdr = src("Movie.2160p.BluRay.REMUX.HDR10.TrueHD.7.1.Atmos", 50)
    private val web = src("Movie.2160p.WEB-DL.DDP5.1", 15)
    private val hd = src("Movie.1080p.BluRay.REMUX", 30)
    private val hdWeb = src("Movie.1080p.WEB-DL", 6)
    private val vi4k = src("Movie.2160p.WEB-DL 🗣 🇻🇳", 20)
    private val viHd = src("Movie.1080p.WEB-DL.Thuyet.Minh", 4)
    private val both = src("Movie.1080p.BluRay 🗣 🇬🇧 🇻🇳", 12)

    private val shown = Sources.arrange(listOf(hdWeb, viHd, hd, both, web, vi4k, hdr, best), second = "vi")
    private fun turn(from: Source, list: List<Source> = shown, sort: String = "recommended", second: String? = "vi") =
        Sources.inTurn(list, list.indexOf(from), sort, "en", second).map { list[it] }

    @Test
    fun aSourceMovedUpForTheSecondLanguageWaitsForItsOwnPlace() {
        // the list itself: the second language straight after the top one
        assertEquals(listOf(best, vi4k, both, viHd, hdr, web, hd, hdWeb), shown)
        // in turn: the next best, whatever its language; the Vietnamese 4K one comes before the plain one it beats
        assertEquals(listOf(hdr, vi4k, web, hd, both, hdWeb, viHd), turn(best))
        // from further down the list: only what is below it
        assertEquals(listOf(hd, hdWeb), turn(web))
        // one with both languages, chosen near the top: the best of those below it, not the next Vietnamese one
        assertEquals(hdr, turn(both).first())
    }

    @Test
    fun someoneWatchingInTheSecondLanguageStaysInIt() {
        assertEquals(listOf(both, viHd, hdr, web, hd, hdWeb), turn(vi4k))
        // Next Episode carries on from a Vietnamese one, put before the suggestion
        val last = viHd.copy(remembered = true)
        val next = Sources.carriedFirst(Sources.arrange(listOf(hdWeb, last, hd, both, vi4k, best), second = "vi"))
        assertEquals(listOf(last, vi4k, both, best, hd, hdWeb), listOf(last) + turn(last, next))
        // it is only the best there is: the others as they would be anyway
        val few = Sources.arrange(listOf(hd, hdWeb, viHd, vi4k), second = "vi")
        assertEquals(listOf(vi4k, hd, hdWeb, viHd), listOf(vi4k) + turn(vi4k, few))
    }

    @Test
    fun noSecondLanguageOrAnotherOrderGoesStraightDown() {
        assertEquals(shown.drop(1), turn(best, second = null))
        val bySize = Sources.arrange(shown, sort = "size")
        assertEquals(bySize.drop(1), turn(bySize[0], bySize, sort = "size"))
        assertEquals(emptyList<Source>(), turn(shown.last()))
        assertEquals(emptyList<Int>(), Sources.inTurn(shown, 99))
    }

    @Test
    fun oneThatCannotPlayIsLeftOut() {
        val cam = src("Movie.2026.HDCAM.1080p", 3)
        val waiting = src("Movie.2160p.BluRay.REMUX", 70, name = "[TB download]")
        val other = hd.copy(otherEpisode = "S01E09")
        val list = Sources.arrange(listOf(best, waiting, cam, other, hdWeb))
        assertEquals(listOf(hdWeb), turn(best, list))
        // only cinema recordings to be had: one after the other
        val cams = listOf(cam, src("Movie.2026.CAMRip.720p", 2))
        assertEquals(listOf(cams[1]), turn(cam, cams))
    }

    @Test
    fun theSettingIsOnAndSitsUnderPlayInEveryLanguage() {
        val rows = AndroidCatalogue.tabs.first { it.name == "Playback" }.groups.first { it.label == "Starting" }.rows
        assertEquals(listOf("playback_method", AndroidCatalogue.SWITCH_SOURCES), rows.filterIsInstance<Row.Stored>().map { it.id })
        assertEquals("true", AndroidCatalogue.defaults[AndroidCatalogue.SWITCH_SOURCES])
        val row = AndroidCatalogue.SWITCH_SOURCES_ROW
        val after = "That source didn’t start: its server sent nothing for 45 s. Choose another source."
        for (l in WordLanguage.entries - WordLanguage.ENGLISH) {
            val w = Words.load(l)
            for (t in listOf(row.label, row.help, "That source stopped playing. Trying the next one…", "6 sources tried, none played. Choose another source.", "6 sources tried, none played.\n$after")) {
                assertNotEquals("${l.code}: $t", t, w.of(t))
            }
            assertTrue(l.code, w.of("6 sources tried, none played.\n$after").let { "6" in it && "45" in it })
        }
    }
}
