package com.prismtv.core.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/*
 * The Control Centre's network panel (Trung's pick A6 from the three-app comparison, 1 Jan 2027): the launcher's own
 * Connection panel (Prism TV Launcher's system/ConnectionCheck.kt), brought over. What the box can tell about its
 * network, an internet check and a download speed test; the reading of the network itself is Android's
 * (NetInfoAndroid). Nothing here is logged: the addresses are the person's own network.
 */

/**
 * What the panel says about the box's network. All of it is readable without a permission prompt, except the Wi-Fi
 * network's name: Android hides that from apps without location access, so [name] is then just "Wi-Fi".
 */
data class NetDetails(
    val connected: Boolean,
    val ethernet: Boolean,
    val name: String,
    /** Wi-Fi signal in dBm, when Android says. */
    val rssi: Int? = null,
    /** "5 GHz · Channel 44". */
    val band: String? = null,
    /** "Wi-Fi 6". */
    val standard: String? = null,
    /** Wi-Fi's link rate, or the Ethernet port's speed (when the box lets apps read it), in Mbit/s. */
    val linkMbps: Int? = null,
    val ip: String? = null,
    val router: String? = null,
    val dns: String? = null,
    /** Android's own internet check passed on this network. */
    val validated: Boolean = false,
    /** The network wants a sign-in page first (hotel Wi-Fi). */
    val signIn: Boolean = false,
) {
    val fiveGhzOrMore: Boolean get() = band != null && !band.startsWith("2.4")

    companion object {
        val Offline = NetDetails(connected = false, ethernet = false, name = "Not Connected")
    }
}

/** The internet check that runs whenever the panel opens: a few tiny requests, about 10 KB. */
sealed interface InternetState {
    data object Idle : InternetState
    data object Checking : InternetState

    /** Online. [pingMs] is null when only the fallback check got through (the test server can't be reached). */
    data class Online(val pingMs: Int?, val jitterMs: Int?) : InternetState
    data class Problem(val title: String, val hint: String) : InternetState
}

data class SpeedResult(
    val mbps: Double,
    val pingMs: Int?,
    val jitterMs: Int?,
    /** What the test downloaded. */
    val bytes: Long,
    /** When it ran (System.currentTimeMillis). */
    val at: Long,
) {
    /** Kept between runs of the app ("Tested 3:42 PM"): "mbps|ping|jitter|bytes|at". */
    fun kept(): String = listOf(mbps, pingMs ?: -1, jitterMs ?: -1, bytes, at).joinToString("|")

    companion object {
        fun fromKept(s: String): SpeedResult? {
            val p = s.split('|')
            if (p.size != 5) return null
            val at = p[4].toLongOrNull()?.takeIf { it > 0 } ?: return null
            return SpeedResult(
                mbps = p[0].toDoubleOrNull() ?: return null,
                pingMs = p[1].toIntOrNull()?.takeIf { it >= 0 },
                jitterMs = p[2].toIntOrNull()?.takeIf { it >= 0 },
                bytes = p[3].toLongOrNull() ?: 0L,
                at = at,
            )
        }
    }
}

sealed interface SpeedState {
    data object Idle : SpeedState

    /** [mbps]: the speed over the last second (null until there's enough to say). */
    data class Running(val pinging: Boolean, val mbps: Double?, val fraction: Float, val bytes: Long) : SpeedState
    data class Done(val result: SpeedResult) : SpeedState
    data class Failed(val message: String) : SpeedState
}

/** The arithmetic and words behind the panel, kept apart so the unit tests can check them. */
object NetMath {

    /** "5 GHz · Channel 44" from a Wi-Fi frequency in MHz. */
    fun band(freq: Int): String? {
        if (freq <= 0) return null
        val (band, channel) = when {
            freq == 2484 -> "2.4 GHz" to 14
            freq in 2400..2500 -> "2.4 GHz" to (freq - 2407) / 5
            freq in 4900..5899 -> "5 GHz" to (freq - 5000) / 5
            freq in 5925..7125 -> "6 GHz" to (freq - 5950) / 5
            else -> return null
        }
        return "$band · Channel $channel"
    }

    /** WifiInfo.getWifiStandard(): 4 = 802.11n, 5 = ac, 6 = ax, 8 = be. */
    fun wifiStandard(std: Int, freq: Int): String? = when (std) {
        4 -> "Wi-Fi 4"
        5 -> "Wi-Fi 5"
        6 -> if (freq >= 5925) "Wi-Fi 6E" else "Wi-Fi 6"
        7 -> "WiGig"
        8 -> "Wi-Fi 7"
        else -> null
    }

    /** Signal quality in words, from dBm, with 1–4 bars. */
    fun signal(rssi: Int): Pair<String, Int> = when {
        rssi >= -55 -> "Excellent" to 4
        rssi >= -65 -> "Good" to 3
        rssi >= -72 -> "Fair" to 2
        else -> "Weak" to 1
    }

    /** What a download speed means for streaming. */
    fun verdict(mbps: Double): String = when {
        mbps >= 50 -> "Plenty for 4K HDR streaming, with room to spare."
        mbps >= 25 -> "Fast enough for 4K HDR streaming."
        mbps >= 15 -> "Fine for 4K on most apps. Some may drop to HD."
        mbps >= 5 -> "Fine for HD. 4K may buffer or drop to HD."
        mbps >= 3 -> "Enough for SD. HD may buffer."
        else -> "Too slow for smooth streaming."
    }

    /** What might be slowing the box down, from what the panel knows. */
    fun hint(d: NetDetails?, r: SpeedResult): String? = when {
        d == null || !d.connected || d.ethernet -> if ((r.pingMs ?: 0) >= 100) "High ping: live TV and games may lag." else null
        d.rssi != null && d.rssi < -70 -> "The Wi-Fi signal is weak here. A router nearer the TV, or Ethernet, would help."
        d.band != null && !d.fiveGhzOrMore && r.mbps < 50 -> "On 2.4 GHz. A 5 GHz network, if the router has one, is usually faster."
        (r.pingMs ?: 0) >= 100 -> "High ping: live TV and games may lag."
        else -> null
    }

    /** "243", or "8.4" under 10 Mbit/s. */
    fun mbpsText(mbps: Double): String = if (mbps < 10) "%.1f".format(mbps) else "%.0f".format(mbps)

    /** "1 Gbps", "866 Mbps". */
    fun linkText(mbps: Int): String = if (mbps >= 1000 && mbps % 1000 == 0) "${mbps / 1000} Gbps" else "$mbps Mbps"

    /**
     * The download speed from (time ms, bytes) samples of a test: everything after the first second (or the first 30%
     * of a short test), while connections were still speeding up, is what counts.
     */
    fun mbps(samples: List<LongArray>): Double? {
        val end = samples.lastOrNull() ?: return null
        if (end[0] <= 0 || end[1] <= 0) return null
        val skip = minOf(1000L, end[0] * 3 / 10)
        val from = samples.lastOrNull { it[0] <= skip } ?: longArrayOf(0, 0)
        val ms = end[0] - from[0]
        val bytes = end[1] - from[1]
        if (ms <= 0 || bytes <= 0) return null
        return bytes * 8.0 / ms / 1000.0
    }

    /** Median round trip, and jitter (the average change from one round trip to the next). */
    fun pingAndJitter(times: List<Double>): Pair<Int, Int>? {
        if (times.isEmpty()) return null
        val sorted = times.sorted()
        val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        val jitter = if (times.size < 2) 0.0 else times.zipWithNext { a, b -> abs(b - a) }.average()
        return Math.round(median).toInt().coerceAtLeast(1) to Math.round(jitter).toInt()
    }
}

/** Online, or what's wrong. Blocking: call off the main thread. */
object InternetCheck {
    /**
     * Online, or what's wrong: not connected, a sign-in page, names (DNS) not resolving, or no way out to the
     * internet. The test server is tried first (its ping is the panel's), then Google's connectivity check, so a
     * blocked test server alone doesn't read as "no internet".
     */
    fun check(d: NetDetails): InternetState {
        if (!d.connected) return InternetState.Problem("Not Connected", "Connect to Wi-Fi or plug in Ethernet in Network Settings.")
        if (d.signIn) return InternetState.Problem("Sign-In Needed", "This network wants you to sign in before the TV can go online. Open Network Settings.")
        runCatching { SpeedTest.ping(null) }.getOrNull()?.let { return InternetState.Online(it.first, it.second) }
        val dnsWorks = runCatching { InetAddress.getByName("www.google.com") }.isSuccess
        if (!dnsWorks) {
            return InternetState.Problem("Can’t Look Up Websites", "The network isn’t answering name lookups (DNS). Restarting the router usually fixes it.")
        }
        val google = runCatching {
            val c = URL("https://www.google.com/generate_204").openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.useCaches = false
            try {
                c.responseCode in 200..399
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
        return if (google) InternetState.Online(null, null)
        else InternetState.Problem("No Internet", "The TV is on the network, but the internet can’t be reached. Restarting the router usually fixes it.")
    }
}

/**
 * The download speed test, against Cloudflare's free speed test server (speed.cloudflare.com, the one behind its own
 * speed test page: no account or key, and its nearest data centre answers). It downloads [MAX_BYTES] at most and stops
 * after [MAIN_MS] on slower connections, so a test uses no more than about 50 MB, and much less below 50 Mbit/s.
 * Blocking: call off the main thread.
 */
object SpeedTest {
    private const val BASE = "https://speed.cloudflare.com/__down?bytes="
    const val MAX_BYTES = 50_000_000L
    private const val MAIN_MS = 7_000L
    private const val WORKERS = 4

    /** Roughly what the ping's six requests and the TLS setup cost, for "Used 48 MB". */
    private const val PING_BYTES = 12_000L

    class NoData : IOException("no data")

    /** One test's open connections, so Stop can close them mid-download. */
    class Run {
        val stop = AtomicBoolean(false)
        val open = ConcurrentLinkedQueue<HttpURLConnection>()
        fun cancel() {
            stop.set(true)
            open.forEach { runCatching { it.disconnect() } }
        }
    }

    private fun connect(bytes: Long, run: Run?): HttpURLConnection {
        val c = URL(BASE + bytes).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.useCaches = false
        // Android asks for gzip on its own: the test needs the bytes as they are
        c.setRequestProperty("Accept-Encoding", "identity")
        run?.open?.add(c)
        return c
    }

    /**
     * Ping: six tiny requests on one connection. The first sets the connection up (DNS, TCP, TLS) and isn't counted;
     * the server's own time for each (its Server-Timing header) is taken off the rest.
     */
    fun ping(run: Run?, count: Int = 6): Pair<Int, Int> {
        val times = ArrayList<Double>()
        for (i in 0 until count) {
            if (run?.stop?.get() == true) throw IOException("stopped")
            val t0 = System.nanoTime()
            val c = connect(0, run)
            try {
                val code = c.responseCode
                val t1 = System.nanoTime()
                if (code !in 200..299) throw IOException("HTTP $code")
                c.inputStream.use { s -> while (s.read() >= 0) Unit }
                val server = serverMillis(c.getHeaderField("Server-Timing"))
                if (i > 0) times += ((t1 - t0) / 1e6 - server).coerceAtLeast(0.5)
            } finally {
                run?.open?.remove(c)
            }
        }
        return NetMath.pingAndJitter(times) ?: throw IOException("no ping")
    }

    /** "cfRequestDuration;dur=11.99" → 11.99. */
    private fun serverMillis(h: String?): Double =
        h?.let { Regex("dur=([0-9.]+)").find(it)?.groupValues?.get(1)?.toDoubleOrNull() } ?: 0.0

    /**
     * Ping, then the download: [WORKERS] downloads at once share [MAX_BYTES], sampled every 100 ms until they finish
     * or [MAIN_MS] passes. [progress] gets (pinging, Mbit/s over the last second, 0–1, bytes), on this thread.
     */
    fun run(run: Run, progress: (Boolean, Double?, Float, Long) -> Unit): SpeedResult {
        progress(true, null, 0f, 0)
        val (pingMs, jitterMs) = ping(run)
        progress(false, null, 0.03f, 0)
        val total = AtomicLong()
        val lastByte = AtomicLong()
        val failure = AtomicReference<Throwable?>(null)
        val start = System.nanoTime()
        val each = MAX_BYTES / WORKERS
        val workers = (0 until WORKERS).map {
            Thread({
                try {
                    fetch(each, run, total, lastByte)
                } catch (e: Throwable) {
                    if (!run.stop.get()) failure.compareAndSet(null, e)
                }
            }, "prism-speed-$it").apply { isDaemon = true; start() }
        }
        val samples = ArrayList<LongArray>()
        try {
            while (!run.stop.get()) {
                Thread.sleep(100)
                val ms = (System.nanoTime() - start) / 1_000_000
                val bytes = total.get()
                samples += longArrayOf(ms, bytes)
                val recent = samples.lastOrNull { it[0] <= ms - 1000 } ?: samples.first()
                val live = if (ms - recent[0] >= 300 && bytes > recent[1]) (bytes - recent[1]) * 8.0 / (ms - recent[0]) / 1000.0 else null
                val fraction = maxOf(ms.toFloat() / MAIN_MS, bytes.toFloat() / MAX_BYTES).coerceIn(0f, 1f)
                progress(false, live, 0.03f + 0.97f * fraction, bytes)
                if (ms >= MAIN_MS || workers.none { it.isAlive }) break
            }
        } finally {
            val stopped = run.stop.get()
            run.cancel()
            if (stopped) throw IOException("stopped")
        }
        workers.forEach { it.join(1000) }
        // the last sample, at the moment the last byte came in when the downloads finished before time
        val bytes = total.get()
        if (bytes >= MAX_BYTES - WORKERS) {
            val ms = (lastByte.get() - start) / 1_000_000
            if (ms > 0) {
                samples.removeAll { it[0] >= ms }
                samples += longArrayOf(ms, bytes)
            }
        }
        val mbps = NetMath.mbps(samples)
        if (mbps == null || bytes < 100_000) throw (failure.get() ?: NoData())
        return SpeedResult(mbps, pingMs, jitterMs, bytes + PING_BYTES, System.currentTimeMillis())
    }

    private fun fetch(bytes: Long, run: Run, total: AtomicLong, lastByte: AtomicLong) {
        if (run.stop.get()) return
        val c = connect(bytes, run)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val buf = ByteArray(64 * 1024)
            c.inputStream.use { s ->
                while (!run.stop.get()) {
                    val n = s.read(buf)
                    if (n < 0) break
                    total.addAndGet(n.toLong())
                    lastByte.set(System.nanoTime())
                }
            }
        } finally {
            run.open.remove(c)
        }
    }
}
