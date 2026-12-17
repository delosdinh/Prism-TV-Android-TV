package com.prismtv.core.live

/**
 * Made-up channels and programmes for the debug build's pictures and the tests: no source, no network. Ten
 * channels have a guide, four have none (so the rail shows both views); the programmes run from an hour before
 * [now] to eight hours after it.
 */
object SampleLive {
    private val GUIDED = listOf(
        Triple("Harbour News", "News", listOf("Morning Brief" to 30, "The Week Ahead" to 60, "Harbour Tonight" to 30, "World Desk" to 60)),
        Triple("City 24", "News", listOf("City Update" to 30, "Business Hour" to 60, "Weather Watch" to 15, "Late Edition" to 45)),
        Triple("Sports One", "Sport", listOf("Matchday Live" to 120, "Goals of the Week" to 30, "Tennis: Quarter-final" to 90)),
        Triple("Sports Extra", "Sport", listOf("Cycling: Stage 9" to 150, "Motor Talk" to 30, "Fight Night" to 120)),
        Triple("Cinema Gold", "Films", listOf("The Quiet Valley" to 105, "Night Train" to 95, "Paper Kites" to 110)),
        Triple("Cinema Max", "Films", listOf("Summer of Tides" to 120, "The Glass House" to 100, "Last Light" to 90)),
        Triple("Kids Zone", "Kids", listOf("Pip and Pals" to 15, "Rocket Club" to 30, "Draw With Me" to 15, "Ocean Friends" to 30)),
        Triple("Discovery Street", "Documentary", listOf("Wild Coasts" to 60, "How Bridges Stand" to 30, "Deep Forests" to 60)),
        Triple("Music Box", "Music", listOf("Top 20 Countdown" to 60, "Acoustic Sessions" to 30, "Live at the Hall" to 90)),
        Triple("Comedy Lane", "Entertainment", listOf("Stand-up Friday" to 30, "The Flatmates" to 30, "Panel Night" to 60)),
    )
    private val UNGUIDED = listOf(
        "Radio Coast" to "Music", "Local Access" to "Entertainment", "Chess Live" to "Sport", "Travel Loop" to "Documentary",
    )

    fun channels(): List<Channel> =
        GUIDED.mapIndexed { i, (name, group, _) ->
            Channel(id = Channels.idOf("sample:$name"), name = name, url = "", tvgId = "sample.$i", group = group, number = "${101 + i}")
        } + UNGUIDED.mapIndexed { i, (name, group) ->
            Channel(
                id = Channels.idOf("sample:$name"), name = name, url = "", group = group, number = "${201 + i}",
                description = "A channel with no programme guide.",
            )
        }

    /** Each guided channel's programmes, round and round from an hour before [now] (seconds). */
    fun guide(now: Long): Guide {
        val from = LiveGrid.halfHour(now) - 3600
        val out = HashMap<String, List<Programme>>()
        GUIDED.forEachIndexed { i, (_, _, shows) ->
            val progs = ArrayList<Programme>()
            var at = from - (i % 3) * 900L
            var n = 0
            while (at < now + 8 * 3600) {
                val (title, minutes) = shows[n % shows.size]
                val line = if (i == 9 && n % shows.size == 1) "S2 E${5 + n / shows.size} · The Move" else ""
                progs += Programme(at, at + minutes * 60L, title, line)
                at += minutes * 60L
                n++
            }
            out["sample.$i"] = progs
        }
        return Guide(out)
    }
}
