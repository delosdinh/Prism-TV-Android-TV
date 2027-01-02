package com.prismtv.core.browse

import com.prismtv.core.net.arr
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** TMDb's answers made into [Title]s (the add-on's items.py, ported line by line; its tests came along too). */
object Titles {
    /** The countries an age rating is read from, in order. */
    val CERT_COUNTRIES = listOf("AU", "US", "GB")

    fun year(date: String): Int? = date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }?.toInt()

    fun day(text: String?): LocalDate? = try {
        text?.take(10)?.takeIf { it.length == 10 }?.let(LocalDate::parse)
    } catch (e: Exception) {
        null
    }

    /** The best logo in English (else without language): votes, then width. */
    fun logo(images: JsonObject?): String {
        val logos = images?.get("logos").objs.filter { val l = it["iso_639_1"].str; l == "en" || l.isEmpty() }
        val best = logos.sortedWith(
            compareByDescending<JsonObject> { it["iso_639_1"].str == "en" }
                .thenByDescending { it["vote_average"].double ?: 0.0 }
                .thenByDescending { it["width"].int ?: 0 },
        ).firstOrNull() ?: return ""
        return TmdbImages.url(best["file_path"].str, "w780")
    }

    /** The best poster without lettering, for a Top 10 card (it carries the logo itself). */
    fun cleanPoster(images: JsonObject?): String {
        val best = images?.get("posters").objs.filter { it["iso_639_1"].str.isEmpty() && it["file_path"].str.isNotEmpty() }
            .sortedWith(compareByDescending<JsonObject> { it["vote_average"].double ?: 0.0 }.thenByDescending { it["width"].int ?: 0 })
            .firstOrNull() ?: return ""
        return TmdbImages.url(best["file_path"].str, "w500")
    }

    fun bestPoster(images: JsonObject?): String = images?.get("posters").objs.filter { it["file_path"].str.isNotEmpty() }
        .sortedWith(
            compareByDescending<JsonObject> { it["iso_639_1"].str == "en" }
                .thenByDescending { it["vote_average"].double ?: 0.0 }.thenByDescending { it["width"].int ?: 0 },
        ).firstOrNull()?.get("file_path").str

    fun bestBackdrop(images: JsonObject?): String = images?.get("backdrops").objs.filter { it["file_path"].str.isNotEmpty() }
        .sortedWith(
            compareByDescending<JsonObject> { it["iso_639_1"].str.isEmpty() }
                .thenByDescending { it["vote_average"].double ?: 0.0 }.thenByDescending { it["width"].int ?: 0 },
        ).firstOrNull()?.get("file_path").str

    fun certMovie(details: JsonObject): String {
        val byCountry = details["release_dates"].obj?.get("results").objs.associate { it["iso_3166_1"].str to it["release_dates"].objs }
        for (c in CERT_COUNTRIES) byCountry[c]?.firstOrNull { it["certification"].str.isNotEmpty() }?.let { return it["certification"].str }
        return ""
    }

    fun certTv(details: JsonObject): String {
        val byCountry = details["content_ratings"].obj?.get("results").objs.associate { it["iso_3166_1"].str to it["rating"].str }
        for (c in CERT_COUNTRIES) byCountry[c]?.takeIf { it.isNotEmpty() }?.let { return it }
        return ""
    }

    fun runtimeText(minutes: Int): String {
        if (minutes <= 0) return ""
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun remainingText(minutes: Int, percent: Int): String {
        if (minutes <= 0 || percent <= 0) return ""
        val left = Math.round(minutes * (100 - percent) / 100.0).toInt()
        return if (left >= 60) "${left / 60}h ${left % 60}m left" else "${maxOf(left, 1)} min left"
    }

    fun metaLine(t: Title): String {
        // a person's: what they are best known for (the add-on's "Known for ...")
        if (t.kind == Kind.PERSON) return if (t.known.isNotEmpty()) "Known for ${t.known}" else ""
        val parts = mutableListOf<String>()
        if (t.kind == Kind.EPISODE) {
            if (t.airDate.length >= 4) parts += t.airDate.take(4)
        } else if (t.year != null) {
            parts += t.year.toString()
        }
        if (t.genres.isNotEmpty()) parts += t.genres.take(2).joinToString(" / ")
        if (t.kind != Kind.TV && t.runtime > 0) parts += runtimeText(t.runtime)
        if (t.cert.isNotEmpty()) parts += t.cert
        if (t.rating > 0) parts += "★ %.1f".format(java.util.Locale.ROOT, t.rating)
        if (t.kind == Kind.TV && t.seasons > 0) parts += "${t.seasons} Season${if (t.seasons == 1) "" else "s"}"
        return parts.joinToString(" · ")
    }

    /** Airing / Returning / Ended / Cancelled / In Production / Upcoming, from a show's details. */
    fun showState(data: JsonObject, today: LocalDate = LocalDate.now()): ShowState? {
        val status = data["status"].str
        fun near(ep: JsonObject?, days: Long): Boolean {
            val d = day(ep?.get("air_date").str) ?: return false
            return Math.abs(ChronoUnit.DAYS.between(today, d)) <= days
        }
        if ((status == "Returning Series" || status == "In Production") &&
            (near(data["next_episode_to_air"].obj, 8) || near(data["last_episode_to_air"].obj, 8))
        ) return ShowState.AIRING
        return when (status) {
            "Returning Series" -> ShowState.RETURNING
            "Ended" -> ShowState.ENDED
            "Canceled" -> ShowState.CANCELLED
            "In Production" -> ShowState.IN_PRODUCTION
            "Planned" -> ShowState.UPCOMING
            "Pilot" -> ShowState.PILOT
            else -> null
        }
    }

    /** A streaming service's own shows, by TMDb network id. */
    val ORIGINALS = mapOf(213 to "Netflix", 2552 to "Apple TV+", 1024 to "Prime Video", 2739 to "Disney+", 3186 to "Max",
        49 to "HBO", 453 to "Hulu", 4330 to "Paramount+", 3353 to "Peacock")

    /**
     * (the add-on's 0.99.116; Trung, 14 Dec 2026: "for shows airing soon can you put like a counter in the card or
     * somewhere like airs in within x within 7 days. Also airing on 1/12/2026 on the tag place ... Same thing for movies
     * releases soon") A title still to come says when, in its tag's place: within [SOON_DAYS] the days left ("Airs in 3
     * days", "Airs tomorrow", "Airs today"; a film "Out in 3 days" ...) in blue, further off the day as he wrote it
     * ("Airs 1/12/2026") in Coming Soon's grey. A show's day is its next episode's, or (not out yet) its first; a film's
     * its release; an episode card's its own. Worked out as the tag is drawn, so it is right on the day.
     */
    const val SOON_DAYS = 7
    private val SOON_KEEPS = setOf("New Season", "Season Finale", "Series Finale")

    /** A show's next episode's day from its details ("YYYY-MM-DD"), or "". */
    fun nextAir(data: JsonObject): String = data["next_episode_to_air"].obj?.get("air_date").str.take(10)

    /** The day [t] is still to come on, or null. */
    fun whenNext(t: Title, today: LocalDate = LocalDate.now()): LocalDate? {
        val days = when (t.kind) {
            Kind.MOVIE -> listOf(t.premiered)
            Kind.TV -> listOf(t.nextAir, t.premiered)
            Kind.EPISODE -> listOf(t.airDate)
            else -> return null
        }
        return days.firstNotNullOfOrNull { text -> day(text)?.takeIf { !it.isBefore(today) } }
    }

    /** "Airs in 3 days" / "Out tomorrow" / "Airs 1/12/2026" for a title still to come, else "". */
    fun soonTag(t: Title, today: LocalDate = LocalDate.now()): String {
        val day = whenNext(t, today) ?: return ""
        val verb = if (t.kind == Kind.MOVIE) "Out" else "Airs"
        val ahead = ChronoUnit.DAYS.between(today, day)
        return when {
            ahead == 0L -> "$verb today"
            ahead == 1L -> "$verb tomorrow"
            ahead <= SOON_DAYS -> "$verb in $ahead days"
            else -> "$verb ${day.dayOfMonth}/${day.monthValue}/${day.year}"
        }
    }

    /** The tag a title shows: the news of the last weeks (a finale, New Season) kept, else its day when still to come. */
    fun shownTag(t: Title, today: LocalDate = LocalDate.now()): String {
        if (t.tag in SOON_KEEPS) return t.tag
        return soonTag(t, today).ifEmpty { t.tag }
    }

    private fun soon(tag: String): Boolean = tag.endsWith(" today") || tag.endsWith(" tomorrow") || tag.endsWith(" days")

    /** A tag's pill colour and its words' colour (blue: Apple's current dark blue, 0091FF). */
    fun tagPill(tag: String): Pair<Long, Long> = when {
        tag.endsWith(" Winner") || tag.endsWith(" Nominee") -> 0xFFFFD60A to 0xFF1C1C1E
        tag.startsWith("Airs ") || tag.startsWith("Out ") -> (if (soon(tag)) 0xFF0091FF else 0xFF8E8E93) to 0xFFFFFFFF
        tag == "Coming Soon" -> 0xFF8E8E93 to 0xFFFFFFFF
        tag in setOf("New Release", "New Season", "New Episode") -> 0xFF0091FF to 0xFFFFFFFF
        tag in setOf("Season Finale", "Series Finale") -> 0xFFBF5AF2 to 0xFFFFFFFF
        else -> 0xFF48484A to 0xFFFFFFFF
    }

    /**
     * The title's tag, or "": a film from its release date; a show from its details ([data]). The most telling
     * first: Coming Soon, the finales, New Season, New Episode, New Release, then a streamer's Original.
     */
    fun eventTag(t: Title, data: JsonObject? = null, today: LocalDate = LocalDate.now()): String {
        if (t.kind == Kind.MOVIE) {
            val d = day(t.premiered) ?: return ""
            return when {
                d.isAfter(today) -> "Coming Soon"
                ChronoUnit.DAYS.between(d, today) <= 45 -> "New Release"
                else -> ""
            }
        }
        if (t.kind != Kind.TV || data == null) return ""
        val first = day(data["first_air_date"].str)
        if (first != null && first.isAfter(today)) return "Coming Soon"
        val last = data["last_episode_to_air"].obj
        val aired = day(last?.get("air_date").str)
        val ago = if (aired != null) ChronoUnit.DAYS.between(aired, today) else 9999
        val status = data["status"].str
        if (ago in 0..21 && (status == "Ended" || status == "Canceled")) return "Series Finale"
        if (ago in 0..14 && last?.get("episode_type").str == "finale") return "Season Finale"
        val season = last?.get("season_number").int ?: 0
        if (season > 1 && ago in 0..21) {
            val start = data["seasons"].objs.firstOrNull { it["season_number"].int == season }?.let { day(it["air_date"].str) }
            if (start != null && ChronoUnit.DAYS.between(start, today) in 0..21) return "New Season"
        }
        if (ago in 0..7) return "New Episode"
        for (n in data["networks"].objs) ORIGINALS[n["id"].int]?.let { return "$it Original" }
        return ""
    }

    private val CREW_JOBS = listOf("Director", "Creator", "Showrunner", "Screenplay", "Writer", "Novel", "Story", "Producer",
        "Executive Producer", "Original Music Composer", "Director of Photography")

    /**
     * A person's second line is the part they play (a name: drawn as it is) or their job or field: only these go into
     * the menus' language (the Kodi add-on's ROLE_WORDS, 0.99.162). A part called "Light" or "Music" must not come out
     * as the table's word for it.
     */
    private val ROLE_WORDS = (CREW_JOBS + listOf("Acting", "Directing", "Writing", "Production", "Sound", "Camera", "Editing",
        "Art", "Crew", "Visual Effects", "Costume & Make-Up", "Lighting")).toSet()

    /** [role] is a job or a field (worded), not the name of a part someone plays (drawn as it is). */
    fun isJob(role: String): Boolean = role in ROLE_WORDS

    /** Key crew for the Cast & Crew row: creators and directors, writers, producers, composer, cinematographer. */
    fun crewPeople(credits: JsonObject?, createdBy: List<JsonObject> = emptyList(), limit: Int = 8): List<Credit> {
        val out = mutableListOf<Credit>()
        val seen = mutableSetOf<Int>()
        for (c in createdBy) {
            val id = c["id"].int ?: continue
            if (seen.add(id)) out += Credit(id, c["name"].str, "Creator", TmdbImages.url(c["profile_path"].str, "w185"))
        }
        val crew = credits?.get("crew").objs
        fun jobsOf(c: JsonObject): List<String> = c["jobs"].objs.map { it["job"].str }.ifEmpty { listOf(c["job"].str) }
        for (job in CREW_JOBS) for (c in crew) {
            val id = c["id"].int ?: continue
            if (job in jobsOf(c) && seen.add(id)) {
                out += Credit(id, c["name"].str, job, TmdbImages.url(c["profile_path"].str, "w185"))
                if (out.size >= limit) return out
            }
        }
        return out
    }

    fun people(credits: JsonObject?, limit: Int = 20, part: String = "cast"): List<Credit> = credits?.get(part).objs.take(limit).mapNotNull { p ->
        val id = p["id"].int ?: return@mapNotNull null
        val role = p["character"].str.ifEmpty { p["roles"].objs.firstOrNull()?.get("character").str }
        Credit(id, p["name"].str, role, TmdbImages.url(p["profile_path"].str, "w185"))
    }

    private fun crewNames(credits: JsonObject?, jobs: Set<String>): List<String> {
        val names = mutableListOf<String>()
        for (p in credits?.get("crew").objs) {
            val job = p["job"].str.ifEmpty { p["jobs"].objs.firstOrNull()?.get("job").str }
            val name = p["name"].str
            if (job in jobs && name !in names) names += name
        }
        return names
    }

    private fun count(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

    fun money(value: Double): String = when {
        value <= 0 -> ""
        value >= 1e9 -> "$%.2fB".format(java.util.Locale.ROOT, value / 1e9)
        value >= 1e6 -> "$%.1fM".format(java.util.Locale.ROOT, value / 1e6)
        else -> "$" + "%,d".format(java.util.Locale.ROOT, value.toLong())
    }

    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September",
        "October", "November", "December")

    /** '1984-09-30' -> '30 Sep 1984' (the Apple TV app's episode dates). */
    fun shortDate(value: String): String = day(value)?.let { "${it.dayOfMonth} ${MONTHS[it.monthValue - 1].take(3)} ${it.year}" } ?: value

    fun longDate(value: String): String = day(value)?.let { "${it.dayOfMonth} ${MONTHS[it.monthValue - 1]} ${it.year}" } ?: value

    /** The title page's crew line: a film's director, a show's creators (a show's directors are its creators, as Kodi's). */
    fun crewLine(t: Title): String {
        if (t.directors.isNotEmpty()) return (if (t.kind == Kind.TV) "Created by " else "Directed by ") + t.directors.take(2).joinToString(", ")
        val made = t.crew.filter { it.role == "Creator" }.map { it.name }
        return if (made.isNotEmpty()) "Created by " + made.take(2).joinToString(", ") else ""
    }

    /** '42 min · 30 Sep 1984 · M' under an episode card. */
    fun episodeLine(t: Title): String = listOf(if (t.runtime > 0) "${t.runtime} min" else "", shortDate(t.airDate), t.cert)
        .filter { it.isNotEmpty() }.joinToString(" · ")

    private fun language(data: JsonObject): String {
        val code = data["original_language"].str
        val lang = data["spoken_languages"].objs.firstOrNull { it["iso_639_1"].str == code }
        return lang?.let { it["english_name"].str.ifEmpty { it["name"].str } }?.ifEmpty { null } ?: code.uppercase()
    }

    /** The title page's Information section. */
    fun facts(data: JsonObject, kind: Kind): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        if (kind == Kind.MOVIE) {
            out += "Released" to longDate(data["release_date"].str)
            out += "Run Time" to runtimeText(data["runtime"].int ?: 0)
            out += "Budget" to money(data["budget"].double ?: 0.0)
            out += "Box Office" to money(data["revenue"].double ?: 0.0)
            out += "Status" to data["status"].str
            out += "Studio" to data["production_companies"].objs.take(2).joinToString(", ") { it["name"].str }
        } else {
            val seasons = data["number_of_seasons"].int ?: 0
            val episodes = data["number_of_episodes"].int ?: 0
            out += "First Aired" to longDate(data["first_air_date"].str)
            out += "Last Aired" to longDate(data["last_air_date"].str)
            out += "Status" to data["status"].str
            out += "Seasons" to (if (seasons > 0) "${count(seasons, "season")} · ${count(episodes, "episode")}" else "")
            out += "Network" to data["networks"].objs.take(2).joinToString(", ") { it["name"].str }
            out += "Type" to data["type"].str
        }
        out += "Original Language" to language(data)
        out += "Country" to data["production_countries"].objs.take(2).joinToString(", ") { it["name"].str.ifEmpty { it["iso_3166_1"].str } }
        return out.filter { it.second.isNotEmpty() }
    }

    private fun genreIdsOf(data: JsonObject): List<Int> =
        data["genres"].objs.mapNotNull { it["id"].int }.ifEmpty { data["genre_ids"].arr.mapNotNull { it.int } }

    private fun genresOf(data: JsonObject, genreMap: Map<Int, String>?): List<String> =
        data["genres"].objs.map { it["name"].str }.ifEmpty { data["genre_ids"].arr.mapNotNull { id -> id.int?.let { genreMap?.get(it) } } }

    private fun round1(d: Double) = Math.round(d * 10) / 10.0

    /** A film from a list result or its full details. */
    fun movie(data: JsonObject, genreMap: Map<Int, String>? = null, backdrop: String = "w1280"): Title {
        val credits = data["credits"].obj
        val base = Title(
            kind = Kind.MOVIE, tmdb = data["id"].int ?: 0, title = data["title"].str.ifEmpty { data["name"].str },
            titleEn = data["title_en"].str.ifEmpty { data["name_en"].str },
            year = year(data["release_date"].str), premiered = data["release_date"].str, plot = data["overview"].str,
            genres = genresOf(data, genreMap), genreIds = genreIdsOf(data),
            poster = TmdbImages.url(data["poster_path"].str, "w500"),
            fanart = TmdbImages.url(data["backdrop_path"].str, backdrop),
            landscape = TmdbImages.url(data["backdrop_path"].str, "w780"),
            rating = round1(data["vote_average"].double ?: 0.0), votes = data["vote_count"].int ?: 0,
            runtime = data["runtime"].int ?: 0,
            imdb = data["external_ids"].obj?.get("imdb_id").str.ifEmpty { data["imdb_id"].str },
            logo = logo(data["images"].obj), cert = certMovie(data),
            studios = data["production_companies"].objs.map { it["name"].str }.take(2),
            tagline = data["tagline"].str.trim(), language = data["original_language"].str,
        )
        if (credits == null) return base
        return base.copy(
            cast = people(credits), crew = crewPeople(credits), facts = facts(data, Kind.MOVIE),
            directors = crewNames(credits, setOf("Director")),
            recommendations = data["recommendations"].obj?.get("results").objs.map { movie(it, genreMap) }
                .filter { it.landscape.isNotEmpty() || it.poster.isNotEmpty() }.take(20),
        )
    }

    /** A show from a list result or its full details. */
    fun show(data: JsonObject, genreMap: Map<Int, String>? = null, backdrop: String = "w1280", today: LocalDate = LocalDate.now()): Title {
        val ids = data["external_ids"].obj
        val base = Title(
            kind = Kind.TV, tmdb = data["id"].int ?: 0, title = data["name"].str.ifEmpty { data["title"].str },
            titleEn = data["name_en"].str.ifEmpty { data["title_en"].str },
            year = year(data["first_air_date"].str), premiered = data["first_air_date"].str, plot = data["overview"].str,
            genres = genresOf(data, genreMap), genreIds = genreIdsOf(data),
            poster = TmdbImages.url(data["poster_path"].str, "w500"),
            fanart = TmdbImages.url(data["backdrop_path"].str, backdrop),
            landscape = TmdbImages.url(data["backdrop_path"].str, "w780"),
            rating = round1(data["vote_average"].double ?: 0.0), votes = data["vote_count"].int ?: 0,
            seasons = data["number_of_seasons"].int ?: 0, status = data["status"].str, state = showState(data, today),
            imdb = ids?.get("imdb_id").str, tvdb = ids?.get("tvdb_id").str,
            logo = logo(data["images"].obj), cert = certTv(data),
            studios = data["networks"].objs.map { it["name"].str }.take(2),
            runtime = data["episode_run_time"].arr.firstOrNull()?.int ?: 0,
            tagline = data["tagline"].str.trim(), language = data["original_language"].str,
            nextAir = nextAir(data),
            seasonList = data["seasons"].objs.filter { (it["season_number"].int ?: 0) > 0 }.map {
                SeasonInfo(it["season_number"].int ?: 0, it["name"].str, it["episode_count"].int ?: 0, it["air_date"].str,
                    TmdbImages.url(it["poster_path"].str, "w342"))
            },
        )
        val credits = data["aggregate_credits"].obj ?: data["credits"].obj ?: return base
        val created = data["created_by"].objs
        return base.copy(
            cast = people(credits), crew = crewPeople(credits, created), facts = facts(data, Kind.TV),
            directors = created.map { it["name"].str },
            recommendations = data["recommendations"].obj?.get("results").objs.map { show(it, genreMap, today = today) }
                .filter { it.landscape.isNotEmpty() || it.poster.isNotEmpty() }.take(20),
        )
    }

    /** One episode, carrying its show's artwork for the backdrop and logo. */
    fun episode(show: Title, ep: JsonObject): Title {
        val still = TmdbImages.url(ep["still_path"].str, "w780")
        return Title(
            kind = Kind.EPISODE, tmdb = show.tmdb, showTitle = show.title, title = ep["name"].str,
            showTitleEn = show.titleEn, titleEn = ep["name_en"].str,
            season = ep["season_number"].int, episode = ep["episode_number"].int,
            plot = ep["overview"].str.ifEmpty { show.plot }, airDate = ep["air_date"].str, still = still,
            runtime = ep["runtime"].int ?: show.runtime, rating = round1(ep["vote_average"].double ?: 0.0),
            poster = show.poster, fanart = show.fanart, landscape = still.ifEmpty { show.landscape },
            logo = show.logo, imdb = show.imdb, genres = show.genres, genreIds = show.genreIds, cert = show.cert,
            year = year(ep["air_date"].str),
        )
    }

    /** 'Season 1: Murder House' when a season has its own name. */
    fun seasonTitle(number: Int, name: String): String {
        val generic = "Season $number"
        return if (name.isNotEmpty() && name != generic && !name.lowercase().startsWith("season ")) "$generic: $name" else generic
    }

    /** A person card (search results): with the backdrop of what they are best known for. */
    fun person(p: JsonObject, role: String = ""): Title {
        val titles = p["known_for"].objs
        val shot = titles.firstOrNull { it["backdrop_path"].str.isNotEmpty() }?.get("backdrop_path").str
        val names = titles.map { it["title"].str.ifEmpty { it["name"].str } }.filter { it.isNotEmpty() }
        return Title(
            kind = Kind.PERSON, tmdb = p["id"].int ?: 0, title = p["name"].str,
            role = role.ifEmpty { p["known_for_department"].str },
            poster = TmdbImages.url(p["profile_path"].str, "w185"), fanart = if (shot.isNotEmpty()) TmdbImages.url(shot, "w1280") else "",
            known = names.take(3).joinToString(" · "),
        )
    }

    /** True when a title has a picture a card can show. */
    fun pictured(t: Title) = t.poster.isNotEmpty() || t.fanart.isNotEmpty()
}
