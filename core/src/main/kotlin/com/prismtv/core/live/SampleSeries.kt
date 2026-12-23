package com.prismtv.core.live

/** Made-up series for the debug build's pictures and the tests: one made-up add-on, no network, no pictures. */
object SampleSeries {
    private const val ADDON = "sample:drama"

    fun categories(): List<SeriesCategory> = listOf(
        SeriesCategory("New series", ADDON, "Drama Box", "series", "new"),
        SeriesCategory("Romance", ADDON, "Drama Box", "series", "romance"),
        SeriesCategory("Thrillers", ADDON, "Drama Box", "series", "thriller"),
    )

    private val SHOWS = listOf(
        Triple("Moon River", "2025", "Two neighbours on a quiet river find their families tied together."),
        Triple("The Lantern House", "2024", "A family inn keeps one secret for each of its guests."),
        Triple("Glass Harbour", "2025", "A detective returns to the port town she left as a child."),
        Triple("Winter Letters", "2023", "Letters from forty years ago arrive one winter morning."),
        Triple("Northbound", "2024", "A night train, six strangers and a missing ticket."),
        Triple("Paper Cranes", "2025", "Three friends make a promise on the last day of school."),
    )

    fun shows(cat: SeriesCategory): List<SeriesShow> {
        val skip = categories().indexOfFirst { it.cat == cat.cat }.coerceAtLeast(0)
        return (SHOWS.drop(skip) + SHOWS.take(skip)).mapIndexed { i, (name, year, plot) ->
            SeriesShow(
                id = "sample:${cat.cat}:$i", name = name, year = year, genres = listOf(if (i % 2 == 0) "Drama" else "Romance"),
                description = plot, addon = ADDON,
            )
        }
    }

    fun episodes(show: SeriesShow): SeriesEpisodes = SeriesEpisodes(
        (1..2).flatMap { s ->
            (1..(if (s == 1) 8 else 4)).map { e ->
                SeriesEpisode("${show.id}:$s:$e", "Episode $e", s, e, released = "202${3 + s}-0$s-${10 + e}", plot = "${show.name}, season $s.")
            }
        },
        description = show.description,
    )
}
