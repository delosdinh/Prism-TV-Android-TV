package com.prismtv.tv.phone

import com.prismtv.core.accounts.Accounts
import com.prismtv.core.accounts.Check
import com.prismtv.core.accounts.MediaServer
import com.prismtv.core.accounts.Poll
import com.prismtv.core.accounts.Simkl
import com.prismtv.core.accounts.Sync
import com.prismtv.core.accounts.Trakt
import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.HomeLayout
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.RowChoice
import com.prismtv.core.browse.Title
import com.prismtv.core.live.Channel
import com.prismtv.core.live.Guide
import com.prismtv.core.live.LiveTv
import com.prismtv.core.looks.OwnFonts
import com.prismtv.core.net.bool
import com.prismtv.core.net.int
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.phone.LinkLists
import com.prismtv.core.phone.PhoneAnswer
import com.prismtv.core.phone.PhoneJson
import com.prismtv.core.phone.PhoneLink
import com.prismtv.core.phone.PhoneRequest
import com.prismtv.core.phone.PhoneSettings
import com.prismtv.core.phone.obj
import com.prismtv.core.settings.Backup
import com.prismtv.core.settings.KeysFile
import com.prismtv.core.settings.SettingsStore
import com.prismtv.core.sources.Source
import com.prismtv.core.sync.MediaRef
import com.prismtv.core.sync.ViewingStats
import com.prismtv.core.sync.Watched
import com.prismtv.tv.accounts.AccountsModel
import com.prismtv.tv.accounts.Service
import com.prismtv.tv.sources.PlayItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

/** What the phone app does on the TV and reads from it: AppGraph's side ([PhoneApi] calls the actions on [PhoneApi.main]). */
interface PhoneTv {
    val store: SettingsStore
    val accounts: AccountsModel
    val accountsData: Accounts

    fun feed(): Feed

    /** A hub's rows as the TV's Home has them loaded, or null (then the phone loads them itself). */
    fun homeFeed(hub: String): com.prismtv.core.browse.HubFeed? = null

    /** Prism TV is on the TV's screen (not behind another app or the screensaver). */
    val shown: Boolean get() = true

    /**
     * Brings Prism TV forward (the screensaver ended) for something the phone does on the screen, and waits until it
     * shows: false when it couldn't come forward.
     */
    suspend fun toFront(): Boolean = shown

    /** Watch here: a source's film opened for the phone's own player; null where there is none (tests). */
    val watchHere: com.prismtv.core.watch.WatchHere? get() = null

    /**
     * Where Watch here starts [p]: this box's own place in ms, else (0, an account's place in per cent, 2 to 92), else
     * (0, 0). Blocking.
     */
    fun watchPlace(p: com.prismtv.core.play.Playing): Pair<Long, Double> = 0L to 0.0

    /**
     * Watch here's progress from the phone's player, as the TV's player reports its own: the place kept on the box (Play
     * on the TV resumes there) and the accounts told on "start", "pause" and "stop" ("tick" keeps the place only).
     * Blocking, network.
     */
    fun watchProgress(p: com.prismtv.core.play.Playing, what: String, atMs: Long, ofMs: Long) = Unit

    /** The viewer's languages (ISO 639-1), best first (Settings › Language): Watch here's first sound. */
    fun watchLanguages(): List<String> = emptyList()

    /**
     * Watch here's subtitles for [p]: the ones the TV's player would load from your subtitle add-ons, as (language,
     * name, text). Empty when subtitles are off. Network.
     */
    suspend fun watchSubtitles(p: PlayItem): List<Triple<String, String, String>> = emptyList()

    /** The watch history as kept (no network): the show sheets' ticks. */
    fun watched(): Watched

    suspend fun stats(): ViewingStats?

    /** Live TV's channels and guide (blocking; what is kept, read again behind it when old). */
    fun channels(): List<Channel>
    fun guide(): Guide?

    /** A connection's check (network), TMDb's included. */
    fun check(id: String): Check

    /** The add-ons' sources for [p], best first (network). */
    suspend fun sources(p: PlayItem): List<Source>

    // the main thread's
    fun open(t: Title)
    fun play(kind: Kind, tmdb: Int, season: Int?, episode: Int?, resume: Boolean)
    fun playSource(p: PlayItem, list: List<Source>, at: Int, language: String)
    fun playChannel(ch: Channel)
    /** The keyboard on the TV now: open, its text (empty for a password) and its title; null when none is open. */
    fun keyboard(): Triple<Boolean, String, String>?
    fun type(text: String, done: Boolean)
    /** Settings changed (Home rows, a hub, a switch): the TV follows. */
    fun settingsChanged()

    /** Your own font files on this box (Settings › Appearance › Font); null where they can't be kept. */
    val ownFonts: OwnFonts? get() = null

    /** Font files came or went: the TV's font follows. */
    fun fontsChanged() = Unit
    /** A key, a sign-in or a sync choice changed: the Accounts page and Home follow. */
    fun accountsChanged()

    /** A list of links changed on the phone ([LinkLists]): what reads it reads it again. */
    fun linksChanged(id: String) = Unit

    /** An add-on's own name, where the TV has read its manifest ("" when not, or for a plain link). */
    fun linkName(link: String): String = ""

    /** The version installed (written into a backup). */
    val versionName: String

    /** The app's log with its private parts masked (Share the log); blocking. */
    fun maskedLog(): String = "The log could not be read."

    /** Rows from the collections and the person's add-ons, as Edit Home's Add a Row lists them (blocking, network). */
    fun rowChoices(): List<RowChoice> = emptyList()

    // -- Prism TV on the phone (Trung, 21 Dec 2026: "a clone of the actual app")

    /**
     * A key from the phone's remote, on the main thread: "up", "down", "left", "right", "ok", "back", "menu",
     * "playpause", "hold" (OK held: a card's menu) and "home" (Prism TV's Home). Only Prism TV's own screens take it.
     */
    fun key(name: String) = Unit

    /** The box's volume from the phone: 1 up, -1 down, 0 mute or unmute. False where it can't. */
    fun volume(step: Int): Boolean = false

    /** What the TV plays now and what is on its screen (main thread). */
    fun now(): com.prismtv.core.phone.PhoneNow = com.prismtv.core.phone.PhoneNow()

    /**
     * The phone's Now Playing buttons, on the main thread: "toggle", "back" and "forward" (10 s), "seek" (to [seconds]),
     * "stop", "next" (the next episode, the next song) and "previous" (a song).
     */
    fun control(what: String, seconds: Double) = Unit

    /** Where Play starts for a film or a show (Resume, the episode a show goes on with); blocking, network. */
    fun target(kind: Kind, tmdb: Int): com.prismtv.core.sync.PlayTarget? = null

    /** Make Your Own's questions (genres, services, people, studios, a list's name): as the TV's builder asks them. */
    val rowFinder: com.prismtv.tv.edit.RowFinder get() = object : com.prismtv.tv.edit.RowFinder {}

    /** A made row's first titles, for the phone's preview (network; throws with words when a list needs a key). */
    suspend fun madeRow(q: com.prismtv.core.browse.RowQuery): List<Title> = emptyList()

    /** The Music hub (its sources, library, player and pages), for the phone's Music tab; null where there is none. */
    val music: com.prismtv.tv.music.MusicPages? get() = null

    /** A film, an episode or a channel plays on the TV now (songs from the phone wait for it to end). */
    fun videoPlaying(): Boolean = false
}

/**
 * The phone app's answers (the add-on's phone.py), for its page (core resources phone/phone.html): Home's rows, Search,
 * a show's seasons, sources, Live TV, Rows, Settings with the Accounts cards, the viewing stats, and typing into the
 * keyboard on the TV. Nothing typed, pasted or signed in with is logged or answered back (a password's text never).
 */
class PhoneApi(
    private val tv: PhoneTv,
    /** The TV's own thread, for anything that changes what is on the screen. */
    private val main: CoroutineContext,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun handle(r: PhoneRequest): PhoneAnswer = runBlocking { route(r) }

    private fun ok(j: JsonObject) = PhoneAnswer.json(j.toString())

    private fun body(r: PhoneRequest): JsonObject = parseJson(String(r.body, Charsets.UTF_8)) as? JsonObject ?: JsonObject(emptyMap())

    private suspend fun <T> onMain(f: () -> T): T = withContext(main) { f() }

    private suspend fun route(r: PhoneRequest): PhoneAnswer {
        if (r.method == "GET") return when (r.route) {
            "", "index.html" -> PhoneAnswer.html(page())
            "backup" -> backup()
            // the app's log, masked on the box (the add-on's sharelog): the phone saves it or sends it on
            "log" -> PhoneAnswer(200, "text/plain; charset=utf-8", withContext(Dispatchers.IO) { tv.maskedLog() }.toByteArray(), "prismtv-masked.log")
            "api/keyboard" -> ok(keyboard())
            "api/hubs" -> ok(hubs())
            "api/addable" -> ok(PhoneJson.addable(layout(), r.q("hub"), withContext(Dispatchers.IO) { runCatching { tv.rowChoices() }.getOrDefault(emptyList()) }))
            "api/row" -> ok(row(r.q("hub"), r.q("index").toIntOrNull() ?: -1))
            "api/stats" -> ok(PhoneJson.stats(runCatching { tv.stats() }.getOrNull()))
            "api/tvsettings" -> ok(PhoneSettings.page { tv.store[it] })
            "api/accounts" -> ok(accounts())
            "api/sources" -> ok(sources(r))
            "api/signin" -> ok(flow(r.q("service")))
            "api/search" -> ok(search(r.q("q")))
            "api/person" -> ok(person(r.q("id").toIntOrNull() ?: 0))
            "api/show" -> ok(show(r.q("tmdb").toIntOrNull() ?: 0))
            "api/season" -> ok(season(r.q("tmdb").toIntOrNull() ?: 0, r.q("season").toIntOrNull() ?: 1))
            "api/live" -> ok(live(r.q("group")))
            "api/spotlight" -> ok(spotlight(r.q("hub")))
            "api/title" -> ok(titlePage(r.q("kind"), r.q("tmdb").toIntOrNull() ?: 0))
            "api/now" -> ok(onMain { tv.now() }.toJson())
            "api/status" -> ok(obj("services" to emptyList<Any>(), "checked" to ""))
            "api/builder" -> ok(builder(r.q("media")))
            "api/people" -> ok(found(r.q("q"), people = true))
            "api/studios" -> ok(found(r.q("q"), people = false))
            "api/fonts" -> ok(fonts())
            "api/links" -> ok(linkLists())
            else -> if (r.route.startsWith("api/music/")) music.get(r.route.removePrefix("api/music/"), r)?.let(::ok) ?: PhoneAnswer.NOT_FOUND
                else PhoneAnswer.NOT_FOUND
        }
        // a font file comes as it is, not as JSON
        if (r.route == "api/font") return ok(font(r.q("name"), r.body))
        val b = body(r)
        // what changes the TV's screen brings Prism TV forward first (the phone app runs on behind the screensaver)
        if ((r.route in SCREEN_ROUTES || (r.route == "api/control" && onMain { tv.now() }.kind.let { it != "music" && it != "none" })) && !tv.toFront()) {
            return ok(obj("ok" to false, "error" to NOT_FORWARD, "why" to NOT_FORWARD))
        }
        return when (r.route) {
            "api/type" -> ok(type(b))
            "api/rows" -> ok(edit(PhoneJson.rowsOp(layout(), b)))
            "api/preview" -> ok(preview(b))
            "api/add" -> ok(edit(withContext(Dispatchers.IO) { PhoneJson.add(layout(), b) { runCatching { tv.rowChoices() }.getOrDefault(emptyList()) } }))
            "api/hub" -> ok(hubOn(b))
            "api/play" -> ok(play(b))
            "api/play_source" -> ok(playSource(b))
            "api/watch" -> ok(watchHere(b))
            "api/watch_progress" -> ok(watchProgress(b))
            "api/watch_error" -> ok(watchError(b))
            "api/channel" -> ok(channel(b))
            "api/remote" -> ok(remote(b))
            "api/volume" -> ok(obj("ok" to onMain { tv.volume(b["step"].str.toIntOrNull() ?: 0) }))
            "api/control" -> ok(control(b))
            "api/tvsetting" -> ok(tvSetting(b))
            "api/account" -> ok(account(b))
            "api/server" -> ok(server(b))
            "api/signin" -> ok(startSignIn(b["service"].str))
            "api/keys" -> ok(keys(b))
            "api/keys_file" -> ok(keysFile(b["text"].str))
            "api/check" -> ok(obj())
            "api/restore" -> ok(restore(b))
            "api/fonts_clear" -> ok(fontsClear())
            "api/links" -> ok(linkChange(b))
            else -> if (r.route.startsWith("api/music/")) music.post(r.route.removePrefix("api/music/"), b)?.let(::ok) ?: PhoneAnswer.NOT_FOUND
                else PhoneAnswer.NOT_FOUND
        }
    }

    /** The Music tab's answers ([PhoneMusic]). */
    private val music = PhoneMusic(tv, main)

    private fun page(): String = PhoneApi::class.java.getResourceAsStream("/phone/phone.html")?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?: "<p>The phone app’s page is missing.</p>"

    // ------------------------------------------------------------------------------------------- typing

    private suspend fun keyboard(): JsonObject = onMain {
        val k = tv.keyboard() ?: return@onMain obj("open" to false)
        obj("open" to k.first, "text" to k.second, "title" to k.third)
    }

    private suspend fun type(b: JsonObject): JsonObject {
        val text = b["text"].str.take(500)
        val done = PhoneLink.truthy(b["done"])
        return onMain {
            tv.type(text, done)
            obj("open" to ((tv.keyboard()?.first ?: false) && !done))
        }
    }

    // --------------------------------------------------------------------------------------------- rows

    private fun layout() = HomeLayout.read(tv.store[HomeLayout.ID])

    private fun hubs(): JsonObject = PhoneJson.hubs(layout()) { tv.store["hub_$it"] != "false" }

    private suspend fun edit(changed: Map<String, List<com.prismtv.core.browse.RowSpec>>?): JsonObject {
        if (changed != null) onMain {
            tv.store[HomeLayout.ID] = HomeLayout.write(changed)
            rowsKept.clear()
            tv.settingsChanged()
        }
        return hubs()
    }

    private suspend fun hubOn(b: JsonObject): JsonObject {
        val hub = b["hub"].str
        if (hub in HomeLayout.HUBS && hub != "watch") onMain {
            tv.store["hub_$hub"] = PhoneLink.truthy(b["enabled"]).toString()
            tv.settingsChanged()
        }
        return hubs()
    }

    /** Each hub's Spotlight and rows as last asked, for a couple of minutes: the phone asks for its rows one by one. */
    private val rowsKept = ConcurrentHashMap<String, Pair<Long, com.prismtv.core.browse.HubFeed>>()

    /** One ask of a hub at a time (Spotlight and the first rows come together as the page opens). */
    private val hubGate = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    private suspend fun hubFeed(hub: String): com.prismtv.core.browse.HubFeed {
        val gate = hubGate.computeIfAbsent(hub) { kotlinx.coroutines.sync.Mutex() }
        gate.lock()
        try {
            val now = clock()
            rowsKept[hub]?.takeIf { now - it.first < ROWS_KEPT_MS }?.let { return it.second }
            // the TV's own copy when Home has it: loading a hub again for the phone cost the Shield ~200 MB at once
            // (22 Dec 2026, "Memory: ... on phone")
            val feed = tv.homeFeed(hub)
                ?: com.prismtv.core.diag.Busy.run("phone: load a hub") { runCatching { tv.feed().hub(hub) }.getOrDefault(com.prismtv.core.browse.HubFeed(emptyList(), emptyList())) }
            rowsKept[hub] = now to feed
            return feed
        } finally {
            gate.unlock()
        }
    }

    private suspend fun row(hub: String, index: Int): JsonObject {
        val spec = layout()[hub]?.getOrNull(index) ?: return obj("items" to emptyList<Any>())
        val titles = hubFeed(hub).rows.firstOrNull { it.spec.uid == spec.uid }?.titles.orEmpty()
        return obj("title" to spec.title, "items" to titles.take(40).map(PhoneJson::card))
    }

    /** A hub's Spotlight, as the top of its page on the TV. */
    private suspend fun spotlight(hub: String): JsonObject {
        val spots = hubFeed(hub.ifEmpty { "watch" }).spotlight.filter { it.kind == Kind.MOVIE || it.kind == Kind.TV }
        val withLogos = runCatching { tv.feed().logos(spots.take(8)) }.getOrDefault(spots.take(8))
        return obj("items" to withLogos.map(com.prismtv.core.phone.PhonePages::spot))
    }

    /** A film's or a show's page on the phone (as the TV's title page). */
    private suspend fun titlePage(kind: String, tmdb: Int): JsonObject {
        val k = if (kind == "tv" || kind == "episode") Kind.TV else Kind.MOVIE
        val d = details(k, tmdb) ?: return obj("error" to "Couldn’t load this title.")
        val aim = withContext(Dispatchers.IO) { runCatching { tv.target(k, tmdb) }.getOrNull() }
        val withLogo = if (d.logo.isEmpty()) runCatching { tv.feed().logos(listOf(d)).firstOrNull() }.getOrNull() ?: d else d
        return com.prismtv.core.phone.PhonePages.title(withLogo, aim, if (k == Kind.TV) seen(tmdb) else emptySet())
    }

    // ------------------------------------------------------------------------------------- the remote

    private suspend fun remote(b: JsonObject): JsonObject {
        val key = b["key"].str
        if (key !in REMOTE_KEYS) return obj("ok" to false)
        onMain { tv.key(key) }
        return obj("ok" to true)
    }

    private suspend fun control(b: JsonObject): JsonObject {
        val what = b["do"].str
        if (what !in CONTROLS) return obj("ok" to false)
        val seconds = b["seconds"].str.toDoubleOrNull() ?: 0.0
        return onMain {
            tv.control(what, seconds)
            tv.now().toJson()
        }
    }

    // ------------------------------------------------------------------------------------ Make Your Own

    /** The builder's choices for films or shows (phone._builder). */
    private suspend fun builder(media: String): JsonObject = withContext(Dispatchers.IO) {
        val kind = if (media == "tv") Kind.TV else Kind.MOVIE
        val f = tv.rowFinder
        obj(
            "genres" to runCatching { f.genres(kind) }.getOrDefault(emptyList()).map { (id, name) -> obj("id" to id, "name" to name) },
            "providers" to runCatching { f.providers(kind).take(40) }.getOrDefault(emptyList()).map { (id, name) -> obj("id" to id, "name" to name) },
            "languages" to com.prismtv.core.browse.CustomRows.LANGUAGES.map { listOf(it.first, it.second) },
            "decades" to com.prismtv.core.browse.CustomRows.DECADES,
            "ratings" to com.prismtv.core.browse.CustomRows.RATINGS,
            "sorts" to com.prismtv.core.browse.CustomRows.SORTS.map { listOf(it.first, it.second) },
        )
    }

    private suspend fun found(text: String, people: Boolean): JsonObject = withContext(Dispatchers.IO) {
        val t = text.trim()
        val list = if (t.length < 2) emptyList() else runCatching { if (people) tv.rowFinder.people(t) else tv.rowFinder.studios(t) }.getOrDefault(emptyList())
        obj("results" to list.map { (id, name, sub) -> obj("id" to id, "name" to name, "sub" to sub) })
    }

    /** A made row's name and first titles as the phone builds it (phone._preview); q back tidied, or null. */
    private suspend fun preview(b: JsonObject): JsonObject {
        var q = com.prismtv.core.browse.CustomRows.fromJson(b["q"]) ?: return obj("title" to "", "items" to emptyList<Any>(), "q" to null)
        if (q.type == "list" && q.name.isEmpty()) q = q.copy(name = withContext(Dispatchers.IO) { runCatching { tv.rowFinder.listName(q.url) }.getOrDefault("") })
        val title = com.prismtv.core.browse.CustomRows.describe(q)
        val back = com.prismtv.core.browse.CustomRows.toJson(q)
        return try {
            obj("title" to title, "items" to tv.madeRow(q).take(20).map(PhoneJson::card), "q" to back)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            obj("title" to title, "items" to emptyList<Any>(), "q" to back, "error" to (e.message ?: "That row can’t be read right now"))
        }
    }

    // ----------------------------------------------------------------------------------------- browsing

    private suspend fun search(text: String): JsonObject {
        val q = text.trim()
        if (q.length < 2) return obj("movies" to emptyList<Any>(), "shows" to emptyList<Any>(), "people" to emptyList<Any>())
        val found = runCatching { tv.feed().search(q) }.getOrNull() ?: com.prismtv.core.browse.Found.NONE
        return obj(
            "movies" to found.movies.take(30).map(PhoneJson::card),
            "shows" to found.shows.take(30).map(PhoneJson::card),
            "people" to found.people.take(12).map { obj("id" to it.tmdb, "name" to it.title, "role" to it.known.ifEmpty { it.role }, "photo" to PhoneJson.small(it.poster, "w185")) },
        )
    }

    private suspend fun person(id: Int): JsonObject {
        val p = runCatching { tv.feed().person(Title(Kind.PERSON, tmdb = id, title = "")) }.getOrNull()
            ?: return obj("name" to "", "line" to "", "movies" to emptyList<Any>(), "shows" to emptyList<Any>())
        return obj("name" to p.name, "line" to p.line, "movies" to p.movies.map(PhoneJson::card), "shows" to p.shows.map(PhoneJson::card))
    }

    private fun seen(tmdb: Int): Set<Pair<Int, Int>> = runCatching {
        val key = MediaRef.ep(mapOf("tmdb" to tmdb), 1, 1)?.showKey() ?: return emptySet()
        tv.watched().episodes[key]?.keys.orEmpty()
    }.getOrDefault(emptySet())

    private suspend fun details(kind: Kind, tmdb: Int): Title? =
        if (tmdb <= 0) null else runCatching { tv.feed().details(Title(kind, tmdb = tmdb, title = "")) }.getOrNull()

    /** A show's seasons for the phone's show sheet (phone._show). */
    private suspend fun show(tmdb: Int): JsonObject {
        val d = details(Kind.TV, tmdb) ?: return obj("title" to "", "seasons" to emptyList<Any>())
        val seen = seen(tmdb)
        return obj(
            "title" to d.title, "plot" to d.plot, "art" to PhoneJson.small(d.fanart, "w780"), "year" to (d.year?.toString() ?: ""),
            "seasons" to d.seasonList.filter { it.episodes > 0 }.sortedWith(compareBy({ it.number == 0 }, { it.number })).map { s ->
                obj("number" to s.number, "name" to s.name.ifEmpty { if (s.number == 0) "Specials" else "Season ${s.number}" }, "episodes" to s.episodes,
                    "watched" to seen.count { it.first == s.number })
            },
            "open" to "prism://title?kind=tv&tmdb=$tmdb",
            "play" to "prism://play?kind=tv&tmdb=$tmdb",
        )
    }

    private suspend fun season(tmdb: Int, number: Int): JsonObject {
        val d = details(Kind.TV, tmdb) ?: return obj("episodes" to emptyList<Any>())
        val seen = seen(tmdb)
        val eps = runCatching { tv.feed().episodes(d, number) }.getOrDefault(emptyList())
        return obj("episodes" to eps.map { e ->
            val s = e.season ?: number
            val n = e.episode ?: 0
            obj("season" to s, "episode" to n, "title" to e.title.ifEmpty { "Episode $n" }, "plot" to e.plot, "air" to e.airDate,
                "runtime" to e.runtime, "still" to PhoneJson.small(e.still, "w300"), "watched" to ((s to n) in seen))
        })
    }

    /** Play on TV, Open on TV (a card's link or a sheet's button). */
    private suspend fun play(b: JsonObject): JsonObject {
        val t = PhoneLink.read(b["url"].str) ?: return obj("ok" to false)
        when (t.action) {
            "play" -> onMain { tv.play(t.kind, t.tmdb, t.season, t.episode, t.resume) }
            "person" -> onMain { tv.open(Title(Kind.PERSON, tmdb = t.tmdb, title = "")) }
            else -> {
                val d = details(if (t.kind == Kind.EPISODE) Kind.TV else t.kind, t.tmdb) ?: return obj("ok" to false)
                onMain { tv.open(d) }
            }
        }
        return obj("ok" to true)
    }

    // ------------------------------------------------------------------------------------------ sources

    private class Picks(val item: PlayItem, val list: List<Source>)

    @Volatile private var picks: Picks? = null

    /** The source list for a title on the phone: best first, as the TV orders them (phone._sources). */
    private suspend fun sources(r: PhoneRequest): JsonObject {
        val kind = r.q("kind")
        val tmdb = r.q("tmdb").toIntOrNull() ?: 0
        val episode = kind == "episode"
        val d = details(if (episode) Kind.TV else Kind.MOVIE, tmdb) ?: return obj("error" to "Couldn’t load this title.")
        val item = if (episode) {
            val s = r.q("season").toIntOrNull() ?: 1
            val n = r.q("episode").toIntOrNull() ?: 1
            val ep = runCatching { tv.feed().episodes(d, s).firstOrNull { it.episode == n } }.getOrNull()
            PlayItem(d, s, n, ep?.title.orEmpty(), ep?.still.orEmpty(), episodePlot = ep?.plot.orEmpty())
        } else PlayItem(d)
        if (d.imdb.isEmpty()) return obj("error" to "This title has no IMDb number, so the add-ons can’t be asked.")
        val list = runCatching { tv.sources(item) }.getOrDefault(emptyList())
        if (list.isEmpty() && tv.store["addon_links"].isBlank() && !tv.accountsData.signedIn("nuvio") && !tv.accountsData.signedIn("stremio")) {
            return obj("error" to "No add-ons to search yet: sign in to Nuvio or add an add-on link.")
        }
        picks = Picks(item, list)
        val second = tv.store["lang_second"].takeIf { it.isNotEmpty() && it != "none" }.orEmpty()
        return obj(
            "title" to d.title,
            "subtitle" to if (episode) "S${item.season} E${item.episode} · ${item.episodeName}" else (d.year?.toString() ?: ""),
            "second" to (com.prismtv.core.sources.Languages.NAMES[second] ?: ""),
            "second_code" to second,
            "sources" to list.take(80).mapIndexed { n, s ->
                obj(
                    "id" to n.toString(), "quality" to if (s.resolution > 0) s.pill else "", "size" to s.size,
                    "tags" to s.chips.take(6).map { c -> obj("label" to c.label, "bg" to "#%06X".format(c.colour and 0xFFFFFFL), "dark" to c.dark) },
                    "status" to s.status, "cached" to s.cached, "release" to s.release.take(120), "addon" to s.stream.addon,
                    "second" to (second.isNotEmpty() && second in s.langs),
                )
            },
        )
    }

    private suspend fun playSource(b: JsonObject): JsonObject {
        val p = picks ?: return obj("ok" to false)
        val at = b["id"].str.toIntOrNull()?.takeIf { it in p.list.indices } ?: return obj("ok" to false)
        onMain { tv.playSource(p.item, p.list, at, b["lang"].str) }
        return obj("ok" to true)
    }

    /**
     * Watch here: the source opened for the phone (stage 3). A file the phone plays as it is comes back as its own link;
     * an MKV comes back as the box's playlist, which the box makes from the file as the phone plays it. The link goes to
     * the phone sealed and is never logged.
     */
    private suspend fun watchHere(b: JsonObject): JsonObject {
        val w = tv.watchHere ?: return obj("ok" to false, "error" to "Watch here isn’t on this box.")
        val p = picks ?: return obj("ok" to false, "error" to "Open the sources again.")
        val at = b["id"].str.toIntOrNull()?.takeIf { it in p.list.indices } ?: return obj("ok" to false, "error" to "Open the sources again.")
        val s = p.list[at].stream
        if (!s.url.startsWith("http://") && !s.url.startsWith("https://")) {
            return obj("ok" to false, "error" to "This source isn’t a web link (a torrent with no debrid service), so the phone can’t play it. Try another.")
        }
        val d = p.item.title
        // the subtitles are looked for while the file opens (the add-ons can take seconds; an HLS film's playlist must
        // name them before the phone reads it)
        // (for another app only: no subtitles, no place, no progress)
        val forApp = b["app"].bool == true
        val subsJob = scope.async {
            if (forApp) emptyList()
            else kotlinx.coroutines.withTimeoutOrNull(SUBS_WAIT_MS) { runCatching { tv.watchSubtitles(p.item) }.getOrDefault(emptyList()) }
        }
        val o = withContext(Dispatchers.IO) { w.open(s.url, s.headers, runCatching { tv.watchLanguages() }.getOrDefault(emptyList())) }
        val film = (o as? com.prismtv.core.watch.WatchHere.Opened.Repackaged)?.path ?: ""
        val subs = if (o is com.prismtv.core.watch.WatchHere.Opened.No) { subsJob.cancel(); emptyList() } else {
            val found = subsJob.await().orEmpty()
            withContext(Dispatchers.Default) {
                w.subtitles(found.mapNotNull { (lang, name, text) ->
                    com.prismtv.core.watch.Vtt.of(text, com.prismtv.core.play.AddonSubtitles.kind(text))?.let { Triple(lang, name, it) }
                }, film)
            }
        }
        // where it was stopped (this box's place, else an account's), and a mark the phone's progress comes back with
        val tracked = !forApp && p.item.tracked && o !is com.prismtv.core.watch.WatchHere.Opened.No
        val place = if (tracked) withContext(Dispatchers.IO) { runCatching { tv.watchPlace(p.item.playing) }.getOrDefault(0L to 0.0) } else 0L to 0.0
        val mark = if (tracked) (++watchMarks).toString() else ""
        if (tracked) watching = Watching(mark, p.item)
        // the whole file for another app on the phone (Open in Another App: Infuse, VLC), and its name for Infuse
        val head = obj(
            "title" to d.title,
            "subtitle" to if (p.item.season != null) "S${p.item.season} E${p.item.episode} · ${p.item.episodeName}" else (d.year?.toString() ?: ""),
            "poster" to p.item.still.ifEmpty { d.fanart.ifEmpty { d.landscape } },
            "external" to o.external,
            "filename" to s.filename.ifEmpty { s.url.substringBefore('?').substringAfterLast('/') }.take(200),
            "watch" to mark, "start" to place.first / 1000.0, "percent" to place.second,
            // a film played as it is shows them as the page's tracks; an HLS film's playlist names them itself
            "subs" to if (film.isNotEmpty()) emptyList() else subs.map { obj("src" to it.path, "lang" to it.language, "label" to it.label) },
        )
        return when (o) {
            is com.prismtv.core.watch.WatchHere.Opened.Direct -> JsonObject(head + obj("ok" to true, "url" to o.url, "boxed" to o.url.startsWith("/")))
            is com.prismtv.core.watch.WatchHere.Opened.Repackaged -> JsonObject(
                head + obj("ok" to true, "url" to o.path, "boxed" to true, "sounds" to o.sounds, "left" to o.left, "seconds" to o.durationNs / 1_000_000_000L),
            )
            is com.prismtv.core.watch.WatchHere.Opened.No -> JsonObject(head + obj("ok" to false, "error" to o.why))
        }
    }

    /** The film or episode the phone's player has open (Watch here), by the mark its progress comes back with. */
    private class Watching(val mark: String, val item: PlayItem) {
        var said = ""
    }

    @Volatile private var watching: Watching? = null
    private var watchMarks = 0
    /** The phone's player gave up: its error goes into the box's log (Help › Send log), with no link in it. */
    private fun watchError(b: JsonObject): JsonObject {
        tv.watchHere?.phoneSaid(b["code"].str.toIntOrNull() ?: 0, b["message"].str)
        return obj("ok" to true)
    }

    /**
     * The phone's player says where it is: "start" (playing), "pause", "stop" (Done, or the end), "tick" (every half
     * minute while it plays). [what] at [at] of [of] seconds; the same start, pause or stop twice in a row counts once.
     */
    private suspend fun watchProgress(b: JsonObject): JsonObject {
        val w = watching?.takeIf { it.mark.isNotEmpty() && it.mark == b["watch"].str } ?: return obj("ok" to false)
        val what = b["what"].str.takeIf { it in PROGRESS_WORDS } ?: return obj("ok" to false)
        if (what != "tick") {
            if (what == w.said) return obj("ok" to true)
            w.said = what
        }
        val at = ((b["at"].str.toDoubleOrNull() ?: 0.0) * 1000).toLong().coerceAtLeast(0L)
        val of = ((b["of"].str.toDoubleOrNull() ?: 0.0) * 1000).toLong().coerceAtLeast(0L)
        withContext(Dispatchers.IO) { runCatching { tv.watchProgress(w.item.playing, what, at.coerceAtMost(of), of) } }
        return obj("ok" to true)
    }

    // ------------------------------------------------------------------------------------------ live TV

    /** Groups, recently watched and one group's channels with what is on now (phone._live). */
    private suspend fun live(group: String): JsonObject = withContext(Dispatchers.IO) {
        val chans = runCatching { tv.channels() }.getOrDefault(emptyList())
        if (chans.isEmpty()) return@withContext obj("groups" to emptyList<Any>(), "channels" to emptyList<Any>(), "recent" to emptyList<Any>())
        val names = chans.map { it.group }.filter { it.isNotEmpty() }.distinct().ifEmpty { listOf("") }
        val guide = runCatching { tv.guide() }.getOrNull()
        val now = clock() / 1000
        fun card(ch: Channel): JsonObject {
            val (on, next) = guide?.nowNext(ch.tvgId, now) ?: (null to null)
            return obj("id" to ch.id, "name" to ch.name, "logo" to ch.logo.ifEmpty { ch.art }, "now" to (on?.title ?: ""), "next" to (next?.title ?: ""), "group" to ch.group)
        }
        val pick = group.takeIf { it in names } ?: names.first()
        val byId = chans.associateBy { it.id }
        obj(
            "groups" to names, "group" to pick,
            "recent" to LiveTv.ids(tv.store[LiveTv.RECENT]).mapNotNull { byId[it] }.take(12).map(::card),
            "channels" to chans.filter { it.group == pick || (pick.isEmpty() && it.group.isEmpty()) }.take(400).map(::card),
        )
    }

    private suspend fun channel(b: JsonObject): JsonObject {
        val id = b["id"].str
        val ch = withContext(Dispatchers.IO) { runCatching { tv.channels() }.getOrDefault(emptyList()) }.firstOrNull { it.id == id } ?: return obj("ok" to false)
        onMain { tv.playChannel(ch) }
        return obj("ok" to true)
    }

    // ----------------------------------------------------------------------------------------- settings

    // ----------------------------------------------------------------------------------------- your own fonts

    /** The eight font files and which are here, with Settings › Font's choice and what is drawn. */
    private fun fonts(): JsonObject {
        val f = tv.ownFonts ?: return obj("can" to false, "slots" to emptyList<Any>())
        val have = f.present()
        return obj(
            "can" to true,
            "slots" to OwnFonts.SLOTS.map { id -> obj("id" to id, "name" to OwnFonts.NAMES[id], "have" to (id in have), "kb" to ((have[id]?.length() ?: 0L) / 1024)) },
            "choice" to tv.store[OwnFonts.ID],
            "drawn" to OwnFonts.drawWith(tv.store[OwnFonts.ID], f.ready),
        )
    }

    /**
     * One font file from the phone, kept by its name's slot. The first time the set can draw, Settings › Font turns to
     * it (as the add-on chooses the font add-on's set once it is installed).
     */
    private suspend fun font(name: String, bytes: ByteArray): JsonObject {
        val f = tv.ownFonts ?: return obj("ok" to false, "error" to "This box can’t keep font files.")
        val wasReady = f.ready
        val got = withContext(Dispatchers.IO) { f.save(name, bytes) }
        if (got.slot == null) return obj("ok" to false, "error" to got.error)
        onMain {
            if (!wasReady && f.ready) tv.store[OwnFonts.ID] = OwnFonts.OWN
            tv.fontsChanged()
            tv.settingsChanged()
        }
        return obj("ok" to true, "slot" to got.slot, "name" to OwnFonts.NAMES[got.slot], "fonts" to fonts())
    }

    /** Takes every font file away; Settings › Font goes back to Inter when it was on them. */
    private suspend fun fontsClear(): JsonObject {
        val f = tv.ownFonts ?: return obj("ok" to false)
        withContext(Dispatchers.IO) { f.clear() }
        onMain {
            if (tv.store[OwnFonts.ID] == OwnFonts.OWN) tv.store[OwnFonts.ID] = OwnFonts.INTER
            tv.fontsChanged()
            tv.settingsChanged()
        }
        return obj("ok" to true, "fonts" to fonts())
    }

    private suspend fun tvSetting(b: JsonObject): JsonObject = onMain {
        PhoneSettings.change(b) { id, v -> tv.store[id] = v }.also { if (it["ok"].bool == true) tv.settingsChanged() }
    }

    // ----------------------------------------------------------------------------------------- accounts

    private fun service(id: String): Service? = AccountsModel.SERVICES.firstOrNull { it.id == id }

    private fun has(id: String) = tv.store[id].isNotBlank()

    /** A card on the phone (accounts.phone_cards): its words, and what can be done there. */
    private fun card(s: Service, said: String = ""): JsonObject {
        val a = tv.accountsData
        val (on, line) = tv.accounts.state(s)
        val signed = a.signedIn(s.id)
        val needsId = (s.id == "trakt" && !has(Trakt.CLIENT_ID)) || (s.id == "simkl" && !has(Simkl.CLIENT_ID))
        val canSignIn = s.id in AccountsModel.SIGN_INS && s.id !in SERVERS && !signed && (s.id != "nuvio" || a.nuvio.usable())
        val keys = AccountsModel.KEYS[s.id].orEmpty().filter { k ->
            when (k.id) {
                Trakt.CLIENT_SECRET -> has(k.id) || has(Trakt.CLIENT_ID)
                "nuvio_anon" -> has(k.id) || has("nuvio_url")
                else -> true
            }
        }
        val toggles = buildList {
            if (s.id in setOf("nuvio", "stremio") && signed) {
                add(obj("label" to "Use its add-ons", "on" to (tv.store["${s.id}_addons"].ifEmpty { "true" } == "true"), "do" to "addons"))
            }
            if (s.tracker && signed && a.sync.mainId != s.id) add(obj("label" to "Send my progress here", "on" to (tv.store["send_${s.id}"] == "true"), "do" to "send"))
        }
        return obj(
            "id" to s.id, "name" to s.name, "line" to line, "role" to s.role, "on" to on, "logo" to false,
            "signin" to canSignIn, "needs_id" to (canSignIn && needsId),
            "app" to if (needsId) obj(
                "url" to if (s.id == "trakt") Trakt.APP_PAGE else Simkl.APP_PAGE,
                "note" to if (s.id == "trakt") "Name it Prism TV and leave the rest as it is." else "Name it Prism TV and choose the kind “TV, devices & command line” (no redirect address, no secret).",
                "redirect" to if (s.id == "trakt") "http://localhost/callback" else "",
            ) else null,
            "server" to (s.id in SERVERS && !signed),
            "fields" to keys.map { k ->
                if (k.id == ADDON_LINKS) obj("key" to k.id, "label" to "Add add-on links", "hint" to "Paste one or more manifest links (…/manifest.json): each is added after the ones above", "multi" to true, "set" to false)
                else obj("key" to k.id, "label" to k.heading, "hint" to k.hint, "multi" to false, "set" to has(k.id))
            },
            // the links already added (the Kodi add-on's 0.99.131): each by its add-on's name and host, never the link
            "lists" to if (s.id == "addons") listOf(
                obj("id" to ADDON_LINKS, "title" to "Add-on links added", "items" to LinkLists.linksOf(ADDON_LINKS, tv.store[ADDON_LINKS]).map { obj("host" to LinkLists.host(it), "name" to tv.linkName(it)) }),
            ) else emptyList(),
            "toggles" to toggles,
            "check" to true,
            "signout" to (signed && s.id in AccountsModel.SIGN_INS),
            "said" to said.ifEmpty { null },
        )
    }

    private fun accounts(): JsonObject {
        val sync = tv.accountsData.sync
        return obj(
            "cards" to AccountsModel.SERVICES.map { card(it) },
            "sync" to obj(
                "combined" to sync.combined,
                "rows" to sync.rows().map { r -> obj("id" to r.id, "name" to r.name, "on" to r.on, "main" to r.main, "read" to r.read, "send" to r.send) },
                "line" to sync.line(),
            ),
        )
    }

    /** A card's button on the phone: show, check, sign out, its add-ons, sending progress, the main source. */
    private suspend fun account(b: JsonObject): JsonObject {
        val id = b["service"].str
        val what = b["do"].str
        val sync = tv.accountsData.sync
        if (id == "all" && what == "combined") {
            onMain {
                if (sync.mainId == Sync.COMBINED) sync.noMain() else sync.combine()
                tv.accountsChanged()
            }
            return obj()
        }
        val s = service(id) ?: return obj()
        var said = ""
        when (what) {
            "check" -> said = withContext(Dispatchers.IO) { runCatching { tv.check(id) }.getOrNull()?.text ?: "No answer" }
            "signout" -> {
                withContext(Dispatchers.IO) { runCatching { tv.accountsData.signOut(id) } }
                onMain { tv.accountsChanged() }
            }
            "addons" -> onMain {
                tv.store["${id}_addons"] = (tv.store["${id}_addons"].ifEmpty { "true" } != "true").toString()
                tv.accountsChanged()
            }
            "send" -> onMain {
                sync.setSend(id, tv.store["send_$id"] != "true")
                tv.accountsChanged()
            }
            "main" -> onMain {
                if (sync.mainId == id) sync.noMain() else sync.makeMain(id)
                tv.accountsChanged()
            }
        }
        return card(s, said)
    }

    /** Keys and links pasted on the phone (link._save): only the cards' own fields, each trimmed. */
    private suspend fun keys(b: JsonObject): JsonObject {
        val fields = AccountsModel.KEYS.values.flatten().associateBy { it.id }
        val saved = ArrayList<String>()
        onMain {
            for ((k, v) in b) {
                val f = fields[k] ?: continue
                val text = v.str.trim()
                if (text.isEmpty()) continue
                val before = tv.store[k]
                if (k == ADDON_LINKS) {
                    // pasted add-on links are added after the ones there (a paste used to take the place of them all)
                    val new = LinkLists.find(text, true).filter { it !in LinkLists.linksOf(k, before) }
                    if (new.isEmpty()) continue
                    tv.store[k] = LinkLists.add(before, new, k)
                    tv.linksChanged(k)
                    saved += f.heading
                    continue
                }
                tv.store[k] = text
                tv.accountsData.keySaved(k, before, text)
                saved += f.heading
            }
            if (saved.isNotEmpty()) tv.accountsChanged()
        }
        return obj("saved" to saved)
    }

    /**
     * Accounts › Import keys from a file ({text}; the Kodi add-on's import_keys): the keys named in the file
     * ([KeysFile]), kept as if typed on the phone. What the file holds is never logged or sent back.
     */
    private suspend fun keysFile(text: String): JsonObject {
        val found = KeysFile.parse(text)
        if (found.isEmpty()) return obj("saved" to emptyList<String>(), "error" to "No keys were recognised in that file.")
        // every setting the file can name is one of the Accounts page's typed keys, saved as keys() saves them
        keys(JsonObject(found.mapValues { JsonPrimitive(it.value) }))
        return obj("saved" to found.keys.map { KeysFile.NAMES[it] ?: it })
    }

    /**
     * The lists of links the phone can change ([LinkLists]), in the order they are asked: each link by its add-on's
     * name where the TV has read it, and its host (never the whole link).
     */
    private fun linkLists(): JsonObject = obj(
        "lists" to LinkLists.LISTS.map { s ->
            obj("id" to s.id, "title" to s.title, "note" to s.note, "items" to LinkLists.linksOf(s.id, tv.store[s.id]).map { obj("host" to LinkLists.host(it), "name" to tv.linkName(it)) })
        },
    )

    /**
     * Links pasted or read from a file on the phone are added ({id, add}); one is taken away ({id, remove: place}) or
     * moved ({id, move: up, down or top, at: place}).
     */
    private suspend fun linkChange(b: JsonObject): JsonObject {
        val s = LinkLists.spec(b["id"].str) ?: return obj("ok" to false, "error" to "Not a list of links")
        val remove = b["remove"].str.toIntOrNull()
        val move = LinkLists.Move.of(b["move"].str)?.takeIf { it != LinkLists.Move.REMOVE }
        val at = b["at"].str.toIntOrNull()
        if (move != null) {
            if (at == null) return obj("ok" to false, "error" to "Which link?")
            onMain {
                tv.store[s.id] = LinkLists.move(tv.store[s.id], s.id, at, move)
                tv.linksChanged(s.id)
            }
            return obj("ok" to true, "added" to 0, "lists" to linkLists()["lists"])
        }
        val new = if (remove == null) LinkLists.find(b["add"].str, s.manifests) else emptyList()
        if (remove == null && new.isEmpty()) return obj("ok" to false, "error" to "No links in that: a link starts with https://")
        val before = onMain { tv.store[s.id] }
        val added = new.count { it !in LinkLists.linksOf(s.id, before) }
        onMain {
            tv.store[s.id] = if (remove != null) LinkLists.remove(tv.store[s.id], remove, s.id) else LinkLists.add(tv.store[s.id], new, s.id)
            tv.linksChanged(s.id)
        }
        return obj("ok" to true, "added" to added, "lists" to linkLists()["lists"])
    }

    /** Jellyfin or Emby with a user name and password typed on the phone (the password is handed on, never kept). */
    private suspend fun server(b: JsonObject): JsonObject {
        val s = service(b["service"].str)?.takeIf { it.id in SERVERS } ?: return obj("ok" to false, "error" to "Not a server")
        val srv = tv.accountsData.server(s.id)
        val address = MediaServer.cleanUrl(b["url"].str)
        if (address.isEmpty() || address == "http:") return obj("ok" to false, "error" to "Type the server’s address.")
        val ok = withContext(Dispatchers.IO) {
            if (runCatching { srv.find(address) }.getOrNull() == null) return@withContext null
            runCatching { srv.signIn(address, b["user"].str.trim(), b["password"].str) }.getOrDefault(false)
        }
        return when (ok) {
            null -> obj("ok" to false, "error" to "No ${s.name} server answered at that address.")
            false -> obj("ok" to false, "error" to "Sign-in didn’t work. Check the user name and password.")
            true -> {
                onMain { tv.accountsChanged() }
                obj("ok" to true, "card" to card(s))
            }
        }
    }

    // -------------------------------------------------------------------------------------- sign-ins

    private data class Flow(val status: String, val code: String = "", val url: String = "", val error: String = "", val nocode: Boolean = false)

    private val flows = ConcurrentHashMap<String, Flow>()

    private fun flowJson(f: Flow?) = if (f == null) obj("status" to "failed", "error" to "No sign-in was started.")
    else obj("status" to f.status, "code" to f.code, "url" to f.url, "error" to f.error, "nocode" to f.nocode)

    private fun flow(service: String) = flowJson(flows[service])

    /** A sign-in started from the phone: the code shows there (and the TV says nothing), looked at until approved. */
    private suspend fun startSignIn(id: String): JsonObject {
        val s = service(id)?.takeIf { it.id in AccountsModel.SIGN_INS && it.id !in SERVERS } ?: return flowJson(Flow("failed", error = "No sign-in for that card."))
        val sign = withContext(Dispatchers.IO) { runCatching { tv.accountsData.start(s.id) } }
        val started = sign.getOrNull() ?: return flowJson(Flow("failed", error = sign.exceptionOrNull()?.message ?: "Couldn’t start the sign-in.")).also { flows.remove(id) }
        val f = Flow("pending", started.code, started.url)
        flows[id] = f
        scope.launch {
            var step = started.intervalS.coerceAtLeast(1) * 1000L
            var waited = 0L
            while (flows[id] === f) {
                delay(step)
                waited += step
                if (waited >= started.expiresInS * 1000L) {
                    flows[id] = f.copy(status = "expired")
                    return@launch
                }
                when (runCatching { started.poll() }.getOrDefault(Poll.WAIT)) {
                    Poll.OK -> {
                        flows[id] = f.copy(status = "ok")
                        withContext(main) {
                            tv.accountsData.sync.signedIn(id)
                            tv.accountsChanged()
                        }
                        return@launch
                    }
                    Poll.SLOW_DOWN -> step += 1000
                    Poll.EXPIRED -> {
                        flows[id] = f.copy(status = "expired")
                        return@launch
                    }
                    Poll.FAILED -> {
                        flows[id] = f.copy(status = "failed")
                        return@launch
                    }
                    Poll.WAIT -> Unit
                }
            }
        }
        return flowJson(f)
    }

    // ------------------------------------------------------------------------------------------- backups

    /** The backup as a file the phone keeps (the add-on's phone "backup"): it holds the sign-ins; never logged. */
    private suspend fun backup(): PhoneAnswer {
        val stored = onMain { tv.store.values.value }
        val now = clock()
        val text = Backup.make(stored, tv.versionName, now, ZoneId.systemDefault()).toString()
        return PhoneAnswer(200, "application/json; charset=utf-8", text.toByteArray(), Backup.fileName(now, ZoneId.systemDefault()))
    }

    /** A backup file chosen on the phone, put back (the add-on's backup.apply): this app's, or the add-on's settings. */
    private suspend fun restore(b: JsonObject): JsonObject {
        val parts = Backup.unpack(b) ?: return obj("ok" to false, "text" to "That file is not a Prism TV backup.")
        val spec = PhoneSettings.spec(all = true)
        val keys = AccountsModel.KEYS.values.flatten().map { it.id }.toSet()
        val text = onMain {
            Backup.apply(
                parts, tv.store.values.value,
                accept = { id, v -> if (id in keys) v.trim().takeIf { it.isNotEmpty() } else PhoneSettings.accept(id, v, spec) },
                write = { id, v -> tv.store[id] = v ?: tv.store.default(id) },
            ).also {
                // a backup from 305 or before may hold Home layout's choice under the rows' key
                tv.store.tidy()
                rowsKept.clear()
                tv.accountsChanged()
            }
        }
        return obj("ok" to true, "text" to text)
    }

    fun close() {
        flows.clear()
    }

    companion object {
        private val SERVERS = setOf("jellyfin", "emby")
        private const val ADDON_LINKS = com.prismtv.core.sources.AddonLinks.TYPED
        private const val ROWS_KEPT_MS = 2 * 60_000L

        /** The phone remote's buttons ([PhoneTv.key]). */
        val REMOTE_KEYS = setOf("up", "down", "left", "right", "ok", "back", "menu", "playpause", "hold", "home")

        /** The phone's Now Playing buttons ([PhoneTv.control]). */
        val CONTROLS = setOf("toggle", "back", "forward", "seek", "stop", "next", "previous")

        /** What Watch here's player reports ([PhoneTv.watchProgress]). */
        val PROGRESS_WORDS = setOf("start", "pause", "stop", "tick")
        /** What the phone does on the TV's screen: Prism TV comes forward first. */
        val SCREEN_ROUTES = setOf("api/play", "api/play_source", "api/channel", "api/remote", "api/type", "api/preview", "api/music/play")
        const val NOT_FORWARD = "Prism TV couldn’t come forward on the TV. Open it with the remote, or install Prism TV Launcher."
        /** How long Watch here waits for your subtitle add-ons (they are looked for while the file opens). */
        const val SUBS_WAIT_MS = 9_000L
    }
}
