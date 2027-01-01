package com.prismtv.core.browse

import com.prismtv.core.net.Cache
import com.prismtv.core.net.Http
import com.prismtv.core.net.Kept
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OMDb (the add-on's omdb.py, 0.99.1): a title's major award as its card tag ("Oscar Winner", "Emmy Nominee"), his
 * ask of 20 Nov 2026 ("awards: Oscar, Emmy, Golden Globe, BAFTA"); TMDb has no awards. Settings › Accounts › OMDb API
 * key (each person's own, free); with no key nothing is asked.
 *
 * Cards only read what is kept: a title not asked about yet goes on a list that is asked in the background, a few at a
 * time, so a row never waits for OMDb, and its tag shows the next time the row is made (as the add-on). Answers and
 * misses are kept a month. A free key allows 1,000 questions a day: at most [DAY_MOST] are asked, and a refusal (a
 * wrong key, the day's limit) stops the asking for an hour. The key is never logged or kept anywhere but the setting.
 */
class Omdb(
    private val http: Http,
    private val cache: Cache,
    private val key: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
    /** Where the list is asked: a background thread of its own (tests: at once). */
    private val run: (() -> Unit) -> Unit = { job -> POOL.execute(job) },
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    private val queue = LinkedHashMap<String, String>()
    private var draining = false

    private fun keyNow(): String = key().trim()

    /** (the key its answer is kept under, OMDb's question without the key), or null. */
    private fun ident(t: Title): Pair<String, String>? {
        if (t.imdb.isNotEmpty()) return t.imdb to "i=${enc(t.imdb)}"
        // OMDb knows titles by their English name only
        val name = t.englishTitle
        if (name.isEmpty() || (t.kind != Kind.MOVIE && t.kind != Kind.TV)) return null
        val type = if (t.kind == Kind.TV) "series" else "movie"
        val year = t.year?.toString().orEmpty()
        val q = "t=${enc(name)}&type=$type" + (if (year.isNotEmpty()) "&y=$year" else "")
        return "${if (t.kind == Kind.TV) "tv" else "movie"}|${name.lowercase()}|$year" to q
    }

    /** The Awards line when it is kept ("" for none), null when OMDb hasn't been asked yet. No network. */
    fun cached(t: Title): String? {
        if (keyNow().isEmpty()) return ""
        val (id, _) = ident(t) ?: return ""
        val kept = cache.read("omdb:awards:$id")?.takeIf { it.until > clock() } ?: return null
        return if (kept.body == "N/A") "" else kept.body
    }

    /**
     * An award as the tag where nothing is happening with the title (catalogs.add_awards): a card with a tag already
     * (Coming Soon, New Season, a finale, New Release …) keeps it. Titles not asked about yet are asked in the background.
     */
    fun addAwards(items: List<Title>): List<Title> {
        if (keyNow().isEmpty()) return items
        val unknown = ArrayList<Title>()
        val out = items.map { t ->
            if ((t.kind != Kind.MOVIE && t.kind != Kind.TV) || t.tag.isNotEmpty()) return@map t
            val text = cached(t)
            if (text == null) {
                unknown += t
                t
            } else {
                awardTag(text).takeIf { it.isNotEmpty() }?.let { t.copy(tag = it) } ?: t
            }
        }
        if (unknown.isNotEmpty()) want(unknown)
        return out
    }

    /** Puts the titles whose awards aren't known yet on the list, and starts asking if it isn't already. */
    fun want(items: List<Title>) {
        var start = false
        synchronized(queue) {
            for (t in items) {
                val (id, q) = ident(t) ?: continue
                if (id in queue || cache.read("omdb:awards:$id")?.takeIf { it.until > clock() } != null) continue
                queue[id] = q
            }
            while (queue.size > WANT_MOST) queue.remove(queue.keys.first())
            if (queue.isNotEmpty() && !draining) {
                draining = true
                start = true
            }
        }
        if (start) run { drain() }
    }

    /** Asks the list a batch at a time, [BATCH_GAP_MS] apart (the add-on's service tick), until it is empty or stopped. */
    private fun drain() {
        try {
            while (true) {
                val batch = synchronized(queue) {
                    val b = queue.entries.take(BATCH).map { it.key to it.value }
                    b.forEach { queue.remove(it.first) }
                    b
                }
                if (batch.isEmpty()) return
                if (!askBatch(batch)) {
                    synchronized(queue) { queue.clear() }
                    return
                }
                pause(BATCH_GAP_MS)
            }
        } finally {
            synchronized(queue) { draining = false }
        }
    }

    /** One batch (omdb.tick); false when the asking stops (no key, a refusal, the day's limit). */
    private fun askBatch(batch: List<Pair<String, String>>): Boolean {
        val k = keyNow()
        if (k.isEmpty()) return false
        val now = clock()
        if (cache.read(PAUSE_KEY)?.takeIf { it.until > now } != null) return false
        val dayKey = "omdb:day:${today()}"
        val used = cache.read(dayKey)?.takeIf { it.until > now }?.body?.toIntOrNull() ?: 0
        val todo = batch.filter { (id, _) -> cache.read("omdb:awards:$id")?.takeIf { it.until > now } == null }.take(maxOf(0, DAY_MOST - used))
        if (todo.isEmpty()) return used < DAY_MOST
        cache.write(dayKey, Kept((used + todo.size).toString(), now + 2 * DAY_MS))
        val refused = AtomicBoolean(false)
        val threads = todo.chunked((todo.size + ASK_AT_ONCE - 1) / ASK_AT_ONCE).map { part ->
            Thread {
                for ((id, q) in part) {
                    when (ask(k, id, q)) {
                        Asked.REFUSED -> refused.set(true)
                        else -> Unit
                    }
                }
            }.also { it.start() }
        }
        threads.forEach { it.join() }
        if (refused.get()) cache.write(PAUSE_KEY, Kept("1", clock() + PAUSE_MS))
        return !refused.get()
    }

    private enum class Asked { KEPT, REFUSED, FAILED }

    private fun ask(k: String, id: String, q: String): Asked {
        val a = runCatching { http.get("$BASE?apikey=${enc(k)}&$q") }.getOrNull() ?: return Asked.FAILED
        if (a.status == 401 || a.status == 403) return Asked.REFUSED
        if (!a.ok) return Asked.FAILED
        val d = parseJson(a.body) as? JsonObject ?: return Asked.FAILED
        val text = if (d["Response"].str == "True") d["Awards"].str else ""
        cache.write("omdb:awards:$id", Kept(text.ifEmpty { "N/A" }, clock() + KEEP_MS))
        return Asked.KEPT
    }

    companion object {
        const val SETTING = "omdb_api_key"
        private const val BASE = "https://www.omdbapi.com/"
        private const val DAY_MS = 24 * 3600 * 1000L
        const val KEEP_MS = 30 * DAY_MS
        const val PAUSE_MS = 3600 * 1000L
        private const val PAUSE_KEY = "omdb:pause"
        const val WANT_MOST = 200
        const val BATCH = 8
        const val ASK_AT_ONCE = 4
        const val DAY_MOST = 900
        const val BATCH_GAP_MS = 3_000L

        private val POOL = Executors.newSingleThreadExecutor { r -> Thread(r, "prism-omdb").apply { isDaemon = true } }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        private val AWARDS = listOf("Oscar" to "Oscar", "Primetime Emmy" to "Emmy", "Emmy" to "Emmy", "Golden Globe" to "Golden Globe", "BAFTA" to "BAFTA")

        /**
         * The card's tag from the Awards line (omdb.award_tag): a win of the biggest award named ("Oscar Winner"),
         * else a nomination ("Oscar Nominee"); "" when it names none of the four.
         */
        fun awardTag(text: String): String {
            for ((word, short) in AWARDS) {
                if (Regex("\\bWon \\d+ ${word}s?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "$short Winner"
            }
            for ((word, short) in AWARDS) {
                if (Regex("\\bNominated for \\d+ ${word}s?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "$short Nominee"
            }
            return ""
        }
    }
}
