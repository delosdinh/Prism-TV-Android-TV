package com.prismtv.core.music

import java.time.LocalDate

/**
 * Listen Now's own rows from what you like (Trung, 21 Dec 2026: "For You, similar artists and new releases"):
 * - your artists: those you follow most, then the artists of your liked songs and albums, your playlists and what you
 *   played lately ([seeds]);
 * - For You: their radios taken in turns, songs you already like left out ([mix]);
 * - New from Your Artists: what they released in the last four months, newest first ([fresh]);
 * - Artists Like Yours: the catalogue's related artists, those several of yours share first ([likeYours]).
 * The catalogue (Deezer) is asked by [MusicHub.yourRows]; these are the rules, kept apart so they can be tested.
 */
object ForYou {
    /** An artist of yours: the name, and the catalogue's id when it is known ("dz:…", else empty). */
    data class Seed(val name: String, val id: String = "")

    /** How many of your artists are asked about. */
    const val SEEDS = 8

    /** New from Your Artists: released this many days ago or less. */
    const val NEW_DAYS = 120L

    /** For You: at most this many songs by one artist. */
    const val PER_ARTIST = 3

    private fun firstArtist(name: String) = name.split(',')[0].trim()

    private fun catalogId(id: String) = id.takeIf { it.startsWith("dz:") && it.length > 3 }.orEmpty()

    /**
     * Your artists, the most yours first: one you follow counts 5, a liked song's or album's artist 2 each time, a
     * playlist's song 0.5, and what you played lately 1 (a little less the longer ago). Only their first names
     * ("A, B" is A's song), each artist once.
     */
    fun seeds(d: MusicLibrary.Data, max: Int = SEEDS): List<Seed> {
        val score = LinkedHashMap<String, Double>()
        val seed = HashMap<String, Seed>()
        fun add(name: String, id: String, weight: Double) {
            val first = firstArtist(name)
            if (first.isEmpty()) return
            val k = MusicWords.plain(first)
            if (k.isEmpty()) return
            score[k] = (score[k] ?: 0.0) + weight
            val known = seed[k]
            if (known == null || (known.id.isEmpty() && catalogId(id).isNotEmpty())) seed[k] = Seed(first, catalogId(id))
        }
        d.artists.forEach { add(it.title, it.id, 5.0) }
        d.songs.forEach { add(it.artist, it.artistId, 2.0) }
        d.albums.forEach { add(it.artist, "", 2.0) }
        d.playlists.forEach { p -> p.tracks.forEach { add(it.artist, it.artistId, 0.5) } }
        d.recent.forEachIndexed { i, (t, _) -> add(t.artist, t.artistId, (1.0 - i / 100.0).coerceAtLeast(0.2)) }
        return score.entries.sortedByDescending { it.value }.take(max).map { seed.getValue(it.key) }
    }

    private fun songKey(s: MusicItem) = MusicWords.songName(s.title) + "|" + MusicWords.plain(firstArtist(s.artist))

    /**
     * For You: the radios of your artists taken in turns (the first song of each, then the second…), each song once,
     * none you already like, at most [PER_ARTIST] by one artist and [max] in all.
     */
    fun mix(radios: List<List<MusicItem>>, liked: List<MusicItem>, max: Int = 40): List<MusicItem> {
        val seen = liked.mapTo(HashSet(), ::songKey)
        val byArtist = HashMap<String, Int>()
        val out = ArrayList<MusicItem>()
        val its = radios.map { it.iterator() }
        while (out.size < max && its.any { it.hasNext() }) {
            for (it in its) {
                if (!it.hasNext()) continue
                val s = it.next()
                if (!s.isTrack) continue
                val who = MusicWords.plain(firstArtist(s.artist))
                if ((byArtist[who] ?: 0) >= PER_ARTIST || !seen.add(songKey(s))) continue
                byArtist[who] = (byArtist[who] ?: 0) + 1
                out += s
                if (out.size >= max) break
            }
        }
        return out
    }

    /**
     * New from Your Artists: albums, EPs and singles released from [days] ago up to [today], newest first, each once
     * (a single and the album of the same name from one artist: the first, the newest).
     */
    fun fresh(releases: List<Pair<MusicItem, String>>, today: LocalDate, days: Long = NEW_DAYS, max: Int = 30): List<MusicItem> {
        val from = today.minusDays(days).toString()
        val until = today.toString()
        val seen = HashSet<String>()
        return releases.filter { (_, day) -> day.length >= 10 && day.take(10) >= from && day.take(10) <= until }
            .sortedByDescending { it.second.take(10) }
            .map { it.first }
            .filter { seen.add(MusicWords.plain(it.title) + "|" + MusicWords.plain(firstArtist(it.artist))) }
            .take(max)
    }

    /**
     * Artists Like Yours: the related artists of each of yours, those that more of yours share first (then by how near
     * the top of the lists they came), none of yours among them.
     */
    fun likeYours(related: List<List<MusicItem>>, yours: List<Seed>, max: Int = 25): List<MusicItem> {
        val mine = yours.mapTo(HashSet()) { MusicWords.plain(it.name) }
        val count = LinkedHashMap<String, Int>()
        val best = HashMap<String, Int>()
        val item = HashMap<String, MusicItem>()
        related.forEach { list ->
            list.forEachIndexed { i, a ->
                val k = MusicWords.plain(a.title)
                if (k.isEmpty() || k in mine) return@forEachIndexed
                count[k] = (count[k] ?: 0) + 1
                best[k] = minOf(best[k] ?: Int.MAX_VALUE, i)
                item.putIfAbsent(k, a)
            }
        }
        return count.keys.sortedWith(compareByDescending<String> { count.getValue(it) }.thenBy { best.getValue(it) })
            .take(max).map { item.getValue(it) }
    }
}
