package com.prismtv.core.browse

/**
 * Made-up titles for the debug build's pictures (CI has no TMDb key) and for Home before a key is added. Every name
 * and line here is invented. Pictures are `local:N` (the app's own pictures) and `sample:SHAPE/N` (drawn by the
 * app: a gradient with the title on it), never anything fetched.
 */
object SampleFeed : Feed {
    private val NAMES = listOf(
        "Northern Lights", "The Coast Road", "After Dusk", "Glass Harbour", "Low Tide", "The Long Field",
        "Paper Moons", "Signal Fire", "Saltwater", "The Orchard", "Night Ferry", "Blue Hour",
    )
    private val GENRES = listOf(
        listOf("Documentary"), listOf("Drama"), listOf("Thriller", "Mystery"), listOf("Science Fiction"),
        listOf("Drama", "Romance"), listOf("Comedy"), listOf("Animation", "Family"), listOf("Action", "Adventure"),
    )
    private const val PLOT = "A made-up title for Prism TV's own pictures. Add your TMDb key in Settings › Accounts " +
        "and Home fills with real films and shows."

    fun title(i: Int, kind: Kind = if (i % 3 == 1) Kind.TV else Kind.MOVIE): Title {
        val name = NAMES[i % NAMES.size]
        val tv = kind == Kind.TV
        return Title(
            kind = kind,
            tmdb = 900_000 + i,
            title = name,
            year = 2020 + i % 7,
            plot = PLOT,
            genres = GENRES[i % GENRES.size],
            poster = "sample:poster/$i",
            // the app's own pictures, each with the name that suits it (dusk, the coast, the aurora)
            fanart = "local:${2 - i % 3}",
            landscape = "sample:landscape/$i",
            rating = 6.4 + (i % 5) * 0.4,
            runtime = if (tv) 0 else 92 + i * 7 % 50,
            cert = listOf("PG", "M", "MA15+", "G")[i % 4],
            seasons = if (tv) 1 + i % 4 else 0,
            state = if (tv) listOf(ShowState.AIRING, ShowState.RETURNING, ShowState.ENDED)[i % 3] else null,
            tag = if (i % 4 == 0) "New Release" else "",
            subtitle = if (tv) "Season ${1 + i % 4}" else "",
        )
    }

    /** The three titles over the app's own pictures that Home shows until a key is added. */
    val spotlight: List<Title> = (0 until 3).map { title(it) }

    override suspend fun hub(id: String): HubFeed {
        // every row filled, also those that need an account: the pictures show what Home will look like
        val specs = Rows.DEFAULTS[id].orEmpty().filter { !it.hidden }
        val rows = specs.mapIndexed { r, spec ->
            val start = r * 5
            FilledRow(spec, (0 until if (spec.top10) 10 else 12).map { title(start + it) })
        }
        return HubFeed(if (id == "watch" || id == "discover") (0 until 6).map { title(it) } else (3 until 9).map { title(it) }, rows)
    }
}
