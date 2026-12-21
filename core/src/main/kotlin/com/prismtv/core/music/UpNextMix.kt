package com.prismtv.core.music

/**
 * What Up Next's autoplay adds (Trung, 21 Dec 2026: Up Next that keeps itself filled, with his own songs in it): the
 * songs like the one playing as the radio found them, in its order, with the person's own songs (Liked Songs and their
 * playlists) mixed in, one in every [YOURS_EVERY], when they are by the playing song's artist or by an artist the radio
 * brought, so they fit what plays. Nothing already in the queue (played or still to come), nor the same song from
 * another source. With no radio at all (no catalogue, the web down) their own songs keep the music going, mixed.
 */
object UpNextMix {
    /** One song in this many is one of the person's own, while they have one that fits. */
    const val YOURS_EVERY = 4

    fun pick(
        like: List<MusicItem>,
        yours: List<MusicItem>,
        playing: MusicItem,
        have: List<MusicItem>,
        room: Int,
        random: java.util.Random = java.util.Random(),
    ): List<MusicItem> {
        if (room <= 0) return emptyList()
        val seen = HashSet<String>()
        fun mark(m: MusicItem) {
            seen += "k:" + m.key
            seen += "s:" + same(m)
        }
        (have + playing).forEach(::mark)
        fun fresh(m: MusicItem) = m.isTrack && "k:${m.key}" !in seen && "s:${same(m)}" !in seen
        val radio = like.filter(::fresh)
        val artists = (listOf(playing) + radio).map(::artistOf).filter { it.isNotEmpty() }.toSet()
        val mine = yours.filter { fresh(it) && (radio.isEmpty() || artistOf(it) in artists) }.toMutableList()
        java.util.Collections.shuffle(mine, random)
        val out = ArrayList<MusicItem>()
        val r = radio.iterator()
        val y = mine.iterator()
        fun next(it: Iterator<MusicItem>): MusicItem? {
            while (it.hasNext()) {
                val m = it.next()
                if (fresh(m)) return m
            }
            return null
        }
        while (out.size < room) {
            val turn = out.size % YOURS_EVERY == YOURS_EVERY - 1
            val m = (if (turn) next(y) ?: next(r) else next(r) ?: next(y)) ?: break
            mark(m)
            out += m
        }
        return out
    }

    private fun artistOf(m: MusicItem) = MusicWords.plain(m.artist.split(',')[0])

    private fun same(m: MusicItem) = MusicWords.songName(m.title) + "|" + artistOf(m)
}
