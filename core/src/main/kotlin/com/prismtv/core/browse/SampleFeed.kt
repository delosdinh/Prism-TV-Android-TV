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

    /** The second title's synopsis runs long on purpose: the Spotlight cuts it to "… MORE" (CI pictures that). */
    private const val LONG_PLOT = PLOT + " This one runs longer on purpose, so the Spotlight can show how a synopsis " +
        "that is cut ends in MORE, and how all of it opens when you press OK on it. Nothing here is a real show."

    fun title(i: Int, kind: Kind = if (i % 3 == 1) Kind.TV else Kind.MOVIE): Title {
        val name = NAMES[i % NAMES.size]
        val tv = kind == Kind.TV
        return Title(
            kind = kind,
            tmdb = 900_000 + i,
            title = name,
            year = 2020 + i % 7,
            plot = if (i == 1) LONG_PLOT else PLOT,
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

    /** Edit Home's layout (the app's settings store sets it; the defaults until then). */
    @Volatile var layoutText: () -> String = { "" }

    /** The three titles over the app's own pictures that Home shows until a key is added. */
    val spotlight: List<Title> = (0 until 3).map { title(it) }

    override suspend fun hub(id: String): HubFeed {
        // every row filled, also those that need an account: the pictures show what Home will look like
        val specs = HomeLayout.read(layoutText())[id].orEmpty().filter { !it.hidden }
        val rows = specs.mapIndexed { r, spec ->
            val start = r * 5
            val made = (if (spec.collection) sampleFolders(spec) else if (spec.isGroup && !spec.posters) groupTiles(spec) else tiles(spec.id)) ?: serverCards(spec.id, start) ?: channelCards(spec.id)
                ?: ((0 until if (spec.top10) 10 else 12).map { title(start + it) } + listOfNotNull(Rows.viewAll(spec.id).takeIf { spec.id in Rows.VIEW_ALL }))
            // Continue Watching: how far each was watched, as the line on the card and the words under it
            FilledRow(spec, if (!spec.id.startsWith("continue_")) made else made.mapIndexed { i, t ->
                val pct = 12 + (i * 23) % 80
                t.copy(progress = pct, subtitle = Titles.remainingText(t.runtime.takeIf { it > 0 } ?: 100, pct))
            })
        }
        return HubFeed(if (id == "watch" || id == "discover") (0 until 6).map { title(it) } else (3 until 9).map { title(it) }, rows)
    }

    /** Channels Watched Lately, made up: six of the made-up channels with what is on them now. */
    private fun channelCards(row: String): List<Title>? {
        if (row != Rows.LIVE_RECENT) return null
        val now = System.currentTimeMillis() / 1000
        val channels = com.prismtv.core.live.SampleLive.channels()
        return com.prismtv.core.live.LiveRows.recent(channels, com.prismtv.core.live.SampleLive.guide(now), channels.map { it.id }.take(6), now)
    }

    /**
     * A media server's row (the Servers hub), made up: films with their year, or episodes with the show's name on the
     * card and "S1 E2 · Episode 2" under it; Continue Watching, On Deck and Next Up part-watched.
     */
    private fun serverCards(row: String, start: Int): List<Title>? {
        if (row !in com.prismtv.core.servers.MediaServers.ROWS) return null
        val server = row.substringBefore('_')
        val episodes = row.endsWith("_episodes") || row.endsWith("_shows") || row.endsWith("_nextup")
        val partly = row.endsWith("_resume") || row.endsWith("_ondeck") || row.endsWith("_nextup")
        return (0 until 10).map { n ->
            val t = title(start + n, if (episodes) Kind.TV else Kind.MOVIE)
            val ep = n % 8 + 1
            t.copy(
                kind = if (episodes) Kind.EPISODE else Kind.MOVIE, tmdb = 0, showTitle = if (episodes) t.title else "",
                season = if (episodes) 1 else null, episode = if (episodes) ep else null,
                subtitle = if (episodes) "S1 E$ep · Episode $ep" else t.year.toString(),
                progress = if (partly) 15 + n * 17 % 70 else 0,
                server = ServerRef(server, "sample${start + n}", if (episodes) "Episode $ep" else ""),
            )
        }
    }

    private val FOLDERS = mapOf(
        "genres_movie" to listOf("Action", "Comedy", "Drama", "Science Fiction", "Thriller", "Animation", "Documentary", "Romance"),
        "genres_tv" to listOf("Drama", "Comedy", "Crime", "Mystery", "Reality", "Animation", "Documentary", "Kids"),
        "providers_movie" to listOf("Service One", "Service Two", "Service Three", "Service Four", "Service Five", "Service Six"),
        "providers_tv" to listOf("Service One", "Service Two", "Service Three", "Service Four", "Service Five", "Service Six"),
        "collections" to listOf("Action", "Comedy", "Sci-Fi", "Horror Night", "Family Night", "Award Winners"),
    )

    /** A row of folder tiles (genres, made-up services, collections), each over one of the made-up pictures. */
    private fun tiles(row: String): List<Title>? = FOLDERS[row]?.mapIndexed { i, name ->
        val target = when {
            row.startsWith("genres") -> "genre"
            row.startsWith("providers") -> "provider"
            else -> "collection"
        }
        val kind = if (row.endsWith("_tv")) Kind.TV else Kind.MOVIE
        Title(kind = Kind.FOLDER, title = name, subtitle = if (target == "provider") name else "",
            folder = Folder(target, kind, "${i + 1}"), landscape = "sample:landscape/${i * 5 + 2}", fanart = "local:${2 - i % 3}")
    }

    /** A made-up collection's folders ("Networks", "Studios"...), each opening a folder page with made-up tabs. */
    private fun sampleFolders(spec: RowSpec): List<Title> {
        val cid = spec.cats.firstOrNull()?.firstOrNull().orEmpty()
        return SAMPLE_FOLDERS.mapIndexed { i, name ->
            Title(kind = Kind.FOLDER, title = name, subtitle = name, landscape = if (spec.shape == Shape.POSTER) "" else "sample:landscape/${i * 5 + 3}",
                poster = "sample:poster/${i * 5 + 3}", fanart = "local:${i % 3}", folder = Folder(SourceRows.FOLDER, null, cid + SourceRows.SEP + "f$i"))
        }
    }

    /** A group of the made-up add-ons' catalogues: a wide tile for each, over one of the made-up pictures. */
    private fun groupTiles(spec: RowSpec): List<Title> = spec.cats.filter { it.size >= 4 }.mapIndexed { i, e ->
        Title(kind = Kind.FOLDER, title = e[2], plot = "Open the ${e[2]} catalogue.", landscape = "sample:landscape/${i * 5 + 4}",
            poster = "sample:poster/${i * 5 + 4}", fanart = "local:${i % 3}", folder = Folder(SourceRows.CATALOGUE, null, "sample$i"))
    }

    private val SAMPLE_FOLDERS = listOf("Networks", "Studios", "Decades", "Franchises", "Award Winners", "Hidden Gems")

    override suspend fun folderTabs(f: Folder): Pair<List<String>, String>? =
        if (f.target == SourceRows.FOLDER) listOf("Popular", "Newest", "Top Rated", "Shows", "Hidden Gems", "From an add-on") to "Sample Collection" else null

    /** Edit Home's Add a Row in the pictures: a made-up collection, and two made-up add-ons' catalogues. */
    fun rowChoices(collections: Boolean): List<RowChoice> = if (collections) {
        listOf(RowChoice("Sample Collection", "Collections", SourceRows.COLLECTIONS,
            RowSpec.addon(RowSpec.KAPTAIN, listOf(listOf("sample", "")), "Sample Collection", srcName = "Collections")))
    } else {
        val one = "https://addon-one.invalid/manifest.json"
        val two = "https://addon-two.invalid/manifest.json"
        listOf(
            RowChoice("Because You Watched", "Sample Add-on", "Nuvio", RowSpec.addon(one, listOf(listOf("movie", "byw")), "Because You Watched", live = "true", srcName = "Sample Add-on")),
            RowChoice("Trending (Movies & Shows)", "Sample Add-on", "Nuvio", RowSpec.addon(one, listOf(listOf("movie", "trend"), listOf("series", "trend")), "Trending", srcName = "Sample Add-on")),
            RowChoice("Trending (Movies)", "Sample Add-on", "Nuvio", RowSpec.addon(one, listOf(listOf("movie", "trend")), "Trending", srcName = "Sample Add-on")),
            RowChoice("Trending (Shows)", "Sample Add-on", "Nuvio", RowSpec.addon(one, listOf(listOf("series", "trend")), "Trending", srcName = "Sample Add-on")),
            RowChoice("New on Disc (Movies)", "Another Add-on", "Stremio", RowSpec.addon(two, listOf(listOf("movie", "disc")), "New on Disc", srcName = "Another Add-on")),
        )
    }

    override suspend fun search(text: String): Found {
        if (text.isBlank()) return Found.NONE
        val t = text.trim()
        val titles = (0 until 24).map { title(it) }.filter { it.title.contains(t, ignoreCase = true) }.distinctBy { it.title }
        val people = PEOPLE.mapIndexed { n, name ->
            Title(kind = Kind.PERSON, tmdb = 800_000 + n, title = name, role = "Acting", fanart = "local:${n % 3}", known = "${NAMES[n]} · ${NAMES[n + 3]}")
        }.filter { it.title.contains(t, ignoreCase = true) }
        return Found(titles.filter { it.kind == Kind.MOVIE }, titles.filter { it.kind == Kind.TV }, people)
    }

    override suspend fun folder(f: Folder, page: Int, sort: String?): List<Title> =
        if (page > 3) emptyList() else (0 until 20).map { title((page - 1) * 20 + it + (if (sort == null) 0 else if (sort == "top") 7 else 13)) }

    override suspend fun person(p: Title): PersonPage =
        PersonPage(p.title, "Acting  ·  Born 1984", (0 until 14).map { title(it * 3, Kind.MOVIE) }, (0 until 6).map { title(it * 3 + 1, Kind.TV) })

    private val PEOPLE = listOf("Ada North", "Sam Reyes", "June Park", "Theo Hale", "Mira Stone", "Oli Grant", "Bea Lowe", "Kit Moran")

    /** Made-up trailers and extras (CI's pictures). */
    fun extras(t: Title): List<com.prismtv.core.play.Extra> = listOf(
        com.prismtv.core.play.Extras.Kind.TRAILER to "Official Trailer", com.prismtv.core.play.Extras.Kind.TEASER to "First Look",
        com.prismtv.core.play.Extras.Kind.FEATURETTE to "The Making of a World", com.prismtv.core.play.Extras.Kind.BEHIND to "On Set With the Cast",
        com.prismtv.core.play.Extras.Kind.CLIP to "The Long Way Home",
    ).mapIndexed { i, (kind, name) ->
        com.prismtv.core.play.Extra("vi10000$i", youtube = false, kind, name, 74 + i * 41, title(t.tmdb - 900_000 + i).let { it.landscape.ifEmpty { it.fanart } })
    }

    override suspend fun details(t: Title): Title {
        val i = t.tmdb - 900_000
        val tv = t.kind == Kind.TV
        return t.copy(
            tagline = "A made-up title.",
            cast = PEOPLE.mapIndexed { n, name -> Credit(800_000 + n, name, "Role ${n + 1}", "") },
            crew = listOf(Credit(810_000, "Lee Ward", if (tv) "Creator" else "Director", "")),
            directors = if (tv) emptyList() else listOf("Lee Ward"),
            facts = listOf("Released" to "${t.year ?: 2026}", "Language" to "English", "Studio" to "Sample Pictures"),
            // the second season has a name of its own, as many shows' do (the side bar's three-line pills for CI)
            seasonList = if (tv) (1..maxOf(1, t.seasons)).map { SeasonInfo(it, if (it == 2) "The Long Way Home" else "Season $it", 8, "", "") } else emptyList(),
            recommendations = (1..10).map { title(i + it * 3) },
        )
    }

    override suspend fun cast(t: Title, season: Int?, episode: Int?): Cast {
        val guests = if (episode == null) emptyList() else listOf("Ada Quill", "Tom Farrow").mapIndexed { n, name -> Credit(820_000 + n, name, "Guest ${n + 1}", "") }
        return Cast(details(t).cast + guests + details(t).crew, guests.map { it.id }.toSet())
    }

    /** Made-up titles stopped part-way (the player's side panel in CI's pictures). */
    fun going(): List<Title> = (3..8).map { i ->
        val t = title(i)
        val shown = t.copy(progress = 18 + i * 9, runtime = 96 + i)
        if (i % 2 == 0) shown else shown.copy(kind = Kind.EPISODE, title = "Episode $i", showTitle = t.title, season = 1 + i % 3, episode = i, runtime = 44)
    }

    override suspend fun episodes(show: Title, season: Int): List<Title> = (1..8).map { e ->
        Title(
            kind = Kind.EPISODE, tmdb = show.tmdb, title = "Episode $e", showTitle = show.title, season = season, episode = e,
            plot = "A made-up episode.", still = "sample:landscape/${show.tmdb - 900_000 + e}", landscape = "sample:landscape/${show.tmdb - 900_000 + e}",
            runtime = 42 + e % 3 * 5, airDate = "2025-0${1 + e % 9}-1$e",
        )
    }
}
