package com.prismtv.core.profiles

import com.prismtv.core.browse.Feed
import com.prismtv.core.browse.Folder
import com.prismtv.core.browse.Found
import com.prismtv.core.browse.HubFeed
import com.prismtv.core.browse.Kind
import com.prismtv.core.browse.PersonPage
import com.prismtv.core.browse.Title
import com.prismtv.core.browse.TmdbTrouble
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Kept
import com.prismtv.core.net.bool
import com.prismtv.core.net.int
import com.prismtv.core.net.obj
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.servers.MediaServers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * What one profile is restricted to (the add-on's kids.py, kept as its kids.json is: in the profile's own settings).
 * Set up with a PIN; while [active], titles over [maxAge] are hidden and cannot be opened, the [hide] switches take
 * pages away, and whatever leaves the profile or could undo it asks for the PIN.
 */
data class Limits(
    val pin: String = "",
    val salt: String = "",
    val on: Boolean = false,
    val hide: Map<String, Boolean> = emptyMap(),
    /** The oldest age that shows (0, 7 or 14); null: no age limit. */
    val maxAge: Int? = null,
) {
    /** A PIN has been chosen (restrictions may be off). */
    val isSet: Boolean get() = pin.isNotEmpty()

    val active: Boolean get() = isSet && on

    /** The oldest age that shows, or null for no limit (also while off). */
    val limit: Int? get() = if (active) maxAge else null

    fun hides(what: String): Boolean = active && hide[what] == true

    /** A hub or page this profile takes away (Upcoming too while an age limit is set: it cannot be sifted yet). */
    fun hubHidden(hub: String): Boolean {
        if (!active) return false
        if (hub in Restrictions.LIMIT_ONLY_HUBS && maxAge != null) return true
        return Restrictions.HUBS.any { (what, hubs) -> hide[what] == true && hub in hubs }
    }
}

object Restrictions {
    /** The setting that holds a profile's [Limits] (the add-on's kids.json, in the same shape). */
    const val ID = "kids_state"

    /** Seconds a right PIN keeps the settings open. */
    const val UNLOCK_S = 600

    /** How long a title's looked-up age rating is kept. */
    const val CERT_KEEP_MS = 30L * 86_400_000

    /** What else a profile can hide: (key, what the list says, on to start). The app has no YouTube hub. */
    val HIDES = listOf(
        Triple("search", "Search", true), Triple("live", "Live TV", true), Triple("sports", "Sport", true),
        Triple("addons", "Rows and pages from other add-ons", true), Triple("servers", "Media servers (Plex, Jellyfin, Emby)", true),
        Triple("music", "Music", false), Triple("photos", "Photos", false),
    )

    /** Which hubs and pages a switch takes away. */
    val HUBS = mapOf(
        "search" to listOf("search"), "live" to listOf("iptv", "sports"), "sports" to listOf("sports"),
        "addons" to listOf("addons"), "servers" to listOf("servers"), "music" to listOf("music"), "photos" to listOf("photos"),
    )

    /** Pages that cannot be sifted by rating yet: shut while an age limit is set (a person's page, Upcoming). */
    val LIMIT_ONLY_HUBS = setOf("upcoming", "person")

    /** (the oldest age that shows, what the list says) */
    val AGES: List<Pair<Int?, String>> = listOf(
        0 to "Little kids: G, TV-Y, TV-G only", 7 to "Older kids: also PG, TV-Y7, TV-PG",
        14 to "Teens: also PG-13, M, 12, TV-14", null to "No age limit",
    )

    /**
     * Ratings that are words: the youngest age they are for (a number in a rating is its age: PG-13, TV-14, 12A,
     * MA15+). Only ratings whose meaning is the same wherever they are used.
     */
    private val WORDS = mapOf(
        "G" to 0, "U" to 0, "TV-Y" to 0, "TV-G" to 0, "PG" to 7, "TV-PG" to 7, "M" to 13, "MA" to 15, "R" to 17,
        "TV-MA" to 17, "X" to 18, "AO" to 18,
    )
    private val NONE = setOf("NR", "N/A", "UNRATED", "NOT RATED", "TBC", "E", "EXEMPT")

    fun read(text: String): Limits {
        val o = parseJson(text).obj ?: return Limits()
        val hide = o["hide"].obj?.let { h -> HIDES.associate { (k, _, _) -> k to (h[k].bool == true) } }.orEmpty()
        return Limits(o["pin"].str, o["salt"].str, o["on"].bool == true, hide, o["max_age"].int)
    }

    fun write(l: Limits): String = if (!l.isSet) "" else buildJsonObject {
        put("pin", l.pin)
        put("salt", l.salt)
        put("on", l.on)
        putJsonObject("hide") { HIDES.forEach { (k, _, _) -> put(k, l.hide[k] == true) } }
        if (l.maxAge != null) put("max_age", l.maxAge) else put("max_age", JsonNull)
    }.toString()

    /** The add-on's hash: sha256 of "salt:PIN". The PIN itself is kept nowhere. */
    fun hash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    fun check(l: Limits, pin: String): Boolean = pin.isNotEmpty() && l.isSet && hash(pin, l.salt) == l.pin

    /** [l] with a new PIN (a new salt each time). */
    fun withPin(l: Limits, pin: String, random: SecureRandom = SecureRandom()): Limits {
        val salt = ByteArray(8).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return l.copy(pin = hash(pin, salt), salt = salt)
    }

    /** A PIN good to keep: digits only, at least four. */
    fun goodPin(typed: String): Boolean = typed.length >= 4 && typed.all { it.isDigit() }

    /** The switches as they start (each [HIDES] default). */
    val startHides: Map<String, Boolean> get() = HIDES.associate { (k, _, on) -> k to on }

    /** The youngest age a rating is for, or null when it says nothing (no rating, "NR", "Unrated"). */
    fun ageOf(cert: String): Int? {
        val text = cert.trim().uppercase()
        if (text.isEmpty() || text in NONE) return null
        Regex("\\d+").find(text)?.let { return it.value.toInt() }
        return WORDS[text] ?: WORDS[text.replace(" ", "")]
    }

    /** A film, a show or an episode is rated: only these are sifted. */
    fun rated(t: Title): Boolean = t.kind == Kind.MOVIE || t.kind == Kind.TV || t.kind == Kind.EPISODE

    /** A title may show under [limit]: no limit, not a film or a show, or its rating is within it. */
    fun allowed(t: Title, cert: String, limit: Int?): Boolean {
        if (limit == null || !rated(t)) return true
        val age = ageOf(cert) ?: return false
        return age <= limit
    }
}

/**
 * A title's age rating: its own (a title page's details carry it), else looked up once ([lookup]: TMDb's small
 * release dates / content ratings answer; an episode's from its show) and kept for 30 days. Empty when it has none
 * or cannot be had now (asked again later).
 */
class TitleCerts(
    private val cache: Cache,
    /** The rating of a film ([Kind.MOVIE]) or a show ([Kind.TV]) with that TMDb id; null when not answered. Network. */
    private val lookup: suspend (Kind, Int) -> String?,
    private val clockMs: () -> Long,
) {
    suspend fun of(t: Title): String {
        if (t.cert.isNotEmpty()) return t.cert
        if (t.tmdb <= 0 || !Restrictions.rated(t)) return ""
        val kind = if (t.kind == Kind.MOVIE) Kind.MOVIE else Kind.TV
        val key = "kids:cert:${kind.path}:${t.tmdb}"
        // the kept copy is read off the main thread (a row's worth of titles at a time)
        return withContext(Dispatchers.IO) {
            val now = clockMs()
            cache.read(key)?.takeIf { it.until > now }?.body ?: run {
                val found = runCatching { lookup(kind, t.tmdb) }.getOrNull() ?: return@withContext ""
                cache.write(key, Kept(found, now + Restrictions.CERT_KEEP_MS))
                found
            }
        }
    }
}

/**
 * Home's titles sifted for a restricted profile (the add-on's kids.filter_items wherever cards are listed): titles
 * over the age limit are left out (their ratings looked up six at a time), and rows from other add-ons or the media
 * servers when those are hidden. A person's page is shut while an age limit is set. Unrestricted: [inner] as it is.
 */
class RestrictedFeed(
    private val inner: Feed,
    private val limits: () -> Limits,
    private val certs: TitleCerts,
) : Feed {
    override val trouble: TmdbTrouble? get() = inner.trouble

    private suspend fun sift(titles: List<Title>, limit: Int?): List<Title> {
        if (limit == null || titles.isEmpty()) return titles
        val gate = Semaphore(6)
        val certOf = coroutineScope {
            titles.map { t -> async { if (Restrictions.rated(t)) gate.withPermit { certs.of(t) } else "" } }.awaitAll()
        }
        return titles.filterIndexed { i, t -> Restrictions.allowed(t, certOf[i], limit) }
    }

    /** [titles] without those over this profile's age limit. */
    suspend fun sifted(titles: List<Title>): List<Title> = sift(titles, limits().limit)

    override suspend fun cast(t: Title, season: Int?, episode: Int?): com.prismtv.core.browse.Cast = inner.cast(t, season, episode)

    override suspend fun hub(id: String): HubFeed {
        val l = limits()
        val feed = inner.hub(id)
        if (!l.active) return feed
        val rows = feed.rows
            .filterNot { l.hides("addons") && it.spec.id == com.prismtv.core.browse.RowSpec.ADDON }
            .filterNot { l.hides("servers") && it.spec.id in MediaServers.ROWS }
            .map { it.copy(titles = sift(it.titles, l.limit)) }
            .filter { it.titles.isNotEmpty() }
        return HubFeed(sift(feed.spotlight, l.limit), rows)
    }

    override suspend fun details(t: Title): Title? = inner.details(t)

    override suspend fun episodes(show: Title, season: Int): List<Title> = inner.episodes(show, season)

    override suspend fun search(text: String): Found {
        val l = limits()
        val found = inner.search(text)
        if (!l.active) return found
        if (l.hides("search")) return Found.NONE
        val limit = l.limit ?: return found
        // people too go while an age limit is set: their pages are shut
        return Found(sift(found.movies, limit), sift(found.shows, limit), emptyList())
    }

    override suspend fun folder(f: Folder, page: Int, sort: String?): List<Title> = sift(inner.folder(f, page, sort), limits().limit)

    override suspend fun person(p: Title): PersonPage? = if (limits().limit != null) null else inner.person(p)

    override suspend fun folderTabs(f: Folder): Pair<List<String>, String>? = inner.folderTabs(f)
}
