package com.prismtv.core.sync

import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.SampleFeed

/** Made-up viewing stats for the debug build's pictures (CI has no account). Every name and number is invented. */
object SampleStats {
    fun stats(): ViewingStats {
        val shows = (0 until 6).map { SampleFeed.title(it * 3 + 1, Kind.TV) }
        val films = (0 until 6).map { SampleFeed.title(it * 3, Kind.MOVIE) }
        return ViewingStats(
            source = "trakt",
            movies = 214,
            episodes = 1386,
            shows = 87,
            hours = 1342,
            byHour = listOf(14, 6, 2, 1, 0, 0, 1, 4, 9, 12, 15, 18, 22, 25, 28, 30, 34, 48, 76, 120, 168, 190, 142, 61),
            byDay = listOf(162, 171, 188, 205, 254, 331, 289),
            busiestDay = 5,
            genres = listOf(StatCount("Drama", 640), StatCount("Mystery", 402), StatCount("Comedy", 318), StatCount("Science Fiction", 251), StatCount("Documentary", 120)),
            topShows = shows.mapIndexed { i, t -> StatTitle(t.title, t.poster, listOf(96, 74, 61, 52, 40, 33)[i]) },
            recentFilms = films.map { StatTitle(it.title, it.poster, year = it.year.toString(), whenText = "12 Dec 2026") },
            months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
                .zip(listOf(98, 112, 140, 121, 87, 102, 133, 160, 128, 149, 171, 94)) { m, c -> StatCount(m, c) },
            streak = 23,
            last30 = 142,
            thisMonth = 94,
            filmGenres = listOf(StatCount("Thriller", 58), StatCount("Drama", 51), StatCount("Science Fiction", 37), StatCount("Comedy", 29), StatCount("Animation", 18)),
            showGenres = listOf(StatCount("Drama", 589), StatCount("Mystery", 377), StatCount("Comedy", 290), StatCount("Crime", 214), StatCount("Documentary", 98)),
            decades = listOf(StatCount("2020s", 902), StatCount("2010s", 488), StatCount("2000s", 131), StatCount("1990s", 52), StatCount("1980s", 19), StatCount("1970s", 7), StatCount("1960s", 3)),
            networks = listOf(StatCount("Harbour TV", 412), StatCount("Northlight", 296), StatCount("Coastline+", 188), StatCount("Signal One", 121), StatCount("Orchard Studios", 77)),
            actors = listOf("Ada Marlow", "Rafe Okonkwo", "Lena Voss", "Teo Ashby", "Mira Castell", "Jonah Reyes")
                .zip(listOf(14, 11, 9, 8, 7, 6)) { name, c -> StatPerson(name, c) },
            makers = listOf("Iris Calloway", "Ben Hartigan", "Noor Valente", "Sam Ferreira").zip(listOf(6, 5, 4, 3)) { name, c -> StatPerson(name, c) },
            progress = shows.take(5).mapIndexed { i, t -> StatTitle(t.title, t.poster, listOf(18, 9, 30, 4, 12)[i], listOf(24, 20, 62, 16, 40)[i], listOf(75, 45, 48, 25, 30)[i]) },
            finished = 31,
            completion = 64,
            perDay = 2.4,
            busiestDate = "26 Dec 2025" to 17,
            first = "03 Feb 2019",
            daysWatched = 55.9,
            filmRuntime = 118,
            filmRating = 7.3,
            oldestFilm = 1962 to films[2].title,
            longestFilm = 201 to films[4].title,
        )
    }
}
