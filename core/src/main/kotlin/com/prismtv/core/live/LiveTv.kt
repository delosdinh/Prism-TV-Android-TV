package com.prismtv.core.live

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import com.prismtv.core.stremio.Addon
import com.prismtv.core.stremio.Stream
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/** An Xtream Codes login (the add-on's live/xtream.py): its categories, live channels and its own programme guide. */
class Xtream(private val http: Http, server: String, private val user: String, private val password: String) {
    val server: String = server.trim().trimEnd('/').let { if (it.isNotEmpty() && !it.startsWith("http://") && !it.startsWith("https://")) "http://$it" else it }

    private fun api(action: String): kotlinx.serialization.json.JsonElement? {
        val a = http.get(withQuery("$server/player_api.php", mapOf("username" to user, "password" to password, "action" to action)))
        return if (a.ok) parseJson(a.body) else null
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Every live channel, its group named by its category. */
    fun channels(): List<Channel> {
        val cats = (api("get_live_categories") as? JsonArray).objs.associate { it("category_id").str to it("category_name").str }
        return (api("get_live_streams") as? JsonArray).objs.map { row ->
            val url = "$server/live/${enc(user)}/${enc(password)}/${row("stream_id").str}.ts"
            val cat = row("category_id").str
            Channel(
                id = Channels.idOf(url), name = row("name").str, url = url, tvgId = row("epg_channel_id").str,
                logo = row("stream_icon").str, group = cats[cat] ?: cat, number = row("num").str,
            )
        }
    }

    fun guideUrl(): String = "$server/xmltv.php?username=${enc(user)}&password=${enc(password)}"
}

/** {channel id: programmes} that also answers for an id that only matches loosely (iptv.Guide). */
class Guide(found: Map<String, List<Programme>>) {
    private val exact: Map<String, List<Programme>> = found.mapValues { Channels.oneLane(it.value) }
    private val loose: Map<String, List<Programme>> = HashMap<String, List<Programme>>().also { m ->
        for ((k, v) in exact) m.putIfAbsent(Channels.looseId(k), v)
    }

    val size: Int get() = exact.size
    val isEmpty: Boolean get() = exact.isEmpty()

    /** A channel's programmes, in time order; empty when the guides have none for it. */
    fun of(tvgId: String): List<Programme> =
        if (tvgId.isEmpty()) emptyList() else exact[tvgId] ?: loose[Channels.looseId(tvgId)].orEmpty()

    /** What is on at [now] (seconds) and what comes next. */
    fun nowNext(tvgId: String, now: Long): Pair<Programme?, Programme?> {
        val progs = of(tvgId)
        return progs.firstOrNull { it.start <= now && now < it.stop } to progs.filter { it.start >= now }.minByOrNull { it.start }
    }

    /** The programmes after the one on at [now], [most] of them. */
    fun later(tvgId: String, now: Long, most: Int): List<Programme> = of(tvgId).filter { it.start >= now }.take(most)

    companion object {
        val NONE = Guide(emptyMap())
    }
}

/**
 * Live TV (the add-on's iptv.py): channels from every source switched on that has something to read (the live
 * catalogues of your add-ons, any number of M3U links, an Xtream login), and what is on from every programme guide in
 * use (the links typed, the ones a playlist names in its first line, the Xtream server's own). Each source's
 * channels are kept 6 hours and each guide 3 hours; an older copy is shown when a source can't be read. Blocking.
 *
 * Links, logins and channel links can hold a sign-in: only a link's host is ever shown, nothing is logged.
 */
class LiveTv(
    private val http: Http,
    private val cache: Cache,
    private val setting: (String) -> String,
    /** Your add-ons (their manifests read), for their live catalogues. */
    private val addons: () -> List<Addon> = { emptyList() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private fun on(id: String) = setting(id) != "false"

    private fun xtream(): Xtream? =
        setting(XTREAM_SERVER).takeIf { it.isNotBlank() }?.let { Xtream(http, it, setting(XTREAM_USER), setting(XTREAM_PASS)) }

    /** The kinds of source in use: switched on, with something to read ("stremio", "m3u", "xtream"). */
    fun sources(): List<String> = buildList {
        if (on(LIVE_ADDONS)) add(STREMIO)
        if (on(LIVE_M3U) && Channels.links(setting(M3U_LINKS)).isNotEmpty()) add(M3U)
        if (on(LIVE_XTREAM) && setting(XTREAM_SERVER).isNotBlank()) add(XTREAM)
    }

    /** Anything set up besides the add-ons (whose catalogues may hold no live TV). */
    fun hasOwnSources(): Boolean = sources().any { it != STREMIO }

    private fun now() = clock()

    /** [key]'s kept copy while fresh, else [load]'s (kept for [ttlMs]), else the old copy; null when there is none. */
    private fun kept(key: String, ttlMs: Long, load: () -> String?): String? {
        val k = cache.read(key)
        // fresh, and made after the last forget() (its making is its end less its time to keep); an empty list is
        // kept only a short while (an add-on that failed to answer, or one just added, is asked again soon)
        if (k != null && k.until > now() && k.until - minOf(ttlMs, if (k.body == EMPTY) EMPTY_TTL_MS else ttlMs) >= forgotAt) return k.body
        val fresh = runCatching { load() }.getOrNull()
        if (fresh != null) {
            cache.write(key, Kept(fresh, now() + if (fresh == EMPTY) EMPTY_TTL_MS else ttlMs))
            return fresh
        }
        return k?.body
    }

    /** Every channel of every source in use, each once, in the sources' order. */
    fun channels(): List<Channel> {
        val out = ArrayList<Channel>()
        val seen = HashSet<String>()
        for (kind in sources()) {
            val lists = when (kind) {
                M3U -> Channels.links(setting(M3U_LINKS)).map { link -> "live:channels:m3u:${Channels.idOf(link)}" to { readM3u(link) } }
                XTREAM -> listOf("live:channels:xtream:${Channels.idOf(setting(XTREAM_SERVER) + setting(XTREAM_USER))}" to { xtream()?.channels() })
                else -> listOf("live:channels:addons:${Channels.idOf(addons().joinToString { it.base })}" to { addonChannels() })
            }
            for ((key, load) in lists) {
                val text = kept(key, CHANNELS_TTL_MS) { load()?.let(::writeChannels) } ?: continue
                for (c in readChannels(text)) if (seen.add(c.id)) out += c
            }
        }
        return out
    }

    private fun readM3u(link: String): List<Channel>? {
        val text = http.open(link)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return null
        // the programme guides the playlist itself names: used without being typed
        cache.write("live:m3uguide:${Channels.idOf(link)}", Kept(M3u.guideLinks(text).joinToString(" "), now() + 30L * 24 * 3_600_000))
        return M3u.parse(text)
    }

    /**
     * What the last read of your add-ons found, for the Live page when it has no channels: each add-on by its name
     * (never its link), its live TV lists and the channels they gave.
     */
    @Volatile var addonReport: String = ""
        private set

    /**
     * Live channels from your add-ons (iptv._stremio_channels): every live catalogue (types like tv, channel, live
     * or events); one that needs a genre is read once per genre. Up to [READERS] lists are asked at once (one add-on
     * with a list per country took minutes one by one); the channels keep the add-ons' and lists' order.
     */
    private fun addonChannels(): List<Channel> {
        val all = addons()
        data class Ask(val addon: Int, val cat: com.prismtv.core.stremio.CatalogInfo, val genre: String?)
        val asks = ArrayList<Ask>()
        val lists = IntArray(all.size)
        all.forEachIndexed { a, addon ->
            for (cat in addon.catalogs()) {
                if (!Channels.isLiveType(cat.type)) continue
                if (cat.required.isNotEmpty() && cat.required != listOf("genre")) continue
                val genres: List<String?> = if (cat.required.isNotEmpty()) cat.options["genre"].orEmpty().take(MAX_GENRES) else listOf(null)
                if (genres.isNotEmpty()) lists[a]++
                for (genre in genres) asks += Ask(a, cat, genre)
            }
        }
        val answers = arrayOfNulls<List<JsonObject>>(asks.size)
        if (asks.isNotEmpty()) {
            val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(READERS, asks.size))
            try {
                asks.mapIndexed { i, ask ->
                    pool.submit { answers[i] = runCatching { all[ask.addon].catalog(http, ask.cat.type, ask.cat.id, genre = ask.genre) }.getOrNull() }
                }.forEach { runCatching { it.get(READ_WAIT_S, java.util.concurrent.TimeUnit.SECONDS) } }
            } finally {
                pool.shutdownNow()
            }
        }
        val out = ArrayList<Channel>()
        val found = IntArray(all.size)
        val failed = IntArray(all.size)
        asks.forEachIndexed { i, ask ->
            val metas = answers[i]
            if (metas == null) failed[ask.addon]++
            val addon = all[ask.addon]
            val name = addon.manifest("name").str
            val label = if (ask.genre == null) ask.cat.name else "${ask.cat.name} · ${ask.genre}"
            for (m in metas.orEmpty()) {
                val id = m("id").str
                if (id.isEmpty() && m("name").str.isEmpty()) continue
                found[ask.addon]++
                out += Channel(
                    id = Channels.idOf(id.ifEmpty { m("name").str }), name = m("name").str, tvgId = id,
                    logo = m("logo").str.ifEmpty { m("poster").str }, group = if (name.isEmpty()) label else "$label · $name",
                    metaId = id, metaType = ask.cat.type, addon = addon.base + if (addon.query.isNotEmpty()) "?${addon.query}" else "",
                    art = m("background").str.ifEmpty { m("poster").str }, description = m("description").str.take(600),
                )
            }
        }
        addonReport = report(all.map { it.name }, lists.toList(), found.toList(), failed.toList())
        return out
    }

    /** Every programme-guide link in use: typed, named by a playlist, the Xtream server's own. */
    fun guideLinks(): List<String> {
        val wanted = Channels.links(setting(GUIDE_LINKS)).toMutableList()
        if (M3U in sources()) {
            for (playlist in Channels.links(setting(M3U_LINKS))) {
                cache.read("live:m3uguide:${Channels.idOf(playlist)}")?.body?.split(' ')?.filter { it.startsWith("http") }
                    ?.forEach { if (it !in wanted) wanted += it }
            }
        }
        if (XTREAM in sources()) xtream()?.guideUrl()?.let { if (it !in wanted) wanted += it }
        return wanted
    }

    /** What is on: every guide in use, a channel's programmes from the first guide that has them. */
    fun guide(): Guide {
        val out = HashMap<String, List<Programme>>()
        for (link in guideLinks()) {
            val key = "live:guide:${Channels.idOf(link)}"
            var failed = false
            val text = kept(key, GUIDE_TTL_MS) {
                val read = readGuide(link)
                if (read == null) {
                    failed = true
                    null
                } else {
                    writeGuide(read)
                }
            }
            val found = text?.let(::readGuideText).orEmpty()
            for ((ch, progs) in found) out.putIfAbsent(ch, progs)
            val state = when {
                failed && text == null -> "Could not be read"
                found.isEmpty() -> "No programmes in it"
                else -> "${found.size} channels with programmes"
            }
            cache.write("live:guidestate:${Channels.idOf(link)}", Kept(state, now() + 30L * 24 * 3_600_000))
        }
        return Guide(out)
    }

    /** How a guide link did when it was last read ("1,204 channels with programmes", "Could not be read"). */
    fun guideState(link: String): String = cache.read("live:guidestate:${Channels.idOf(link)}")?.body.orEmpty()

    private fun readGuide(link: String): Map<String, List<Programme>>? {
        val now = now() / 1000
        return http.open(link)?.use { Xmltv.read(it, now - 3600, now + GUIDE_AHEAD_H * 3600) }
    }

    /**
     * A channel from an add-on: its streams, found the way Stremio finds them (iptv.channel_streams): its own
     * add-on first, then every other add-on that says it has streams for this kind of id.
     */
    fun streams(ch: Channel): List<Stream> {
        if (!ch.fromAddon) return listOf(Stream(ch.url, ch.headers, ch.name, "", "", "", 0, "Live TV"))
        val all = addons()
        val own = all.firstOrNull { (it.base + if (it.query.isNotEmpty()) "?${it.query}" else "") == ch.addon }
        val first = own?.let { runCatching { it.streams(http, ch.metaType, ch.metaId) }.getOrDefault(emptyList()) }.orEmpty()
        if (first.isNotEmpty()) return first
        // streams carried in the channel's details (meta.streams, videos[].streams), as Stremio reads them
        if (own != null) {
            val inMeta = runCatching { metaStreams(own.meta(http, ch.metaType, ch.metaId), own.name) }.getOrDefault(emptyList())
            if (inMeta.isNotEmpty()) return inMeta
        }
        return all.filter { it !== own && it.supports("stream", ch.metaType, ch.metaId) }
            .flatMap { runCatching { it.streams(http, ch.metaType, ch.metaId) }.getOrDefault(emptyList()) }
    }

    // ---- the guide's Series page (iptv.series_categories, series_items, series_episodes, play_episode) -------------

    /** The series catalogues of your add-ons that give live TV or use their own ids; kept 3 hours. */
    fun seriesCategories(): List<SeriesCategory> {
        val all = addons()
        if (all.isEmpty()) return emptyList()
        val key = "live:seriescats:${Channels.idOf(all.joinToString(" ") { Series.linkOf(it) })}"
        return Series.readCategories(kept(key, Series.TTL_MS) { Series.categories(all).takeIf { it.isNotEmpty() }?.let(Series::writeCategories) })
    }

    /** The series in a category; kept 3 hours. */
    fun seriesShows(cat: SeriesCategory): List<SeriesShow> {
        val key = "live:series:${Channels.idOf(cat.addon)}:${cat.cat}:${cat.genre}"
        return Series.readShows(kept(key, Series.TTL_MS) {
            val a = addons().firstOrNull { Series.linkOf(it) == cat.addon } ?: return@kept null
            // nothing answered: not kept (an older copy, if any, stands in)
            val metas = a.catalog(http, cat.type, cat.cat, genre = cat.genre.ifEmpty { null }).ifEmpty { return@kept null }
            Series.writeShows(Series.shows(metas, cat))
        })
    }

    /** A series' episodes from its add-on; kept 3 hours. */
    fun seriesEpisodes(show: SeriesShow): SeriesEpisodes {
        val key = "live:episodes:${Channels.idOf(show.addon)}:${show.id}"
        return Series.readEpisodes(kept(key, Series.TTL_MS) {
            val a = addons().firstOrNull { Series.linkOf(it) == show.addon } ?: return@kept null
            Series.writeEpisodes(Series.episodes(a.meta(http, show.type, show.id) ?: return@kept null))
        })
    }

    /** An episode's streams: from its own add-on, else from the others that answer for its id. */
    fun episodeStreams(show: SeriesShow, ep: SeriesEpisode): List<Stream> {
        val all = addons()
        val own = all.firstOrNull { Series.linkOf(it) == show.addon }
        val first = own?.let { runCatching { it.streams(http, show.type, ep.id) }.getOrDefault(emptyList()) }.orEmpty()
        if (first.isNotEmpty()) return first
        return all.filter { it !== own && it.supports("stream", show.type, ep.id) }
            .flatMap { runCatching { it.streams(http, show.type, ep.id) }.getOrDefault(emptyList()) }
    }

    /** Every source and guide is read afresh next time (the guide's Refresh); an old copy still stands in if one fails. */
    fun forget() {
        forgotAt = now()
    }

    /** Copies made before this are read again (the cache has no delete by prefix). */
    @Volatile private var forgotAt = 0L

    companion object {
        const val STREMIO = "stremio"
        const val M3U = "m3u"
        const val XTREAM = "xtream"

        const val LIVE_ADDONS = "live_addons"
        const val LIVE_M3U = "live_m3u"
        const val LIVE_XTREAM = "live_xtream"
        const val M3U_LINKS = "m3u_url"
        const val GUIDE_LINKS = "xmltv_url"
        const val XTREAM_SERVER = "xtream_server"
        const val XTREAM_USER = "xtream_user"
        const val XTREAM_PASS = "xtream_pass"
        const val FAVOURITES = "live_favourites"
        const val RECENT = "live_recent"

        const val CHANNELS_TTL_MS = 6 * 3_600_000L
        /** An empty list of channels is kept 2 minutes. */
        const val EMPTY_TTL_MS = 2 * 60_000L
        private const val EMPTY = "[]"
        /** Live TV lists asked at once, and how long one may take. */
        const val READERS = 6
        const val READ_WAIT_S = 40L

        /** The streams a meta carries itself (its own streams, then each video's). */
        fun metaStreams(meta: JsonObject?, addonName: String): List<Stream> {
            if (meta == null) return emptyList()
            val raw = meta["streams"].let { (it as? JsonArray).orEmpty() } +
                (meta["videos"] as? JsonArray).orEmpty().flatMap { v -> ((v as? JsonObject)?.get("streams") as? JsonArray).orEmpty() }
            return raw.mapNotNull { Addon.normalise(it, addonName) }
        }

        /**
         * What a read of the add-ons found, in words: "Read 3 add-ons. AIOStreams: 2 live TV lists, no channels
         * (1 didn't answer). Others have no live TV lists." Names only.
         */
        fun report(names: List<String>, lists: List<Int>, found: List<Int>, failed: List<Int>): String {
            if (names.isEmpty()) return "No add-ons were found (Settings › Accounts: Nuvio, Stremio or typed links)."
            val parts = names.indices.filter { lists[it] > 0 }.map { i ->
                val l = if (lists[i] == 1) "1 live TV list" else "${lists[i]} live TV lists"
                val c = when (found[i]) { 0 -> "no channels"; 1 -> "1 channel"; else -> "${found[i]} channels" }
                val f = if (failed[i] > 0) " (${failed[i]} didn't answer)" else ""
                "${names[i].ifBlank { "An add-on" }}: $l, $c$f."
            }
            val head = if (names.size == 1) "Read 1 add-on." else "Read ${names.size} add-ons."
            val rest = when {
                parts.isEmpty() -> if (names.size == 1) "It has no live TV lists." else "None has live TV lists."
                parts.size < names.size -> parts.joinToString(" ") + " The others have no live TV lists."
                else -> parts.joinToString(" ")
            }
            return "$head $rest"
        }
        const val GUIDE_TTL_MS = 3 * 3_600_000L
        const val GUIDE_AHEAD_H = 8L
        const val MAX_GENRES = 24
        const val RECENT_MOST = 30

        /** Channel ids kept in a setting (favourites, recently watched): comma-separated. */
        fun ids(text: String): List<String> = text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

        /** A favourite added at the end, or taken out (iptv.toggle_favourite). */
        fun toggled(ids: List<String>, id: String): List<String> = if (id in ids) ids - id else ids + id

        /** A channel watched: first in Recently Watched, the list kept to [RECENT_MOST] (iptv.remember). */
        fun remembered(ids: List<String>, id: String): List<String> = (listOf(id) + ids.filter { it != id }).take(RECENT_MOST)

        fun writeChannels(list: List<Channel>): String = JsonArray(list.map { c ->
            JsonObject(buildMap {
                put("i", JsonPrimitive(c.id))
                put("n", JsonPrimitive(c.name))
                if (c.url.isNotEmpty()) put("u", JsonPrimitive(c.url))
                if (c.tvgId.isNotEmpty()) put("t", JsonPrimitive(c.tvgId))
                if (c.logo.isNotEmpty()) put("l", JsonPrimitive(c.logo))
                if (c.group.isNotEmpty()) put("g", JsonPrimitive(c.group))
                if (c.number.isNotEmpty()) put("c", JsonPrimitive(c.number))
                if (c.headers.isNotEmpty()) put("h", JsonObject(c.headers.mapValues { JsonPrimitive(it.value) }))
                if (c.metaId.isNotEmpty()) put("m", JsonPrimitive(c.metaId))
                if (c.metaType.isNotEmpty()) put("y", JsonPrimitive(c.metaType))
                if (c.addon.isNotEmpty()) put("a", JsonPrimitive(c.addon))
                if (c.art.isNotEmpty()) put("r", JsonPrimitive(c.art))
                if (c.description.isNotEmpty()) put("d", JsonPrimitive(c.description))
            })
        }).toString()

        fun readChannels(text: String): List<Channel> = (parseJson(text) as? JsonArray).objs.map { o ->
            Channel(
                id = o("i").str, name = o("n").str, url = o("u").str, tvgId = o("t").str, logo = o("l").str, group = o("g").str,
                number = o("c").str, headers = (o("h") as? JsonObject)?.mapValues { it.value.str }.orEmpty(),
                metaId = o("m").str, metaType = o("y").str, addon = o("a").str, art = o("r").str, description = o("d").str,
            )
        }

        /** {channel: [[start, stop, title, line]]}, compact. */
        fun writeGuide(found: Map<String, List<Programme>>): String = JsonObject(found.mapValues { (_, progs) ->
            JsonArray(progs.map { p -> JsonArray(listOf(JsonPrimitive(p.start), JsonPrimitive(p.stop), JsonPrimitive(p.title), JsonPrimitive(p.line))) })
        }).toString()

        fun readGuideText(text: String): Map<String, List<Programme>> = (parseJson(text) as? JsonObject).orEmpty().mapValues { (_, v) ->
            (v as? JsonArray).orEmpty().mapNotNull { e ->
                val a = e as? JsonArray ?: return@mapNotNull null
                val start = a.getOrNull(0).long ?: return@mapNotNull null
                val stop = a.getOrNull(1).long ?: return@mapNotNull null
                Programme(start, stop, a.getOrNull(2).str, a.getOrNull(3).str)
            }
        }
    }
}
