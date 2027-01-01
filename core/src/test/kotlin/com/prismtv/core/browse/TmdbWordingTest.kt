package com.prismtv.core.browse

import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.sources.EpisodeNames
import com.prismtv.core.words.WordLanguage
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/**
 * TMDb's wording in the menus' language (Trung's pick D2; the Kodi add-on's 0.99.161). The answers are TMDb's own as the
 * Kodi project read them on his box on 1 Jan 2027: a missing translation gives the film's ORIGINAL title and an empty
 * synopsis, an episode nobody named gives "Folge 1" even where English has a real name, a German search finds "Der Pate"
 * first.
 */
class TmdbWordingTest {
    private fun json(s: String) = parseJson(s).obj!!

    /** TMDb as a table: (path, language) to an answer; every request is written down (path, its questions). */
    private class Table(val answers: Map<Pair<String, String>, String?>) {
        val asked = mutableListOf<Pair<String, Map<String, String>>>()
        val web = FakeWeb { url ->
            val path = url.removePrefix(TMDB_API).substringBefore('?')
            val q = url.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            asked += path to q
            when (val a = answers[path to q["language"].orEmpty()]) {
                null -> HttpAnswer(0, "", "UnknownHostException")
                else -> HttpAnswer(200, a)
            }
        }
    }

    private fun client(answers: Map<Pair<String, String>, String?>, show: String = "vi-VN", cache: MemoryCache = MemoryCache()): Pair<Tmdb, Table> {
        val table = Table(answers)
        return Tmdb(table.web, { TmdbKey(apiKey = "k") }, cache).also { it.show = show } to table
    }

    private val inceptionEn = """{"id": 27205, "title": "Inception", "original_title": "Inception", "original_language": "en",
        "overview": "Cobb, a skilled thief...", "tagline": "Your mind is the scene of the crime.", "status": "Released",
        "poster_path": "/en.jpg", "backdrop_path": "/b.jpg",
        "genres": [{"id": 28, "name": "Action"}, {"id": 878, "name": "Science Fiction"}, {"id": 80, "name": "Crime"}],
        "credits": {"cast": [{"id": 6193, "name": "Leonardo DiCaprio", "character": "Cobb"}],
                    "crew": [{"id": 525, "name": "Christopher Nolan", "job": "Director"}]},
        "recommendations": {"results": [{"id": 157336, "title": "Interstellar", "overview": "Explorers...", "poster_path": "/i-en.jpg"}]}}"""
    private val inceptionVi = """{"id": 27205, "title": "Kẻ Cắp Giấc Mơ", "original_title": "Inception", "original_language": "en",
        "overview": "Cobb là một tên trộm...", "tagline": "Tâm trí bạn là hiện trường.", "status": "Released",
        "poster_path": "/vi.jpg", "backdrop_path": "/b.jpg",
        "genres": [{"id": 28, "name": "Phim Hành Động"}, {"id": 878, "name": "Phim Khoa Học Viễn Tưởng"}, {"id": 80, "name": "Phim Hình Sự"}],
        "recommendations": {"results": [{"id": 157336, "title": "Hố Đen Tử Thần", "overview": "", "poster_path": "/i-vi.jpg"}]}}"""

    @Test
    fun theWordsAreLaidOverTheEnglishAnswerAndNothingElse() {
        val (tmdb, table) = client(mapOf(("/movie/27205" to "en-AU") to inceptionEn, ("/movie/27205" to "vi-VN") to inceptionVi))
        val data = tmdb.movie(27205)!!
        assertEquals("Kẻ Cắp Giấc Mơ", data["title"].str)
        assertEquals("Inception", data["title_en"].str)
        assertTrue(data["overview"].str.startsWith("Cobb là") && data["tagline"].str.startsWith("Tâm trí"))
        assertEquals(listOf("Phim Hành Động", "Phim Khoa Học Viễn Tưởng", "Phim Hình Sự"), data["genres"].objs.map { it["name"].str })
        assertEquals(listOf("Action", "Science Fiction", "Crime"), data["genres"].objs.map { it["name_en"].str })
        // posters change with the language: the English one; people are not wording
        assertEquals("/en.jpg", data["poster_path"].str)
        assertEquals(json(inceptionEn)["credits"], data["credits"])
        val more = data["recommendations"].obj!!["results"].objs[0]
        assertEquals("Hố Đen Tử Thần", more["title"].str)
        assertEquals("Interstellar", more["title_en"].str)
        assertEquals("Explorers...", more["overview"].str)
        assertEquals("/i-en.jpg", more["poster_path"].str)
        // the second request is lighter: the extras with no wording are not fetched twice
        val (first, second) = table.asked
        assertEquals("en-AU", first.second["language"])
        assertTrue("credits" in first.second["append_to_response"].orEmpty())
        assertEquals(mapOf("language" to "vi-VN", "append_to_response" to "recommendations", "api_key" to "k"), second.second)
        // and the card carries both titles: the English one for what is looked up
        val t = Titles.movie(data)
        assertEquals("Kẻ Cắp Giấc Mơ", t.title)
        assertEquals("Inception", t.englishTitle)
        assertEquals(listOf(28, 878, 80), t.genreIds)
        assertTrue(t.poster.endsWith("/en.jpg"))
        val plain = Titles.movie(json(inceptionEn))
        assertEquals("", plain.titleEn)
        assertEquals("Inception", plain.englishTitle)
    }

    @Test
    fun englishIsAskedOnceAndKeptApartFromTheOtherLanguage() {
        val answers = mapOf(("/movie/27205" to "en-AU") to inceptionEn, ("/movie/27205" to "vi-VN") to inceptionVi)
        val cache = MemoryCache()
        val (english, asked) = client(answers, show = "", cache = cache)
        assertEquals("Inception", english.movie(27205)!!["title"].str)
        assertEquals(1, asked.asked.size)
        // the same cache: the English copy is there already
        val (other, otherAsked) = client(answers, cache = cache)
        assertEquals("Kẻ Cắp Giấc Mơ", other.movie(27205)!!["title"].str)
        assertEquals(listOf("vi-VN"), otherAsked.asked.map { it.second["language"] })
        assertEquals("Inception", english.movie(27205)!!["title"].str)
        // asked without the wording (what is written where other devices read it): English
        assertEquals("Inception", other.movie(27205, words = false)!!["title"].str)
        assertEquals(1, otherAsked.asked.size)
        val same = Tmdb(FakeWeb { HttpAnswer(200, "{}") }, { TmdbKey(apiKey = "k") }).also { it.show = "en-AU" }
        assertEquals("", same.show)
    }

    @Test
    fun aTitleNobodyTranslatedKeepsItsEnglishName() {
        val en = json("""{"id": 479207, "title": "Poet and Muse", "original_title": "Runoilija ja muusa", "original_language": "fi",
            "overview": "In 1970s Finland...", "tagline": "A love story"}""")
        val vi = json("""{"id": 479207, "title": "Runoilija ja muusa", "original_title": "Runoilija ja muusa",
            "original_language": "fi", "overview": "", "tagline": ""}""")
        val out = TmdbWording.overlay(en, vi, "vi-VN")
        assertEquals("Poet and Muse", out["title"].str)
        assertNull(out["title_en"])
        assertEquals("In 1970s Finland...", out["overview"].str)
        assertEquals("A love story", out["tagline"].str)
        // but a film of the language itself keeps its own title ("Amores perros" in Spanish)
        val en2 = json("""{"id": 55, "title": "Love's a Bitch", "original_title": "Amores perros", "original_language": "es"}""")
        val es = json("""{"id": 55, "title": "Amores perros", "original_title": "Amores perros", "original_language": "es"}""")
        assertEquals("Amores perros", TmdbWording.overlay(en2, es, "es-ES")["title"].str)
        assertEquals("Love's a Bitch", TmdbWording.overlay(en2, es, "de-DE")["title"].str)
    }

    @Test
    fun aSeasonOrEpisodeNobodyNamedKeepsWhatEnglishSays() {
        val en = json("""{"id": 1, "name": "Miniseries", "season_number": 1, "overview": "",
            "episodes": [{"id": 11, "episode_number": 1, "name": "Jorden", "overview": "A long English synopsis"},
                         {"id": 12, "episode_number": 2, "name": "Episode 2", "overview": ""},
                         {"id": 13, "episode_number": 3, "name": "Lord Snow", "overview": "Jon...",
                          "crew": [{"id": 9, "name": "Brian Kirk", "job": "Director"}]}]}""")
        val de = json("""{"id": 1, "name": "Staffel 1", "season_number": 1, "overview": "",
            "episodes": [{"id": 11, "episode_number": 1, "name": "Folge 1", "overview": ""},
                         {"id": 12, "episode_number": 2, "name": "Folge 2", "overview": ""},
                         {"id": 13, "episode_number": 3, "name": "Lord Schnee", "overview": "Jon (deutsch)...",
                          "crew": [{"id": 9, "name": "ブライアン", "job": "Director"}]}]}""")
        val out = TmdbWording.overlay(en, de, "de-DE")
        assertEquals("Miniseries", out["name"].str)
        val eps = out["episodes"].objs
        assertEquals(listOf("Jorden", "Episode 2", "Lord Schnee"), eps.map { it["name"].str })
        assertEquals("A long English synopsis", eps[0]["overview"].str)
        assertEquals("Jon (deutsch)...", eps[2]["overview"].str)
        assertEquals("Lord Snow", eps[2]["name_en"].str)
        assertEquals(en["episodes"].objs[2]["crew"], eps[2]["crew"])
        for ((said, n) in listOf("Folge 3" to 3, "第3話" to 3, "第 3 集" to 3, "シーズン3" to 3, "Tập 3" to 3, "Épisode 03" to 3, "Эпизод 3" to 3, "에피소드 3" to 3)) {
            assertTrue(said, TmdbWording.numbered(said, n))
        }
        for ((said, n) in listOf("The 3 Kings" to 3, "Episode 13" to 3, "Lord Schnee" to 3, "Folge 3" to null)) {
            assertFalse(said, TmdbWording.numbered(said, n))
        }
        // "Season 1" / "Specials" stay the app's own words (its tables put them into the language)
        val showEn = json("""{"id": 1399, "name": "Game of Thrones", "seasons": [{"id": 1, "season_number": 0, "name": "Specials"},
            {"id": 2, "season_number": 1, "name": "Season 1"}]}""")
        val showDe = json("""{"id": 1399, "name": "Game of Thrones", "seasons": [{"id": 1, "season_number": 0, "name": "Extras"},
            {"id": 2, "season_number": 1, "name": "Staffel 1"}]}""")
        assertEquals(listOf("Specials", "Season 1"), TmdbWording.overlay(showEn, showDe, "de-DE")["seasons"].objs.map { it["name"].str })
        // an episode carries its show's English title beside its own
        val show = Titles.show(json("""{"id": 1399, "name": "Trò Chơi Vương Quyền", "name_en": "Game of Thrones"}"""))
        val ep = Titles.episode(show, json("""{"name": "Mùa Đông Cận Kề", "name_en": "Winter Is Coming", "season_number": 1, "episode_number": 1}"""))
        assertEquals("Trò Chơi Vương Quyền", ep.showTitle)
        assertEquals("Game of Thrones", ep.englishTitle)
        assertEquals("Winter Is Coming", ep.titleEn)
    }

    @Test
    fun aSearchComesInTheLanguagesOwnOrder() {
        val en = """{"page": 1, "results": [{"id": 345856, "media_type": "movie", "title": "Der Pate ist tot"},
            {"id": 238, "media_type": "movie", "title": "The Godfather", "poster_path": "/en.jpg"}]}"""
        val de = """{"page": 1, "results": [{"id": 238, "media_type": "movie", "title": "Der Pate", "poster_path": "/de.jpg"},
            {"id": 240, "media_type": "movie", "title": "Der Pate 2"}]}"""
        val (tmdb, _) = client(mapOf(("/search/multi" to "en-AU") to en, ("/search/multi" to "de-DE") to de), show = "de-DE")
        val got = tmdb.searchMulti("Der Pate")
        assertEquals(listOf("238", "240", "345856"), got.map { it["id"].str })
        assertEquals("Der Pate", got[0]["title"].str)
        assertEquals("The Godfather", got[0]["title_en"].str)
        assertEquals("/en.jpg", got[0]["poster_path"].str)
        assertEquals("Der Pate 2", got[1]["title"].str)
        assertNull(got[1]["title_en"])
    }

    @Test
    fun whenTheSecondRequestFailsTheEnglishAnswerStands() {
        val (tmdb, table) = client(mapOf(("/movie/27205" to "en-AU") to inceptionEn))
        assertEquals(json(inceptionEn), tmdb.movie(27205))
        assertEquals(2, table.asked.size)
        // and it says nothing of TMDb being out of reach
        assertNull(tmdb.trouble)
    }

    @Test
    fun answersWithoutWordingAreAskedOnce() {
        val paths = listOf("/movie/27205/videos", "/movie/27205/images", "/tv/1399/external_ids", "/find/tt1375666",
            "/watch/providers/movie", "/tv/1399/season/1/episode/1/credits")
        assertTrue(paths.none(TmdbWording::worded))
        assertTrue(listOf("/movie/27205", "/tv/1399/season/1", "/trending/all/week", "/genre/movie/list", "/person/6193",
            "/collection/10", "/search/multi").all(TmdbWording::worded))
        val (tmdb, table) = client(mapOf(("/movie/27205/videos" to "en-AU") to """{"results": [{"id": "a", "name": "Trailer", "type": "Trailer"}]}"""))
        assertEquals("Trailer", tmdb.videos(Kind.MOVIE, 27205)!!["results"].objs[0]["name"].str)
        assertEquals(1, table.asked.size)
        assertEquals(mapOf("append_to_response" to "recommendations", "page" to 2),
            TmdbWording.light(mapOf("append_to_response" to Tmdb.MOVIE_APPEND, "include_image_language" to "en,null", "page" to 2)))
        assertEquals(mapOf("append_to_response" to "recommendations"), TmdbWording.light(mapOf("append_to_response" to Tmdb.TV_APPEND)))
        assertEquals(mapOf("append_to_response" to "combined_credits"), TmdbWording.light(mapOf("append_to_response" to "combined_credits")))
        assertEquals(emptyMap<String, Any?>(), TmdbWording.light(emptyMap()))
    }

    @Test
    fun aPersonsTitlesAreWordedAndTheirPeopleAreNot() {
        val en = json("""{"id": 6193, "name": "Leonardo DiCaprio", "biography": "An American actor...",
            "combined_credits": {"cast": [{"id": 27205, "credit_id": "c1", "media_type": "movie", "title": "Inception", "character": "Cobb"}]}}""")
        val de = json("""{"id": 6193, "name": "Leonardo DiCaprio", "biography": "Ein amerikanischer Schauspieler...",
            "combined_credits": {"cast": [{"id": 27205, "credit_id": "c1", "media_type": "movie", "title": "Inception", "character": "Cobb"}]}}""")
        val vi = json("""{"id": 6193, "name": "Leonardo DiCaprio", "biography": "",
            "combined_credits": {"cast": [{"id": 27205, "credit_id": "c1", "media_type": "movie", "title": "Kẻ Cắp Giấc Mơ", "character": "Cobb"}]}}""")
        assertTrue(TmdbWording.overlay(en, de, "de-DE")["biography"].str.startsWith("Ein amerikanischer"))
        val out = TmdbWording.overlay(en, vi, "vi-VN")
        assertEquals("An American actor...", out["biography"].str)
        val cast = (out["combined_credits"] as JsonObject)["cast"].objs[0]
        assertEquals("Kẻ Cắp Giấc Mơ", cast["title"].str)
        assertEquals("Inception", cast["title_en"].str)
    }

    @Test
    fun theTenLanguagesAndOnlyThose() {
        assertEquals(WordLanguage.entries.toSet() - WordLanguage.ENGLISH, TmdbWording.SHOW.keys)
        assertEquals("de-DE", TmdbWording.codeFor(WordLanguage.GERMAN))
        assertEquals("pt-BR", TmdbWording.codeFor(WordLanguage.PORTUGUESE))
        assertEquals("zh-CN", TmdbWording.codeFor(WordLanguage.CHINESE))
        assertEquals("", TmdbWording.codeFor(WordLanguage.ENGLISH))
    }

    @Test
    fun whatIsLookedUpStaysEnglish() {
        val t = Titles.movie(TmdbWording.overlay(json(inceptionEn), json(inceptionVi), "vi-VN")).copy(imdb = "")
        // OMDb's awards are looked up by the English title (it knows no other)
        val omdb = Omdb(FakeWeb { HttpAnswer(200, "{}") }, MemoryCache(), { "k" })
        val asked = omdb.javaClass.getDeclaredMethod("ident", Title::class.java).apply { isAccessible = true }.invoke(omdb, t)
        assertTrue(asked.toString(), asked.toString().contains("t=Inception"))
        // Japanese animation is known by its genre's id, whatever the genre is called in the menus' language
        val anime = Title(Kind.TV, 1, "呪術廻戦", language = "ja", genres = listOf("アニメーション"), genreIds = listOf(16, 10759))
        assertFalse(EpisodeNames.judged(anime))
        assertTrue(EpisodeNames.judged(anime.copy(language = "en")))
    }
}
