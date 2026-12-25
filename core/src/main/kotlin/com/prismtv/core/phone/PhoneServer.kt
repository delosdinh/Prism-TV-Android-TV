package com.prismtv.core.phone

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The phone app's web server (the add-on's phone.py server, hardened as the launcher's Phone Companion): on the box's
 * home-network address only, on the first free port of 47140 to 47149 (so the address stays the same), answering
 * phones on the local network alone, only for its own address as the Host (a website can't reach it through a DNS
 * trick). The page itself holds nothing private; everything it asks goes sealed to POST /api ([PhoneSeal]) under the
 * address's secret, which the code carries after a "#" ("http://192.168.1.20:47140/#k=…") and so never crosses the
 * network. The secret is kept, so a phone that scanned the code once finds the box again. Nothing typed or pasted is
 * logged.
 */
class PhoneServer(
    /** The address's secret: kept in the settings; [newKey] makes one. */
    private val key: () -> String,
    private val handle: (PhoneRequest) -> PhoneAnswer,
    /** Tests only: also answer 127.0.0.1. */
    private val allowLoopback: Boolean = false,
    private val log: (String) -> Unit = {},
    /**
     * Watch here's films (GET /watch/<token>/<file>, [com.prismtv.core.watch.WatchHere.answer]): fetched by the phone's
     * own video player, which can't seal its requests, so the long random token in the path is the key. The path and
     * the Range header in; the answer and its extra headers out, or null when there is no such film.
     */
    private val media: ((path: String, range: String?) -> Pair<PhoneAnswer, List<Pair<String, String>>>?)? = null,
) {
    companion object {
        val PORTS = 47140..47149
        const val MAX_BODY = 256 * 1024
        /** A backup file put back from the phone. */
        const val MAX_RESTORE = 4 * 1024 * 1024
        /** A sealed request: a backup put back or one of your font files at most, and the seal. */
        val MAX_SEALED = maxOf(MAX_RESTORE, com.prismtv.core.looks.OwnFonts.MAX_BYTES.toInt()) + 1024
        /** The secret's length (letters and digits: about 124 bits). */
        const val KEY_LENGTH = 24
        private const val MAX_CONNECTIONS = 12
        private const val READ_TIMEOUT_MS = 15_000

        /**
         * The page's rules for the browser: its own inline script and styles, pictures from anywhere (TMDb's), its own
         * API, and films from the box (Watch here) or straight from a source that the phone plays as it is.
         */
        const val PAGE_POLICY = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; " +
            "img-src 'self' https: data: blob:; media-src 'self' https: http: blob:; connect-src 'self'; base-uri 'none'; " +
            "form-action 'none'; frame-ancestors 'none'"
        /** Where Watch here's films are served. */
        const val MEDIA_PREFIX = "/watch/"

        /** A new secret: [KEY_LENGTH] letters and digits (the add-on's 12 were in the path, and readable on the Wi-Fi). */
        fun newKey(): String {
            val rng = SecureRandom()
            val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
            return String(CharArray(KEY_LENGTH) { abc[rng.nextInt(abc.length)] })
        }

        /** A secret made before the requests were sealed (12 letters, in the path): a new one is made in its place. */
        fun isOld(key: String): Boolean = key.length < KEY_LENGTH

        /** Addresses on the same home network: 10/8, 172.16/12, 192.168/16, 169.254/16 and 100.64/10 (some mesh routers). */
        fun isLocal(a: InetAddress, loopback: Boolean = false): Boolean {
            if (a !is Inet4Address) return false
            if (a.isSiteLocalAddress || a.isLinkLocalAddress) return true
            if (loopback && a.isLoopbackAddress) return true
            val b = a.address
            return (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
        }

        /** A GET of the page: the address itself, and an address kept from before (its old key in the path). */
        fun isPage(path: String): Boolean {
            val p = path.trim('/')
            return p.isEmpty() || p == "index.html" || p.matches(Regex("[a-z0-9]{12}")) || p.matches(Regex("[a-z0-9]{12}/index\\.html"))
        }
    }

    private val rng = SecureRandom()
    private val seen = SeenNonces()

    /** The clock the sealed requests' times are held to (tests change it). */
    internal var now: () -> Long = System::currentTimeMillis

    @Volatile private var socket: ServerSocket? = null
    @Volatile var address: InetAddress? = null
        private set
    @Volatile var port: Int = 0
        private set
    val running: Boolean get() = socket?.isClosed == false

    private val pool = ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "PrismPhone").apply { isDaemon = true }
    }

    /** "http://ip:port/#k=secret" for the code on the TV, or "" when not running (more goes after it with "&"). */
    val link: String get() = if (running) "http://${address?.hostAddress}:$port/#k=${key()}" else ""

    /** Listens on [addr], on the first free port of [PORTS]. False when none was free. */
    @Synchronized
    fun start(addr: InetAddress): Boolean {
        if (running && address == addr) return true
        stop()
        for (p in PORTS) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(addr, p), 16)
                socket = s
                address = addr
                port = s.localPort
                Thread({ acceptLoop(s) }, "PrismPhoneAccept").apply { isDaemon = true }.start()
                return true
            } catch (e: Exception) {
                continue
            }
        }
        log("phone app: no free port")
        return false
    }

    @Synchronized
    fun stop() {
        socket?.let { runCatching { it.close() } }
        socket = null
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try {
                s.accept()
            } catch (_: Exception) {
                break
            }
            try {
                pool.execute { serve(c) }
            } catch (_: RejectedExecutionException) {
                runCatching { c.close() }
            }
        }
    }

    private fun serve(c: Socket) {
        c.use { sock ->
            try {
                sock.soTimeout = READ_TIMEOUT_MS
                if (!isLocal(sock.inetAddress, allowLoopback)) return
                val req = PhoneHttp.read(sock.getInputStream()) { method, path ->
                    if (method == "POST" && path.trim('/') == "api") MAX_SEALED else 0
                }
                val hostPort = "${address?.hostAddress}:$port"
                val host = req.header("host")
                if (host != hostPort && !(allowLoopback && (host == "localhost:$port" || host == "127.0.0.1:$port"))) throw PhoneHttpError(421, "host")
                // browsers send Origin on a POST: it must be this page
                if (req.method == "POST") req.header("origin")?.let { if (it != "http://$host") throw PhoneHttpError(403, "origin") }
                if (req.method == "GET" && req.path.startsWith(MEDIA_PREFIX)) {
                    val (answer, extra) = media?.invoke(req.path, req.header("range")) ?: throw PhoneHttpError(404, "Not found")
                    PhoneHttp.write(sock.getOutputStream(), answer, extra)
                    return
                }
                val answer = when {
                    req.method == "GET" && isPage(req.path) -> asked(PhoneRequest("GET", "", emptyMap(), req.headers, ByteArray(0)))
                    req.method == "POST" && req.path.trim('/') == "api" -> sealed(req)
                    else -> throw PhoneHttpError(404, "Not found")
                }
                val extra = if (answer.type.startsWith("text/html")) listOf("Content-Security-Policy" to PAGE_POLICY) else emptyList()
                PhoneHttp.write(sock.getOutputStream(), answer, extra)
            } catch (e: PhoneHttpError) {
                runCatching { PhoneHttp.write(sock.getOutputStream(), PhoneAnswer.text(e.status, e.message ?: "")) }
            } catch (_: Exception) {
                // the phone went away mid-request (Wi-Fi, screen locked): nothing to answer
            } catch (_: OutOfMemoryError) {
                // one request asked for more than the box had (a huge film's piece): that request ends, the TV app
                // stays up (23 Dec 2026, it closed Prism TV)
                log("phone app: a request needed more memory than the box had")
            }
        }
    }

    /** The phone app's answer to [r]; a failure is said in plain words, never with the request's (a key, a link). */
    private fun asked(r: PhoneRequest): PhoneAnswer = try {
        handle(r)
    } catch (e: Exception) {
        log("phone app ${r.method} ${r.route}: ${e.javaClass.simpleName}")
        PhoneAnswer(500, "application/json; charset=utf-8", "{\"error\":\"The box could not do that.\"}".toByteArray())
    }

    /**
     * A sealed request: opened with the address's key, held to the box's clock and to nonces not seen before, asked,
     * and its answer sealed. A request that doesn't open (an address from before, another box's) is told 401; one
     * whose time is off is told 409 with the box's time, which the page then follows.
     */
    private fun sealed(req: PhoneHttp.RawRequest): PhoneAnswer {
        val secret = key()
        if (secret.isEmpty()) throw PhoneHttpError(404, "Not found")
        val box = PhoneSeal.keyOf(secret)
        val inner = PhoneSeal.open(req.body, box)
            ?: return PhoneAnswer(401, "application/json; charset=utf-8", "{\"error\":\"key\"}".toByteArray())
        val now = now()
        if (kotlin.math.abs(inner.time - now) > PhoneSeal.SKEW_MS) {
            return PhoneAnswer(409, "application/json; charset=utf-8", "{\"error\":\"time\",\"now\":$now}".toByteArray())
        }
        if (!seen.first(inner.nonce, now)) return PhoneAnswer(409, "application/json; charset=utf-8", "{\"error\":\"again\"}".toByteArray())
        val answer = asked(PhoneRequest(inner.method, inner.route, inner.query, req.headers, inner.body))
        return PhoneAnswer(200, "application/octet-stream", PhoneSeal.answer(answer, box, rng))
    }
}
