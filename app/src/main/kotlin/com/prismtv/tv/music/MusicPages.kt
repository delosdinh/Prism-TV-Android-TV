package com.prismtv.tv.music

import com.prismtv.core.music.Lyrics
import com.prismtv.core.music.LyricsTranslation
import com.prismtv.core.music.LyricsFound
import com.prismtv.core.music.MusicEngine
import com.prismtv.core.music.MusicHub
import com.prismtv.core.music.MusicItem
import com.prismtv.core.music.MusicKind
import com.prismtv.core.music.MusicLibrary
import com.prismtv.core.music.MusicStream
import com.prismtv.core.music.MusicWords
import com.prismtv.core.music.SampleMusic
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.tv.Screen
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.menu.PopMenuModel
import com.prismtv.tv.menu.PopRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Music hub's three pages (the Music page, an album, Now Playing), the music that plays and the menus of its
 * songs, albums and artists (music_window.py's song_menu, item_menu, add_to_queue, choose_playlist, play_from,
 * start_radio). Back walks back along the pages opened, to where Music was opened from.
 */
class MusicPages(
    /** Every music source together (the made-up music's in debug pictures). */
    private val hubOf: () -> MusicHub,
    private val lyrics: Lyrics?,
    /** Settings › Music › Translate lyrics; null: nothing translates. */
    private val translation: LyricsTranslation? = null,
    engine: () -> MusicEngine?,
    private val setting: (String) -> String,
    private val setSetting: (String, String) -> Unit,
    private val pop: PopMenuModel,
    private val type: (TextAsk) -> Unit,
    private val say: (String) -> Unit,
    /** The page showing now, and a way to show one. */
    private val screenNow: () -> Screen,
    private val show: (Screen) -> Unit,
    private val background: (suspend () -> Unit) -> Unit,
    /**
     * A timed wait (a song that never starts fails after 30 s; Now Playing waits up to 45 s for the stream's length).
     * Tests, whose [background] runs at once, wait not at all: the same steps follow in the same order.
     */
    private val pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    /** Debug pictures: the made-up music and its lyrics. */
    private val sample: () -> Boolean = { false },
    /** The music screensaver. */
    private val saver: () -> Unit = {},
    /** Something that went wrong playing a song, for the log. */
    trouble: (Throwable?) -> Unit = {},
    /**
     * A song in YouTube's own player, full screen (the last resort: no music source has it), told how it ended; false
     * when it could not open. And a way to close it again.
     */
    private val youtube: (String, String, (com.prismtv.tv.trailer.YoutubeEnd) -> Unit) -> Boolean = { _, _, _ -> false },
    private val closeYoutube: () -> Unit = {},
    /** A line for the box's log (never a link, a key or a name): which source each song tried and how it went. */
    log: (String) -> Unit = {},
    /** Music videos play, from one of them ([MusicVideoModel.play]). */
    private val playVideos: (List<MusicItem>, Int) -> Unit = { _, _ -> },
) {
    private suspend fun <T> io(job: () -> T): T = withContext(Dispatchers.IO) { job() }

    /** Every music source together (the phone's Music tab reads it too). */
    val hub: MusicHub get() = hubOf()
    val library: MusicLibrary get() = hub.library

    /** What Listen Now says when it has no rows (worked out with them, off the main thread). */
    private var homeEmpty = MusicModel.NO_SOURCES

    val player = MusicPlayer(
        engine,
        stream = { t -> io { hub.stream(t) } },
        moreLike = { t -> io { hub.moreLike(t) } },
        yours = { io { library.load().let { d -> d.songs + d.playlists.flatMap { it.tracks } } } },
        // (the library is a file: written off the main thread, now that a song is noted when the player says it started)
        played = { t -> background { io { runCatching { library.played(t) } } } },
        autoplay = ::autoplayOn,
        say = say,
        background = background,
        level = { t ->
            val mode = setting(com.prismtv.core.music.SoundCheck.ID)
            if (mode != com.prismtv.core.music.SoundCheck.EVEN && mode != com.prismtv.core.music.SoundCheck.ATMOS) null
            else com.prismtv.core.music.SoundCheck.volumeFor(mode, t.quality, io { hub.loudness(t) })
        },
        trouble = trouble,
        another = { t, failed ->
            if (!canPlayFrom(t)) MusicStream.NONE
            else io { MusicStream.insteadOf(failed, runCatching { hub.streamOptions(t) }.getOrDefault(emptyList())) } ?: MusicStream.NONE
        },
        lastResort = ::onYoutube,
        leaveYoutube = { closeYoutube() },
        later = { ms, job -> background { pause(ms); job() } },
        log = log,
        // the music ended by itself: Now Playing goes back to the page it came from
        over = { if (screenNow() == Screen.NOW_PLAYING) back() },
    )

    /**
     * The last resort for a song none of the music sources has (Trung's music list, 21 Dec 2026: YouTube, last): the
     * song's own upload on YouTube, in YouTube's own player, full screen, while the music pages are in front (it
     * never takes over Home, a film or the screensaver); Up Next goes on when it ends. Settings › Media › YouTube as a
     * last resort turns it off.
     */
    private suspend fun onYoutube(t: MusicItem): Boolean {
        if (setting(AndroidCatalogue.MUSIC_YOUTUBE) == "false" || sample()) return false
        if (screenNow() !in setOf(Screen.MUSIC, Screen.ALBUM, Screen.NOW_PLAYING)) return false
        val video = io { runCatching { hub.youtubeVideo(t) }.getOrNull() } ?: return false
        if (player.now?.key != t.key || screenNow() !in setOf(Screen.MUSIC, Screen.ALBUM, Screen.NOW_PLAYING)) return false
        val name = listOf(t.artist.split(',')[0].trim(), t.title).filter { it.isNotEmpty() }.joinToString(" – ")
        val opened = youtube(video, name) { how -> player.youtubeOver(how) }
        if (opened) say("No music source has “${t.title}”: playing it from YouTube.")
        return opened
    }

    val page: MusicModel = MusicModel(
        homeRows = { fresh ->
            val (rows, empty, refused) = io {
                val h = hub
                val r = h.homeRows(fresh)
                val words = when {
                    r.isNotEmpty() -> ""
                    !h.anySource() -> MusicModel.NO_SOURCES
                    h.sources().all { it.kind == "eclipse" } -> MusicModel.ECLIPSE_ONLY
                    h.sources().none { it.kind == "catalog" } -> MusicModel.NO_CATALOGUE
                    else -> "Nothing came from your music sources just now. Search above, or try again in a moment."
                }
                Triple(r, words, runCatching { h.refused() }.getOrDefault(emptyList()))
            }
            homeEmpty = empty
            refused.forEach { say("$it plays only in Eclipse itself (its owner set it to Eclipse-only).") }
            rows
        },
        merged = { what, fresh -> io { hub.merged(what, fresh) }.let { if (what == "playlists") listOf(MusicModel.IMPORT) + it else it } },
        history = { io { library.historyRows() } },
        artistPage = { a -> io { hub.artistPage(a) } },
        browse = { m -> io { hub.browse(m) } },
        search = { q -> io { hub.search(q) } },
        emptyHome = { homeEmpty },
        type = type,
        openAlbum = ::openAlbum,
        playSongs = { songs, at -> playSongs(songs, at, false, stay = true) },
        openNowPlaying = ::openNowPlaying,
        menu = ::cardMenu,
        close = ::back,
        background = background,
        player = player,
        front = { screenNow() == Screen.MUSIC },
        action = { if (it.id == MusicModel.IMPORT.id) askImport() },
        // the artist playing, else the one played last (music.video_rows)
        videoRows = { fresh ->
            val artist = player.now?.artist ?: io { runCatching { library.historyRows().firstOrNull()?.items?.firstOrNull()?.artist }.getOrNull() }.orEmpty()
            io { hub.videoRows(artist, fresh) }
        },
        playVideos = playVideos,
        rowHasMore = { title -> hub.rowHasMore(title) },
        rowMore = { title, have -> io { hub.rowMore(title, have) } },
        sideSongMenu = { i -> player.queue.upNext.getOrNull(i)?.let { upNextMenu(i, it) { to -> page.sideSongsChanged(to) } } },
    )

    val album = AlbumModel(
        tracksOf = { m -> io { hub.tracksOf(m) } },
        playSongs = ::playSongs,
        more = ::albumMenu,
        songMenu = { t, songs -> songMenu(t, songs, "album") },
        close = ::back,
        background = background,
    )

    val nowPlaying = NowPlayingModel(
        player,
        lyricsOf = ::lyricsOf,
        autoplay = ::autoplayOn,
        setAutoplay = {
            setSetting("music_autoplay", if (it) "true" else "false")
            player.autoplayChanged(it)
        },
        more = ::nowPlayingMenu,
        queueMenu = { i, t -> upNextMenu(i, t) },
        close = ::back,
        background = background,
        saver = { saver() },
        leadOf = { lyricsLead(setting(LYRICS_TIMING)) },
        pause = pause,
        videoOf = { t -> io { hub.videoOf(t) } },
        playVideo = { v -> playVideos(listOf(v), 0) },
        languageOf = ::lyricsLanguage,
        saidOf = ::lyricsSaid,
    )

    private fun lyricsLanguage() = setting(LyricsTranslation.ID).ifEmpty { LyricsTranslation.OFF }

    private suspend fun lyricsSaid(lines: List<String>, to: String): List<String>? {
        if (sample() && !SampleMusic.realTranslation) return SampleMusic.said(lines, to)
        val t = translation ?: return emptyList()
        return io { t.of(lines, to) }
    }

    private fun autoplayOn() = setting("music_autoplay") != "false"

    private suspend fun lyricsOf(t: MusicItem, seconds: Int): LyricsFound? {
        if (setting("lyrics") == "off") return null
        if (sample()) return SampleMusic.lyrics(t)
        val l = lyrics ?: return LyricsFound()
        return io { l.get(t, web = setting("lyrics") != "mine", seconds = seconds) }
    }

    /** Now Playing's more › Lyrics Timing…: the same choices as Settings › Music › Lyrics timing, the one in use ticked. */
    private fun lyricsTiming() {
        val now = setting(LYRICS_TIMING).ifEmpty { "0" }
        val rows = AndroidCatalogue.LYRICS_TIMING_ROW.choices.map { c ->
            PopRow(c.name, if (c.value == now) "check_circle" else "radio_button_unchecked") {
                setSetting(LYRICS_TIMING, c.value)
                nowPlaying.leadChanged()
            }
        }
        pop.show(rows, heading = "Lyrics Timing", note = "If the words come too late, show them earlier.", at = rows.indices.firstOrNull { AndroidCatalogue.LYRICS_TIMING_ROW.choices[it].value == now } ?: 0)
    }

    /** Now Playing's more › Translate Lyrics…: the same choices as Settings › Music › Translate lyrics. */
    private fun lyricsLanguages() {
        val now = lyricsLanguage()
        val rows = LyricsTranslation.CHOICES.map { c ->
            PopRow(c.name, if (c.value == now) "check_circle" else "radio_button_unchecked") {
                setSetting(LyricsTranslation.ID, c.value)
                nowPlaying.languageChanged { say("The lyrics couldn’t be translated. Check the internet connection and the room left on the box.") }
            }
        }
        pop.show(
            rows, heading = "Translate Lyrics", note = "Choose the language you want to read. The song’s own language is found by itself.",
            at = LyricsTranslation.CHOICES.indexOfFirst { it.value == now }.coerceAtLeast(0),
        )
    }

    // -- the pages -------------------------------------------------------------------------------------------------

    /** The pages to come back to, last first. */
    private val trail = ArrayList<Screen>()

    private fun go(to: Screen) {
        val now = screenNow()
        if (now != to) {
            trail += now
            if (trail.size > MAX_TRAIL) trail.removeAt(0)
        }
        show(to)
    }

    /** The Music page (the bar's Music tab). */
    fun open() {
        trail.clear()
        trail += screenNow()
        page.open()
        show(Screen.MUSIC)
    }

    fun back() {
        show(trail.removeLastOrNull() ?: Screen.HOME)
    }

    fun openAlbum(m: MusicItem) {
        album.open(m)
        go(Screen.ALBUM)
    }

    /** Now Playing, when music plays (from the Music page's rail, Home, the Control Centre). */
    fun openNowPlaying(): Boolean {
        if (player.now == null) {
            say("Nothing is playing.")
            return false
        }
        nowPlaying.open()
        go(Screen.NOW_PLAYING)
        return true
    }

    /**
     * Songs start. Pressed on the Music page itself ([stay]) they play in its side bar and the page stays in front
     * (Trung's pick, 22 Dec 2026: "Stay on the page"; Kodi's music_window opens Now Playing); from an album, the phone
     * or anywhere else Now Playing opens, the Music page's side bar staying as it was under it.
     */
    private fun playSongs(songs: List<MusicItem>, at: Int, shuffle: Boolean, stay: Boolean = false): Boolean {
        val fromPage = screenNow() == Screen.MUSIC
        if (stay && fromPage) return player.play(songs, at, shuffle)
        if (fromPage) page.cover()
        if (!player.play(songs, at, shuffle)) {
            if (fromPage) page.uncover()
            return false
        }
        nowPlaying.open()
        go(Screen.NOW_PLAYING)
        return true
    }

    /** Songs chosen on the phone play on the TV, its Now Playing open as when they are chosen here. */
    fun playFromPhone(songs: List<MusicItem>, at: Int, shuffle: Boolean): Boolean = playSongs(songs, at, shuffle)

    /** An artist's page on the Music page (Go to …): back along the pages to the Music page, or it opens over them. */
    private fun toArtist(a: MusicItem) {
        if (screenNow() != Screen.MUSIC) {
            val i = trail.lastIndexOf(Screen.MUSIC)
            if (i >= 0) while (trail.size > i) trail.removeAt(trail.size - 1) else trail += screenNow()
            show(Screen.MUSIC)
        }
        page.showArtist(a)
    }

    private fun artistOf(t: MusicItem) = MusicItem(t.src, MusicKind.ARTIST, t.artistId, title = t.artist.split(',')[0].trim())

    /** The album a song is on: by its id, else looked for by its name and artist. */
    private fun goToAlbum(t: MusicItem) {
        if (t.albumId.isNotEmpty()) {
            openAlbum(MusicItem(t.src, MusicKind.ALBUM, t.albumId, title = t.album, artist = t.artist, artistId = t.artistId, art = t.art))
            return
        }
        background {
            val found = io {
                runCatching {
                    val f = hub.search("${t.album} ${t.artist.split(',')[0]}").albums
                    f.firstOrNull { MusicWords.plain(it.title) == MusicWords.plain(t.album) } ?: f.firstOrNull()
                }.getOrNull()
            }
            if (found == null) say("The album could not be found.") else openAlbum(found)
        }
    }

    // -- menus -----------------------------------------------------------------------------------------------------

    /**
     * A song: Like / Remove from Liked Songs; an album, an artist or a playlist: Add to Library / Remove from Library
     * (the Kodi skin's 0.99.140; his "Like", the same words on the TV and the phone).
     */
    private fun libraryRow(m: MusicItem): PopRow {
        val song = m.isTrack
        val words = when {
            library.has(m) -> if (song) "Remove from Liked Songs" else "Remove from Library"
            else -> if (song) "Like" else "Add to Library"
        }
        return PopRow.of(words) {
            val on = library.toggle(m)
            say(
                if (song) (if (on) "Added to Liked Songs" else "Removed from Liked Songs")
                else if (on) "Added to your Library" else "Removed from your Library",
            )
        }
    }

    private fun canPlayFrom(t: MusicItem) = t.src in setOf("eclipse", "catalog") ||
        (MusicHub.eclipseLinks(setting(MusicHub.ECLIPSE_LINKS)).isNotEmpty() && t.isrc.isNotEmpty())

    /** A card's long press on the Music page: a song's menu, or an album's, a playlist's or an artist's. */
    private fun cardMenu(m: MusicItem, songs: List<MusicItem>, here: String) {
        if (m.isTrack) songMenu(m, songs, here) else itemMenu(m)
    }

    /** A song's own menu (music_window.song_menu). */
    fun songMenu(t: MusicItem, songs: List<MusicItem>, here: String = "") {
        val rows = ArrayList<PopRow>()
        rows += PopRow.of("Play Next") { player.playNext(listOf(t)) }
        rows += PopRow.of("Add to Up Next") { player.addToEnd(listOf(t)) }
        rows += PopRow.of("Start Radio") { startRadio(t) }
        rows += libraryRow(t)
        rows += PopRow.of("Add to a Playlist…") { choosePlaylist(listOf(t)) }
        if (canPlayFrom(t)) rows += PopRow.of("Play from…") { playFrom(t, songs) }
        rows += PopRow.of("Music Video") { musicVideo(t) }
        if ((t.albumId.isNotEmpty() || t.album.isNotEmpty()) && here != "album") rows += PopRow.of("Go to the Album") { goToAlbum(t) }
        if (t.artist.isNotEmpty()) rows += PopRow.of("Go to ${t.artist.split(',')[0].trim()}") { toArtist(artistOf(t)) }
        if (here == "recent") {
            rows += PopRow.of("Remove from Recently Played") {
                library.forget(t)
                page.reload()
            }
            rows += PopRow.of("Clear Recently Played…") { askClearHistory() }
        }
        pop.show(rows, heading = t.title)
    }

    /** A song's menu's Music Video (music_window.song_menu 'video'): its own video plays, else it says it has none. */
    private fun musicVideo(t: MusicItem) {
        background {
            val v = io { runCatching { hub.videoOf(t) }.getOrNull() }
            if (v == null) say("This song has no music video.") else playVideos(listOf(v), 0)
        }
    }

    /** An album's, a playlist's or an artist's card (music_window.item_menu). */
    private fun itemMenu(m: MusicItem) {
        if (m.src == MusicModel.ACTION) return
        if (m.src == "library" && m.kind == MusicKind.PLAYLIST) {
            if (m.id == MusicLibrary.LIKED.id) return
            pop.show(listOf(PopRow.of("Delete Playlist") {
                library.removePlaylist(m.id)
                say("Playlist deleted")
                page.reload()
            }), heading = m.title)
            return
        }
        val rows = arrayListOf(libraryRow(m))
        if (m.kind == MusicKind.ALBUM && m.artist.isNotEmpty()) rows += PopRow.of("Go to ${m.artist.split(',')[0].trim()}") { toArtist(artistOf(m)) }
        if (m.kind == MusicKind.ARTIST) {
            rows += PopRow.of("Start Radio") { startRadio(MusicItem(m.src, MusicKind.TRACK, "", artist = m.title, artistId = m.id)) }
        }
        pop.show(rows, heading = m.title)
    }

    /** The album page's more button. */
    private fun albumMenu(m: MusicItem, songs: List<MusicItem>) {
        val rows = arrayListOf(
            PopRow.of("Play Next") { player.playNext(songs) },
            PopRow.of("Add to Up Next") { player.addToEnd(songs) },
            PopRow.of("Add to a Playlist…") { choosePlaylist(songs) },
        )
        if (m.src != "library") rows += libraryRow(m)
        if (m.kind == MusicKind.ALBUM && m.artist.isNotEmpty()) rows += PopRow.of("Go to ${m.artist.split(',')[0].trim()}") { toArtist(artistOf(m)) }
        pop.show(rows, heading = m.title)
    }

    /** Now Playing's more button. */
    private fun nowPlayingMenu(t: MusicItem) {
        val rows = arrayListOf(
            PopRow.of("Lyrics") { nowPlaying.show("lyrics") },
            PopRow.of("Up Next") { nowPlaying.show("queue") },
        )
        if (setting("lyrics") != "off") {
            rows += PopRow.of("Lyrics Timing…") { lyricsTiming() }
            rows += PopRow.of("Translate Lyrics…") { lyricsLanguages() }
        }
        if (t.src.isNotEmpty()) {
            rows += libraryRow(t)
            rows += PopRow.of("Add to a Playlist…") { choosePlaylist(listOf(t)) }
        }
        if (t.src in setOf("eclipse", "catalog")) rows += PopRow.of("Play from…") { playFrom(t, listOf(t)) }
        if (nowPlaying.video != null) rows += PopRow.of("Music Video") { nowPlaying.playVideo() }
        if ((t.albumId.isNotEmpty() || t.album.isNotEmpty()) && t.src.isNotEmpty()) rows += PopRow.of("Go to the Album") { goToAlbum(t) }
        if (t.artist.isNotEmpty() && t.src.isNotEmpty()) rows += PopRow.of("Go to ${t.artist.split(',')[0].trim()}") { toArtist(artistOf(t)) }
        if (t.title.isNotEmpty() && t.src.isNotEmpty()) rows += PopRow.of("Start Radio") { startRadio(t) }
        rows += PopRow.of("Screensaver") { saver() }
        pop.show(rows, heading = t.title)
    }

    /**
     * A song of Now Playing's Up Next (hold OK or Menu; Trung, 21 Dec 2026): play it now, move it up or down, take it
     * out, like it (the Library's Liked Songs), add it to a playlist, go to its artist. The side bar's two songs of Up
     * Next have the same menu (the Kodi skin's 0.99.140); [moved] says where the focus goes after.
     */
    private fun upNextMenu(i: Int, t: MusicItem, moved: (Int) -> Unit = nowPlaying::moved) {
        val last = player.queue.upNext.size - 1
        val rows = arrayListOf(PopRow.of("Play Now") {
            player.jump(i)
            moved(0)
        })
        if (i > 0) rows += PopRow.of("Move Up") { moved(player.move(i, -1)) }
        if (i < last) rows += PopRow.of("Move Down") { moved(player.move(i, 1)) }
        rows += PopRow.of("Remove from Up Next") {
            player.remove(i)
            moved(minOf(i, player.queue.upNext.size - 1))
        }
        if (t.src.isNotEmpty()) {
            rows += libraryRow(t)
            rows += PopRow.of("Add to a Playlist…") { choosePlaylist(listOf(t)) }
        }
        if (t.artist.isNotEmpty() && t.src.isNotEmpty()) rows += PopRow.of("Go to ${t.artist.split(',')[0].trim()}") { toArtist(artistOf(t)) }
        pop.show(rows, heading = t.title)
    }

    /** Add to a Playlist…: one of the person's own, or a new one named on the keyboard. */
    private fun choosePlaylist(songs: List<MusicItem>) {
        val mine = library.load().playlists
        val rows = arrayListOf(PopRow("New Playlist…", "playlist_add") {
            type(TextAsk("Name of the new playlist") { name ->
                val id = library.newPlaylist(name) ?: return@TextAsk
                library.addToPlaylist(id, songs)
                say("Added to ${name.trim()}")
            })
        })
        mine.forEach { p ->
            rows += PopRow(p.title, "queue_music") {
                library.addToPlaylist(p.id, songs)
                say("Added to ${p.title}")
            }
        }
        pop.show(rows, heading = "Add to a Playlist")
    }

    // -- importing a playlist -------------------------------------------------------------------------------------

    /** The playlist being brought in now ("" when none): one at a time. */
    @Volatile
    var importing = ""
        private set

    /** What the last import did, for the phone page ("" before any). */
    @Volatile
    var importNote = ""
        private set

    /** Import a Playlist (Playlists' first card): a public playlist's link typed or pasted on the keyboard. */
    fun askImport() {
        if (importing.isNotEmpty()) {
            say("Still bringing in “$importing”.")
            return
        }
        type(TextAsk("Playlist link", hint = "A Spotify, YouTube or Deezer playlist's link", doneLabel = "Import") { text ->
            if (text.isNotBlank()) importLink(text.trim())
        })
    }

    /** Brings in the playlist of a link (Spotify, YouTube, Deezer). False when one is already coming in. */
    fun importLink(link: String): Boolean = runImport { hub.readLink(link) }

    /** Brings in a playlist file (M3U, CSV, lines of "Artist - Title"), sent from the phone. */
    fun importFile(name: String, text: String): Boolean = runImport { com.prismtv.core.music.PlaylistImport.file(text, name) }

    /**
     * Reads the list, then finds its songs in the catalogue and makes the person's playlist of them, saying how it
     * goes (a long list takes a minute or two: every 100 songs are said). Playlists are read again when it ends.
     */
    private fun runImport(read: () -> com.prismtv.core.music.ReadList): Boolean {
        if (importing.isNotEmpty()) {
            say("Still bringing in “$importing”.")
            return false
        }
        importing = "the playlist"
        say("Reading the playlist…")
        background {
            // what to say as it goes, said here on the main thread (the import itself runs on an IO thread)
            val news = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
            val result = kotlinx.coroutines.coroutineScope {
                launch { for (words in news) say(words) }
                val r = io {
                    runCatching {
                        val list = read()
                        if (list.total == 0) return@runCatching com.prismtv.core.music.Imported(list.name, "", 0, 0, why = list.why.ifEmpty { "No songs could be read from it." })
                        importing = list.name.ifEmpty { "the playlist" }
                        if (list.songs.isNotEmpty()) news.trySend("Looking for ${list.total} songs of “$importing”…")
                        var said = 0
                        hub.importList(list) { done, all ->
                            if (done - said >= 100 && done < all) {
                                said = done
                                news.trySend("“$importing”: $done of $all songs looked for…")
                            }
                        }
                    }.getOrElse { com.prismtv.core.music.Imported("", "", 0, 0, why = "The playlist could not be read just now.") }
                }
                news.close()
                r
            }
            importing = ""
            val words = when {
                result.found == 0 -> result.why.ifEmpty { "None of its songs could be found." }
                else -> "Imported “${result.name}”: ${result.found} of ${result.total} songs found" +
                    (if (result.cut) " (only its first ${result.total} were read)" else "") + "."
            }
            val noAddons = result.found > 0 && !io { runCatching { hub.eclipse().ready() }.getOrDefault(false) }
            importNote = if (noAddons) "$words Its songs play through Eclipse add-ons: add one in Settings › Media › Eclipse Music add-ons." else words
            say(importNote)
            if (result.found > 0 && screenNow() == Screen.MUSIC && page.section == "playlists") page.reload()
        }
        return true
    }

    /** "Play from…" as the films' source list (the add-on's 0.99.111 page): over the music pages, OK picks, Back none. */
    val sources = MusicSourcesModel()

    /** Debug pictures: the page for [t] with three made-up add-ons, the second playing. */
    fun sampleSources(t: MusicItem) {
        fun s(via: String, q: List<String>, detail: String) = MusicStream("https://music.example/$via", quality = q, via = via, detail = detail)
        sources.open(
            t,
            listOf(
                MusicSourcesModel.Row(s("Sample Hi-Res", listOf(MusicWords.HI_RES), "FLAC  ·  24-bit  ·  96 kHz"), false),
                MusicSourcesModel.Row(s("Sample Atmos", listOf(MusicWords.DOLBY_ATMOS, MusicWords.LOSSLESS_WORD), "E-AC-3 JOC"), true),
                MusicSourcesModel.Row(s("Sample Standard", emptyList(), "AAC  ·  44.1 kHz"), false),
            ),
        ) {}
    }

    /** Play from…: each Eclipse add-on that has the song, with what it sends (Dolby Atmos, Lossless), on its page. */
    private fun playFrom(t: MusicItem, songs: List<MusicItem>) {
        say("Asking your add-ons…")
        background {
            val options = io { runCatching { hub.streamOptions(t) }.getOrDefault(emptyList()) }
            if (options.isEmpty()) {
                say("No other source has this song")
                return@background
            }
            val playing = player.now
            val rows = options.map { s -> MusicSourcesModel.Row(s, playing = playing?.key == t.key && playing.via == s.via) }
            sources.open(t, rows) { s ->
                if (rows.any { it.playing && it.stream === s }) return@open
                val switching = player.now?.key == t.key
                player.playFrom(t, s, songs)
                // on the Music page the song plays in its side bar (as a song pressed there)
                if (!switching && screenNow() != Screen.NOW_PLAYING && screenNow() != Screen.MUSIC) {
                    nowPlaying.open()
                    go(Screen.NOW_PLAYING)
                }
            }
        }
    }

    /** Start Radio: the song (or the artist), then songs like it, as Up Next's autoplay finds them. */
    private fun startRadio(t: MusicItem) {
        say("Making a station…")
        val onPage = screenNow() == Screen.MUSIC
        background {
            val more = io { runCatching { hub.moreLike(t) }.getOrDefault(emptyList()) }
            val songs = (if (t.title.isNotEmpty()) listOf(t) else emptyList()) + more.filter { it.id != t.id }
            if (songs.isEmpty()) {
                say("No station could be made for this.")
                return@background
            }
            playSongs(songs, 0, false, stay = onPage)
        }
    }

    /** Clear Recently Played…: asks first (music_library.ask_clear_history). */
    fun askClearHistory() {
        pop.show(
            listOf(
                PopRow.of("Clear Recently Played") {
                    val n = library.clearHistory()
                    say(if (n == 0) "Nothing was in Recently Played" else "Recently Played cleared")
                    if (screenNow() == Screen.MUSIC) page.reload()
                },
                PopRow("Cancel") {},
            ),
            heading = "Clear Recently Played?",
            note = "Your library and playlists stay.",
        )
    }

    /** A film or a trailer starts: the music stops (one player at a time, as Kodi). */
    fun stopForVideo() = player.stop()

    companion object {
        const val MAX_TRAIL = 12
        const val LYRICS_TIMING = AndroidCatalogue.LYRICS_TIMING

        /** Lyrics timing's value (milliseconds earlier) in seconds; 0 for anything else. */
        fun lyricsLead(stored: String): Double = (stored.trim().toIntOrNull() ?: 0).coerceIn(-3000, 3000) / 1000.0
    }
}
