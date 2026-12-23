package com.prismtv.core.live

import java.time.LocalDate
import java.time.ZoneId

/**
 * Made-up games for the debug build's pictures and the tests: no network, made-up teams and leagues, no badges.
 * Today has games of every state; the other days a few to come or played.
 */
object SampleSport {
    private val TEAMS = listOf(
        "Harbour City" to "HAR", "Northvale" to "NOR", "Kestrel Bay" to "KES", "Ironbridge" to "IRO",
        "Westmoor" to "WES", "Redcliff Rovers" to "RED", "Port Ellis" to "POR", "Ashford Lions" to "ASH",
        "Lakeside" to "LAK", "Granite Peak" to "GRA", "Silver Coast" to "SIL", "Eastgate" to "EAS",
    )

    // (league, home, away, hour, minute, state, home score, away score, detail)
    private val TODAY = listOf(
        listOf("Coastal League", 0, 1, 19, 0, "in", "2", "1", "63'"),
        listOf("Pro Basketball", 2, 3, 19, 30, "in", "48", "45", "Q2 4:12"),
        listOf("Coastal League", 4, 5, 21, 0, "pre", "", "", ""),
        listOf("City Cup", 6, 7, 22, 15, "pre", "", "", ""),
        listOf("Pro Basketball", 8, 9, 23, 0, "pre", "", "", ""),
        listOf("Coastal League", 10, 11, 13, 0, "post", "0", "0", "FT"),
        listOf("City Cup", 1, 4, 15, 30, "post", "3", "2", "FT"),
    )

    fun games(day: LocalDate, zone: ZoneId, today: LocalDate): List<Game> {
        val rows = when {
            day == today -> TODAY
            day.isBefore(today) -> TODAY.filter { it[5] == "post" }
            else -> TODAY.filter { it[5] == "pre" }
        }
        return Sport.sorted(rows.mapIndexed { i, r ->
            val (home, away) = TEAMS[r[1] as Int] to TEAMS[r[2] as Int]
            val start = day.atTime(r[3] as Int, r[4] as Int).atZone(zone).toEpochSecond()
            Game(
                id = "sample-${day.toEpochDay()}-$i", league = r[0] as String, start = start, state = r[5] as String,
                home = Side(home.first, home.second, score = r[6] as String), away = Side(away.first, away.second, score = r[7] as String),
                completed = r[5] == "post", detail = r[8] as String,
            )
        })
    }
}
