package com.prismtv.core.sync

import com.prismtv.core.diag.Busy
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A main source made of every signed-in account at once (the add-on's sync/combined.py; his words: "aggregate all
 * sources together, but make sure there's no duplication, and in terms of progress, the one with the latest").
 *
 * - No duplicates: services name a title by different numbers; two entries are the same title when they share any
 *   one number, and a title's numbers are pooled, so an entry carrying two kinds joins what two services each knew
 *   by one.
 * - The latest wins: of several places for one film or episode, the one paused most recently; a watched mark keeps
 *   its latest date. A place older than a watched mark of the same film or episode is dropped ([dropFinished]).
 * - A service that fails is left out of that answer; the others still count.
 */
object Merge {
    val KINDS = listOf("tmdb", "imdb", "tvdb", "trakt", "simkl")

    /** One title known by several numbers (compared by identity). */
    private class Rec {
        val ids = LinkedHashMap<String, String>()
        var into: Rec? = null

        fun final(): Rec {
            var t = this
            while (true) t = t.into ?: return t
        }
    }

    /** Titles known by several kinds of number: [of] gives one shared record for the same title. */
    private class Titles {
        val byNumber = HashMap<Pair<String, String>, Rec>()

        fun of(ids: Map<String, String>): Rec {
            val numbers = KINDS.filter { it in ids }.map { it to ids.getValue(it) }
            val found = ArrayList<Rec>()
            for (n in numbers) {
                val t = byNumber[n] ?: continue
                if (found.none { it === t }) found += t
            }
            val title = found.firstOrNull() ?: Rec()
            for (other in found.drop(1)) {      // this entry joins titles that were apart until now
                other.ids.forEach { (k, v) -> title.ids.putIfAbsent(k, v) }
                for ((n, owner) in byNumber.entries.toList()) if (owner === other) byNumber[n] = title
                other.into = title
            }
            ids.forEach { (k, v) -> title.ids.putIfAbsent(k, v) }
            numbers.forEach { byNumber[it] = title }
            return title
        }
    }

    /** One list of places out of several services' lists: one per film or episode, the most recently paused; newest first. */
    fun playback(lists: List<List<Position>>): List<Position> {
        val movies = Titles()
        val shows = Titles()
        val seen = ArrayList<Pair<Rec, Position>>()
        for (rows in lists) for (p in rows) {
            seen += (if (p.ref.film) movies.of(p.ref.ids) else shows.of(p.ref.showIds)) to p
        }
        val best = LinkedHashMap<Triple<Rec, Int?, Int?>, Pair<Rec, Position>>()
        for ((t0, p) in seen) {
            val t = t0.final()
            val key = Triple(t, p.ref.season, p.ref.episode)
            val kept = best[key]
            if (kept == null || p.pausedAt > kept.second.pausedAt) best[key] = t to p
        }
        return best.values.mapNotNull { (t, p) ->
            val r = p.ref
            val ref = if (r.film) MediaRef.movie(t.ids, r.title, r.year) else MediaRef.ep(t.ids, r.season, r.episode, r.ids, r.title, r.year)
            ref?.let { Position(it, p.percent, p.pausedAt, p.source) }
        }.sortedByDescending { it.pausedAt }
    }

    /** [rows] without the places whose film or episode has a later watched mark in [watched]: finished afterwards. */
    fun dropFinished(rows: List<Position>, watched: Watched): List<Position> {
        val films = HashMap<Pair<String, String>, String>()
        val shows = HashMap<Pair<String, String>, Map<Pair<Int, Int>, String>>()
        for ((ref, w) in watched.movies.values) for (k in KINDS) ref.ids[k]?.let { films[k to it] = w }
        for ((key, eps) in watched.episodes) {
            val ids = watched.showIds[key].orEmpty()
            for (k in KINDS) ids[k]?.let { shows[k to it] = eps }
        }
        return rows.filter { p ->
            val r = p.ref
            val whenDone: String? = if (r.film) {
                KINDS.mapNotNull { k -> r.ids[k]?.let { films[k to it] } }.maxOrNull()
            } else {
                var w: String? = null
                for (k in KINDS) {
                    val eps = r.showIds[k]?.let { shows[k to it] } ?: continue
                    eps[r.season!! to r.episode!!]?.let { w = maxOf(w ?: "", it) }
                }
                w
            }
            !(whenDone != null && whenDone.isNotEmpty() && p.pausedAt.isNotEmpty() && whenDone > p.pausedAt)
        }
    }

    /** One history out of several: every film and episode once, with its latest date. */
    fun watched(states: List<Watched?>): Watched {
        val movies = Titles()
        val shows = Titles()
        val films = ArrayList<Triple<Rec, MediaRef, String>>()
        val episodes = ArrayList<Pair<Rec, Triple<Int, Int, String>>>()
        for (state in states) {
            state ?: continue
            for ((ref, w) in state.movies.values) films += Triple(movies.of(ref.ids), ref, w)
            for ((key, rows) in state.episodes) {
                val t = shows.of(state.showIds[key].orEmpty())
                for ((se, w) in rows) episodes += t to Triple(se.first, se.second, w)
            }
        }
        val out = Watched()
        val latestFilm = LinkedHashMap<Rec, Triple<Rec, MediaRef, String>>()
        for ((t0, ref, w) in films) {
            val t = t0.final()
            val kept = latestFilm[t]
            if (kept == null || w > kept.third) latestFilm[t] = Triple(t, ref, w)
        }
        for ((t, ref, w) in latestFilm.values) out.addMovie(t.ids, w, ref.title, ref.year)
        val latestEp = LinkedHashMap<Triple<Rec, Int, Int>, String>()
        for ((t0, e) in episodes) {
            val key = Triple(t0.final(), e.first, e.second)
            val kept = latestEp[key]
            if (kept == null || e.third > kept) latestEp[key] = e.third
        }
        val showOf = HashMap<Rec, Watched.Show?>()
        for ((k, w) in latestEp) {
            val show = if (k.first in showOf) showOf[k.first] else out.show(k.first.ids).also { showOf[k.first] = it }
            show?.add(k.second, k.third, w)
        }
        return out
    }
}

/** Reads from every signed-in tracking service at once, side by side. [log] hears which failed. */
class Combined(sources: List<SyncSource>, private val log: (String) -> Unit = {}) : SyncSource {
    override val name = NAME
    private val sources = sources.filter { it.ready() }
    override fun ready() = sources.isNotEmpty()

    /** Every account's answer, in the accounts' order; [SyncTrouble] when none answered at all. */
    private fun <T> ask(what: String, call: (SyncSource) -> T): List<T> {
        if (sources.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(sources.size)
        try {
            val jobs = sources.map { s -> s to pool.submit<T> { Busy.run("history: ${s.name} $what") { call(s) } } }
            val out = jobs.mapNotNull { (s, job) ->
                try {
                    job.get(10, TimeUnit.MINUTES)
                } catch (e: Exception) {
                    log("${s.name} $what failed (combined): ${(e.cause ?: e).javaClass.simpleName}")
                    null
                }
            }
            if (out.isEmpty()) throw SyncTrouble("no account answered")
            return out
        } finally {
            pool.shutdownNow()
        }
    }

    override fun playback(): List<Position> = Merge.playback(ask("playback") { it.playback() })

    override fun watched(): Watched = Merge.watched(ask("watched") { it.watched() })

    companion object {
        const val NAME = "combined"
    }
}
