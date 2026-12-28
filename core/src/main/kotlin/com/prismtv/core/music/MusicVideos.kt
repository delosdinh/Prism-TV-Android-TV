package com.prismtv.core.music

/**
 * Music videos (the add-on's music.py, 0.96 to 0.97: own_video, youtube_video, legit_video, artist_video, video_rows),
 * and Trung's asks of 28 Dec 2026: a music video goes on to more music videos, YouTube's picks, not back to songs ("When
 * watching music video through the music page, remember the chapters and episode button, that could be the upcoming
 * playlist of music videos? Also using the YouTube algorithm"), and music videos are found by a search, by the artist
 * or by the song.
 *
 * A music video is a [MusicItem] of [MusicKind.VIDEO]: from YouTube ([YOUTUBE], its id the video's) or a Jellyfin or
 * Emby server's own music-video library (its id the server's). YouTube's play only in YouTube's own player; a
 * server's play in Prism TV's.
 *
 * Which YouTube videos count as music videos: the add-on asks Kodi's YouTube add-on and reads the channel and title
 * (legit_video: the artist's own channel or VEVO, or "official video" in the title; none of lyric, audio, live, cover,
 * remix and the like). The app asks YouTube Music, which says it outright: an official music video is of the type
 * "MUSIC_VIDEO_TYPE_OMV"; the add-on's words are still kept out (a live or lyric video can be one too).
 */
object MusicVideos {
    const val YOUTUBE = "youtube"

    /** YouTube Music's word for an official music video (a song's own video, not its audio or a fan's upload). */
    const val OFFICIAL = "MUSIC_VIDEO_TYPE_OMV"

    /** YouTube's picks added to Up Next at a time (the add-on's VIDEOS_MORE, 0.99.139). */
    const val MORE = 10

    /** Up Next's videos run one to twelve minutes, when the length is known: shorter is a Short or a teaser, longer a mix or a concert (VIDEOS_LENGTH). */
    val LENGTH = 60..720

    /** A music video's search row: the person's own first, then YouTube's (the add-on's 24). */
    const val SEARCH_ROW = 24

    /** A YouTube video's picture as YouTube makes it for every video: 16:9, 320 x 180, no black bars. */
    fun youtubeArt(id: String): String = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    fun youtube(id: String, title: String, artist: String, seconds: Int = 0): MusicItem =
        MusicItem(YOUTUBE, MusicKind.VIDEO, id, title = title, artist = artist, art = youtubeArt(id), duration = seconds)

    /** Words that make a video something other than the song's own music video (music._NOT_THE_VIDEO). */
    val NOT_THE_VIDEO = listOf(
        "lyric", "letra", "paroles", "audio", "visuali", "karaoke", "cover", "fan made", "fanmade", "fan-made", "reaction",
        "instrumental", "slowed", "sped up", "nightcore", "8d", "live", "remix", "tutorial", "piano", "acoustic", "concert",
        "tribute", "teaser", "trailer", "behind the scenes", "shorts",
    )

    private val NOT_WORDS by lazy { NOT_THE_VIDEO.map { Regex("\\b" + Regex.escape(MusicWords.plain(it)) + "\\b") } }

    private val CUT = Regex("\\s[(\\[]|\\s-\\s")

    /** A song's name without what follows it in brackets or after a dash (music._core). */
    fun core(title: String?): String = MusicWords.plain(MusicWords.plainTitle(title).split(CUT)[0])

    /** [words] in [text] from the start of a word on ("lyric" in "lyrics video"), as the add-on's `in` mostly means. */
    private fun says(text: String, words: String): Boolean =
        words.isNotEmpty() && (text.startsWith(words) || text.contains(" $words"))

    private fun firstArtist(artist: String?): String = MusicWords.plain(MusicWords.plainTitle(artist.orEmpty().split(',')[0]))

    /** The artist's own channel (their name, or their VEVO), by YouTube's channel or byline name. */
    private fun ownChannel(channel: String, artist: String): Boolean {
        val c = channel.replace(" ", "")
        val a = artist.replace(" ", "")
        return a.isNotEmpty() && (c == a || c == a + "vevo" || (artist in channel && "vevo" in channel))
    }

    /**
     * The song's own music video (music.legit_video; 0.97.0, his: "Only songs with legit music videos should have that
     * option"): its title names the song; YouTube calls it an official music video, or it is on the artist's channel
     * (not YouTube's "Artist - Topic" audio), or says "official video"; and none of [NOT_THE_VIDEO] unless the song's
     * own name says so.
     */
    fun legit(video: MusicItem, official: Boolean, track: MusicItem): Boolean {
        val title = MusicWords.plain(video.title)
        val channel = MusicWords.plain(video.artist)
        val song = core(track.title)
        val artist = firstArtist(track.artist)
        if (song.isEmpty() || artist.isEmpty() || !says(title, song)) return false
        val own = MusicWords.plain(track.title)
        if (NOT_THE_VIDEO.any { says(title, MusicWords.plain(it)) && !says(own, MusicWords.plain(it)) }) return false
        if (channel.endsWith(" topic")) return false
        if (official) return says(channel, artist) || ownChannel(channel, artist) || says(title, artist)
        val titled = "official video" in title || "official music video" in title || "music video" in title
        return ownChannel(channel, artist) || (titled && says(title, artist))
    }

    /**
     * A music video of the artist's own (music.artist_video: the Music Videos tab's "… on YouTube" row): official, or on
     * their channel, or titled official video with their name; none of [NOT_THE_VIDEO].
     */
    fun ofArtist(video: MusicItem, official: Boolean, artist: String): Boolean {
        val title = MusicWords.plain(video.title)
        val channel = MusicWords.plain(video.artist)
        val a = firstArtist(artist)
        if (a.isEmpty() || channel.endsWith(" topic") || NOT_THE_VIDEO.any { says(title, MusicWords.plain(it)) }) return false
        if (official) return says(channel, a) || ownChannel(channel, a)
        return ownChannel(channel, a) || ("official" in title && "video" in title && says(title, a))
    }

    /**
     * A music video found by a search (Trung, 28 Dec 2026: "I can't search for music videos either by artist or by
     * song"): an official one that is none of [NOT_THE_VIDEO], unless the words searched for say so ("live", "acoustic").
     */
    fun found(video: MusicItem, official: Boolean, query: String): Boolean {
        if (!official) return false
        val title = MusicWords.plain(video.title)
        val q = MusicWords.plain(query)
        return NOT_THE_VIDEO.none { says(title, MusicWords.plain(it)) && !says(q, MusicWords.plain(it)) }
    }

    /**
     * One of YouTube's picks as Up Next plays it after a video (music.official_video, 0.99.139): a song's official video
     * (YouTube Music's picks are official ones already: [OFFICIAL]), none of [NOT_THE_VIDEO] as whole words ("live" is
     * not in "Alive"), not a "Topic" channel's audio, one to twelve minutes long when the length is known.
     */
    fun pick(video: MusicItem): Boolean {
        val title = MusicWords.plain(video.title)
        if (MusicWords.plain(video.artist).endsWith(" topic")) return false
        if (NOT_WORDS.any { it.containsMatchIn(title) }) return false
        return video.duration <= 0 || video.duration in LENGTH
    }

    /**
     * The videos that play after [played] (newest last): YouTube's picks [picks] in their order that pass [pick], without
     * one already played or in the list, and none twice; at most [MORE] at a time.
     */
    fun upNext(picks: List<MusicItem>, played: List<MusicItem>, queued: List<MusicItem> = emptyList()): List<MusicItem> {
        val seen = HashSet<String>()
        (played + queued).forEach { seen += it.id; seen += songOf(it) }
        return picks.filter { pick(it) && seen.add(it.id) && seen.add(songOf(it)) }.take(MORE)
    }

    /** The song a video is of, to keep the same song's other videos out of Up Next. */
    private fun songOf(v: MusicItem): String = "song:" + firstArtist(v.artist) + "|" + core(v.title.substringAfter(" - ", v.title))
}
