package com.prismtv.core.music

/**
 * Made-up music for the debug build's pictures (CI's emulators have no music sources): albums, artists, playlists,
 * songs with the app's own drawn pictures, a stream that plays nothing ([SilentEngine]) and timed lyrics. Nothing here
 * is real or asks the web.
 */
object SampleMusic : MusicSource {
    override val kind = "catalog"
    override fun ready() = true

    private val ARTISTS = listOf("Aurora Lane", "The Night Owls", "Coastal", "Mira Vale", "Paper Kites Club", "Juno Rivers", "Northbound", "Sola")
    private val ALBUMS = listOf("Golden Hour", "City Lights", "Low Tide", "Paper Planes", "Midnight Drive", "Open Road", "Glasshouse", "Slow Bloom", "Echoes", "First Light")
    private val SONGS = listOf("Gold", "Drive", "Harbour", "Neon", "Afterglow", "Satellites", "Undertow", "Wildflower", "Static", "Morning", "Waves", "Embers")
    private val QUALITY = listOf(listOf(MusicWords.DOLBY_ATMOS), listOf(MusicWords.LOSSLESS_WORD), emptyList(), listOf(MusicWords.HI_RES))

    private fun art(i: Int) = "sample:square/${i % 12}"

    fun album(i: Int) = MusicItem(
        "catalog", MusicKind.ALBUM, "sa$i", title = ALBUMS[i % ALBUMS.size], artist = ARTISTS[i % ARTISTS.size],
        artistId = "sr${i % ARTISTS.size}", art = art(i), year = (2016 + i % 9).toString(), genre = listOf("Pop", "Indie", "Electronic", "Rock")[i % 4],
    )

    fun artist(i: Int) = MusicItem("catalog", MusicKind.ARTIST, "sr$i", title = ARTISTS[i % ARTISTS.size], art = art(i + 5))

    fun song(i: Int, album: Int = i % ALBUMS.size, n: Int = i) = MusicItem(
        "catalog", MusicKind.TRACK, "ss$i", title = SONGS[i % SONGS.size], artist = ARTISTS[album % ARTISTS.size],
        artistId = "sr${album % ARTISTS.size}", album = ALBUMS[album % ALBUMS.size], albumId = "sa$album", art = art(album),
        duration = 150 + (i * 37) % 120, number = n + 1, quality = QUALITY[album % QUALITY.size],
    )

    private fun playlist(i: Int) = MusicItem("catalog", MusicKind.PLAYLIST, "sp$i", title = listOf("Chill Mix", "Focus", "Road Trip", "Workout", "Sunday Morning")[i % 5], creator = "Prism TV", art = art(i + 3))

    private val MOODS = listOf("Happy", "Chill", "Focus", "Party", "Sleep", "Feel Good")
    private val GENRES = listOf("Pop", "Rock", "Hip-Hop", "Electronic", "Jazz", "Classical")

    override fun rows(): List<MusicRow> = listOf(
        MusicRow("Top Songs in Australia", (0 until 12).map { song(it, it % 10, it) }),
        MusicRow("Top Albums in Australia", (0 until 10).map(::album)),
        MusicRow("New Releases", (3 until 13).map(::album)),
        MusicRow("Moods", MOODS.mapIndexed { i, m -> MusicItem("catalog", MusicKind.MOOD, "mood$i", title = m, art = "sample:landscape/${i + 2}") }),
        MusicRow("Genres", GENRES.mapIndexed { i, g -> MusicItem("catalog", MusicKind.GENRE, "genre$i", title = g, art = "sample:landscape/${i + 8}") }),
        MusicRow("Popular Artists", ARTISTS.indices.map(::artist)),
        MusicRow("Popular Playlists", (0 until 5).map(::playlist)),
    )

    override fun albums(limit: Int) = (0 until 10).map(::album)
    override fun artists(limit: Int) = ARTISTS.indices.map(::artist)
    override fun playlists() = (0 until 5).map(::playlist)
    override fun search(q: String) = Found(albums = (0 until 3).map(::album), artists = (0 until 2).map(::artist), tracks = (0 until 6).map { song(it) })

    override fun tracksOf(item: MusicItem): List<MusicItem> {
        val a = item.id.removePrefix("sa").removePrefix("sp").toIntOrNull() ?: 0
        return (0 until 11).map { n -> song(a * 11 + n, a, n) }
    }

    override fun artistPage(item: MusicItem): ArtistPage {
        val r = item.id.removePrefix("sr").toIntOrNull() ?: 0
        return ArtistPage((0 until 8).map { song(r + it * 8, r) }, listOf(album(r), album(r + 8)))
    }

    override fun stream(track: MusicItem) = MusicStream(realUrl ?: SilentEngine.URL, quality = track.quality, via = "Sample")

    /** A made-up music video (its picture drawn by the app; not a real YouTube video, so it is never played in CI). */
    fun video(i: Int) = MusicItem(
        MusicVideos.YOUTUBE, MusicKind.VIDEO, "sampleVid%02d".format(i % 100), title = SONGS[i % SONGS.size],
        artist = ARTISTS[i % ARTISTS.size], art = "sample:landscape/${(i * 3 + 1) % 20}", duration = 200 + (i * 13) % 90,
    )

    /**
     * The Music Videos tab's rows, made up (Kodi 0.99.144's: the playing artist's 24, Recently Watched, a server's, two
     * more artists' 12, New and Top Music Videos).
     */
    fun videoRows(artist: String = "", watched: List<MusicItem> = emptyList()) = listOfNotNull(
        MusicRow("${artist.ifEmpty { ARTISTS[0] }} on YouTube", (0 until 24).map(::video)),
        watched.takeIf { it.isNotEmpty() }?.let { MusicRow("Recently Watched", it) },
        MusicRow("Music Videos on Jellyfin", (50 until 58).map(::video)),
        MusicRow("${ARTISTS[1]} on YouTube", (60 until 72).map(::video)),
        MusicRow("${ARTISTS[2]} on YouTube", (72 until 84).map(::video)),
        MusicRow("New Music Videos", (84 until 96).map(::video)),
        MusicRow("Top Music Videos", (96 until 108).map(::video)),
    )
    override fun videoOf(track: MusicItem): MusicItem? = video(track.id.removePrefix("ss").toIntOrNull() ?: 0)
    fun searchVideos(q: String) = (0 until 4).map(::video)
    fun videosAfter(v: MusicItem) = (1..12).map { video((v.id.takeLast(2).toIntOrNull() ?: 0) + it) }

    /** Debug builds (CI): a real sound file the made-up songs play instead of silence, through the box's own player. */
    @Volatile var realUrl: String? = null

    /** Debug builds (CI): the made-up lyrics translated by the box's own translator instead of [said]. */
    @Volatile var realTranslation = false

    /** Made-up timed lyrics: a line every four seconds ("": nobody sings, which the page shows as dots). */
    fun lyrics(t: MusicItem): LyricsFound = LyricsFound(
        listOf(
            "Out where the city lights fade", "We drove until the morning came", "", "Every road was ours to take",
            "Golden hour on the water", "Holding on a little longer", "♪", "And the radio kept playing", "All the words we weren’t saying",
        ).mapIndexed { i, w -> LyricLine(i * 4.0, w) },
    )

    /** The made-up lyrics in Vietnamese (the pictures of Now Playing with Translate lyrics on; no other language). */
    fun said(lines: List<String>, to: String): List<String> = if (to != "vi") emptyList() else lines.map { VIETNAMESE[it].orEmpty() }

    private val VIETNAMESE = mapOf(
        "Out where the city lights fade" to "Ngoài kia, nơi ánh đèn thành phố nhạt dần",
        "We drove until the morning came" to "Ta lái xe cho đến khi trời sáng",
        "Every road was ours to take" to "Con đường nào cũng là của chúng ta",
        "Golden hour on the water" to "Hoàng hôn vàng trên mặt nước",
        "Holding on a little longer" to "Níu giữ thêm một chút nữa",
        "And the radio kept playing" to "Và chiếc radio vẫn cứ hát",
        "All the words we weren’t saying" to "Mọi lời mà ta chưa nói ra",
    )
}

/**
 * A player that plays nothing: it keeps the time as a song would (the debug build's pictures of Now Playing; CI has
 * no sound). It plays only [SilentEngine.URL].
 */
class SilentEngine(private val clock: () -> Long = System::currentTimeMillis) : MusicEngine {
    private var startedAt = 0L
    private var heldAt = 0L
    private var on = false
    private var loaded = false
    override var listener: ((MusicEvent) -> Unit)? = null

    override fun play(url: String, headers: Map<String, String>, title: String, artist: String, art: String) {
        loaded = true
        on = true
        startedAt = clock()
        listener?.invoke(MusicEvent.Started)
    }

    override fun pause() {
        if (!on) return
        heldAt = positionMs
        on = false
        listener?.invoke(MusicEvent.Playing(false))
    }

    override fun resume() {
        if (on || !loaded) return
        startedAt = clock() - heldAt
        on = true
        listener?.invoke(MusicEvent.Playing(true))
    }

    override fun seekTo(ms: Long) {
        if (on) startedAt = clock() - ms else heldAt = ms
    }

    override fun stop() {
        loaded = false
        on = false
        heldAt = 0
    }

    override val positionMs: Long get() = if (!loaded) 0 else if (on) clock() - startedAt else heldAt
    override val durationMs: Long get() = 0
    override val playing: Boolean get() = on
    override val codec: String get() = ""

    companion object {
        const val URL = "sample:silence"
    }
}
