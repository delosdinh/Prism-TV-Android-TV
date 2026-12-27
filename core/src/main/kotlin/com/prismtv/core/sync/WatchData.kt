package com.prismtv.core.sync

import com.prismtv.core.diag.Busy
import com.prismtv.core.accounts.Sync
import com.prismtv.core.accounts.body
import com.prismtv.core.net.Cache
import com.prismtv.core.net.Kept
import com.prismtv.core.net.LayeredCache
import com.prismtv.core.net.MemoryCache
import com.prismtv.core.net.arr
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What was watched and where things were stopped, from the main source of the Sync page (one account, or all of them
 * combined), kept on the box (the add-on's library.py watch data). A kept copy, however old, is handed out at once
 * and brought up to date behind it ([onRefreshed] then says so); only with no copy at all is the account asked on the
 * spot. This box's own places ([local]) always count, so Continue Watching works before any account is signed in.
 */
class WatchData(
    private val sync: Sync,
    /** The tracking services by id (nuvio, stremio, trakt, simkl, mdblist). */
    private val services: Map<String, SyncSource>,
    private val cache: Cache,
    /** This box's own kept places. */
    private val local: () -> List<Position> = { emptyList() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
    /** Where the update behind a kept copy runs (tests run it at once). */
    private val background: (() -> Unit) -> Unit = defaultBackground(),
) {
    /** Called (on a background thread) when the update behind a kept copy brought something new. */
    @Volatile var onRefreshed: () -> Unit = {}

    /** The main source's name: an account's id, "combined", or null for none. */
    val source: String?
        get() = when {
            sync.combined -> Combined.NAME
            else -> sync.rows().firstOrNull { it.main }?.id?.takeIf { it in services }
        }

    /** The main source to ask, or null for none. */
    fun main(): SyncSource? = when (val s = source) {
        null -> null
        Combined.NAME -> Combined(sync.rows().filter { it.read }.mapNotNull { services[it.id] }, log)
        else -> services[s]
    }

    private fun k(what: String) = "sync:${source ?: "box"}:$what"

    /**
     * The history's own copies, ahead of the shared cache. The web's answers (at most 400 kept in memory) pushed them
     * out within seconds while Home loaded, and every read from disk then made a new copy of several megabytes, each
     * parsed again (the AM9 Pro's start-up on 22 Dec 2026: the Java heap went from 75 to 384 MB in a second just after
     * the history came in, with Home, the alerts and the rows all reading it).
     */
    private val own: Cache = LayeredCache(MemoryCache(16), cache)

    private val lock = Any()
    private val refreshing = AtomicBoolean(false)

    // ------------------------------------------------------------------------------------------------ places

    /** Saved places from the main source and this box, one per film or episode, newest first. */
    fun playback(): List<Position> {
        val kept = own.read(k("playback"))
        val rows = when {
            source == null -> emptyList()
            kept == null -> fetchPlayback() ?: emptyList()
            else -> {
                if (kept.until <= clock()) refreshLater()
                Position.listFromJson(kept.body).orEmpty()
            }
        }
        val just = justKeys()
        val history = keptCopy()
        val all = Merge.playback(listOf(rows, local()))
        return Merge.dropFinished(all, history).filter { p ->
            val done = just[p.ref.key()] ?: return@filter true
            p.pausedAt.take(19) > done.take(19)
        }
    }

    /** Asks the main source now and keeps the answer; null when it did not answer. */
    private fun fetchPlayback(): List<Position>? {
        val main = main() ?: return null
        return try {
            main.playback().also { own.write(k("playback"), Kept(Position.listToJson(it), clock() + PLAYBACK_TTL)) }
        } catch (e: Exception) {
            log("${main.name} playback failed: ${e.javaClass.simpleName}")
            null
        }
    }

    // ------------------------------------------------------------------------------------------------ history

    private var parsed: Pair<Kept, Watched>? = null
    private val parsing = Any()

    /**
     * The kept history as it is (no asking), parsed once per copy: one reader parses a new copy while the others wait
     * for it (they used to parse it each at once).
     */
    private fun keptCopy(): Watched = synchronized(parsing) {
        val kept = own.read(k("watched")) ?: return Watched()
        parsed?.let { (k0, w) -> if (k0 === kept || k0.body == kept.body) return w }
        val w = Watched.fromJson(kept.body) ?: Watched()
        parsed = kept to w
        return w
    }

    /**
     * The history as kept here now, never asking the account (a menu opening must not wait): empty when nothing is
     * kept yet, with what was finished on this box in the last hour.
     */
    fun keptWatched(): Watched = if (source == null) withJust(Watched()) else withJust(keptCopy().copyOf())

    /** Whether [ref] is in the history as kept here (or was finished here in the last hour), without copying it. */
    fun keptHas(ref: MediaRef): Boolean = (source != null && keptCopy().has(ref)) || justKeys().containsKey(ref.key())

    /** The account's watch history as kept here, with what was finished on this box in the last hour. */
    fun watched(): Watched {
        if (source == null) return withJust(Watched())
        val kept = own.read(k("watched"))
        val state = if (kept == null) {
            fetchWatched() ?: Watched()
        } else {
            if (kept.until <= clock()) refreshLater()
            keptCopy()
        }
        return withJust(state.copyOf())
    }

    /**
     * Asks for the whole history (one fetch at a time; a second caller waits for the first's copy). An account with
     * change marks (MDBList) is first asked whether anything changed. Null when it did not answer.
     */
    private fun fetchWatched(): Watched? = synchronized(lock) {
        val key = k("watched")
        val kept = own.read(key)
        if (kept != null && kept.until > clock()) return keptCopy()      // fetched by the caller this one waited for
        val main = main() ?: return null
        val now = clock()
        try {
            val marks = main.lastActivities()
            if (marks != null) {
                val marker = listOf("watched_at", "episode_watched_at", "season_watched_at").joinToString("|") { marks(it).str }
                val old = own.read(k("activity"))?.body
                own.write(k("activity"), Kept(marker, now + MONTH))
                if (kept != null && old == marker) {
                    own.write(key, Kept(kept.body, now + ACTIVITY_CHECK))
                    return keptCopy()
                }
            }
            val state = main.watched()
            val took = clock() - now
            if (took > 20_000) log("watch history from ${main.name} took ${took / 1000} s")
            val fresh = Kept(state.toJson(), clock() + if (marks != null) ACTIVITY_CHECK else WATCHED_TTL)
            own.write(key, fresh)
            // the answer is the parsed copy already: not written out and read back in (on the Shield, 25 Dec 2026, a
            // refresh after Stop made 488 MB of garbage in 2.8 s)
            synchronized(parsing) { parsed = fresh to state }
            state
        } catch (e: Exception) {
            log("${main.name} history failed: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Brings the kept places and history up to date behind the screen, once at a time. */
    private fun refreshLater() {
        if (!refreshing.compareAndSet(false, true)) return
        background {
            try {
                if (refresh()) onRefreshed()
            } finally {
                refreshing.set(false)
            }
        }
    }

    /** Up to date now (blocking): true when something new came. [force]: asked again even when the kept copy is fresh. */
    fun refresh(force: Boolean = false): Boolean = Busy.run("history: refresh") { refreshNow(force) }

    private fun refreshNow(force: Boolean): Boolean {
        if (source == null) return false
        var changed = false
        val p = own.read(k("playback"))
        if (force || p == null || p.until <= clock()) {
            val before = p?.body
            fetchPlayback()?.let { changed = changed || Position.listToJson(it) != before }
        }
        val w = own.read(k("watched"))
        if (force || w == null || w.until <= clock()) {
            val before = w?.body
            fetchWatched()
            changed = changed || own.read(k("watched"))?.body != before
        }
        return changed
    }

    // ------------------------------------------------------------------------- finished on this box a moment ago

    private fun just(): List<JsonObject> {
        val now = clock()
        return (parseJson(own.read(k("just"))?.body) as? JsonObject)("rows").arr.mapNotNull { it as? JsonObject }
            .filter { now - (it("at").long ?: 0) in 0 until JUST_WATCHED }
    }

    private fun justRef(row: JsonObject): MediaRef? = if (row("kind").str == "movie") MediaRef.movie(row("ids").obj)
    else MediaRef.ep(row("show_ids").obj, row("season").str.toIntOrNull(), row("episode").str.toIntOrNull())

    /** {title's key: when it was finished here} */
    private fun justKeys(): Map<String, String> = just().mapNotNull { r -> justRef(r)?.let { it.key() to r("when").str } }.toMap()

    private fun withJust(state: Watched): Watched {
        for (row in just()) {
            val ref = justRef(row) ?: continue
            // watched again here: the later date stands (a title watched before kept its old date, so a place stopped
            // since was not seen as finished, and the title stayed in Continue Watching until the account was asked)
            val was = state.whenOf(ref)
            if (was != null && was >= row("when").str) continue
            if (ref.film) state.addMovie(ref.ids, row("when").str) else state.addEpisode(ref.showIds, ref.season, ref.episode, row("when").str)
        }
        return state
    }

    /**
     * Something stopped playing here: the kept places are asked again soon (stale now), and a film or episode played
     * past [DONE_PERCENT] counts as watched at once, before the account says so.
     */
    fun stopped(ref: MediaRef?, percent: Double) {
        own.read(k("playback"))?.let { own.write(k("playback"), Kept(it.body, 0)) }
        if (ref == null || percent < DONE_PERCENT) return
        val rows = just().filter { justRef(it)?.key() != ref.key() }.map { r -> r.mapValues { it.value as Any? } } + mapOf(
            "at" to clock(), "kind" to if (ref.film) "movie" else "episode", "ids" to ref.ids, "show_ids" to ref.showIds,
            "season" to ref.season, "episode" to ref.episode, "when" to isoOfMs(clock()),
        )
        own.write(k("just"), Kept(body(mapOf("rows" to rows)), clock() + JUST_WATCHED))
    }

    /**
     * Marked as watched or unwatched from a menu (the write to the accounts is [SyncWrites.watched]): the kept copy
     * shows it at once. Watched ones count as finished here a moment ago; unwatched ones leave that list and the kept
     * history, until the account's own answer replaces it.
     */
    fun marked(refs: List<MediaRef>, on: Boolean) {
        if (refs.isEmpty()) return
        if (on) {
            val keys = refs.map { it.key() }.toSet()
            val now = clock()
            val rows = just().filter { justRef(it)?.key() !in keys }.map { r -> r.mapValues { it.value as Any? } } + refs.map { ref ->
                mapOf(
                    "at" to now, "kind" to if (ref.film) "movie" else "episode", "ids" to ref.ids, "show_ids" to ref.showIds,
                    "season" to ref.season, "episode" to ref.episode, "when" to isoOfMs(now),
                )
            }
            own.write(k("just"), Kept(body(mapOf("rows" to rows)), now + JUST_WATCHED))
            return
        }
        val keys = refs.map { it.key() }.toSet()
        val left = just().filter { justRef(it)?.key() !in keys }.map { r -> r.mapValues { it.value as Any? } }
        own.write(k("just"), Kept(body(mapOf("rows" to left)), clock() + JUST_WATCHED))
        val kept = own.read(k("watched")) ?: return
        val w = Watched.fromJson(kept.body) ?: return
        refs.forEach(w::remove)
        own.write(k("watched"), Kept(w.toJson(), kept.until))
    }

    companion object {
        const val PLAYBACK_TTL = 180_000L
        const val WATCHED_TTL = 1_800_000L
        const val ACTIVITY_CHECK = 600_000L
        const val JUST_WATCHED = 3_600_000L
        const val MONTH = 30L * 24 * 3_600_000
        const val DONE_PERCENT = 90.0

        private fun defaultBackground(): (() -> Unit) -> Unit {
            val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "watch-data").apply { isDaemon = true } }
            return { job -> pool.execute { runCatching(job) } }
        }
    }
}

/** A copy that can be added to without touching the kept one. */
fun Watched.copyOf(): Watched {
    val w = Watched()
    w.movies.putAll(movies)
    episodes.forEach { (k, v) -> w.episodes[k] = LinkedHashMap(v) }
    w.showIds.putAll(showIds)
    return w
}
