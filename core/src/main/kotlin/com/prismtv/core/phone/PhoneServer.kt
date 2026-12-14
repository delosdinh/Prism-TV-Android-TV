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
 * trick), and only under the address's random key ("http://192.168.1.20:47140/k3y.../"). The key is kept, so a phone
 * that scanned the code once finds the box again. Nothing typed or pasted is logged.
 */
class PhoneServer(
    /** The address's key: kept in the settings; [newKey] makes one. */
    private val key: () -> String,
    private val handle: (PhoneRequest) -> PhoneAnswer,
    /** Tests only: also answer 127.0.0.1. */
    private val allowLoopback: Boolean = false,
    private val log: (String) -> Unit = {},
) {
    companion object {
        val PORTS = 47140..47149
        const val MAX_BODY = 256 * 1024
        /** A backup file put back from the phone. */
        const val MAX_RESTORE = 4 * 1024 * 1024
        private const val MAX_CONNECTIONS = 12
        private const val READ_TIMEOUT_MS = 15_000

        /** The page's rules for the browser: its own inline script and styles, pictures from anywhere (TMDb's), its own API. */
        const val PAGE_POLICY = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; " +
            "img-src 'self' https: data: blob:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

        /** A new key: 12 letters and digits, as the add-on's. */
        fun newKey(): String {
            val rng = SecureRandom()
            val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
            return String(CharArray(12) { abc[rng.nextInt(abc.length)] })
        }

        /** Addresses on the same home network: 10/8, 172.16/12, 192.168/16, 169.254/16 and 100.64/10 (some mesh routers). */
        fun isLocal(a: InetAddress, loopback: Boolean = false): Boolean {
            if (a !is Inet4Address) return false
            if (a.isSiteLocalAddress || a.isLinkLocalAddress) return true
            if (loopback && a.isLoopbackAddress) return true
            val b = a.address
            return (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
        }

        /** The route under the key, or null when the path doesn't start with it. */
        fun route(path: String, key: String): String? {
            val bits = path.trim('/').split('/', limit = 2)
            if (key.isEmpty() || bits.first() != key) return null
            return bits.getOrNull(1)?.trim('/').orEmpty()
        }
    }

    @Volatile private var socket: ServerSocket? = null
    @Volatile var address: InetAddress? = null
        private set
    @Volatile var port: Int = 0
        private set
    val running: Boolean get() = socket?.isClosed == false

    private val pool = ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "PrismPhone").apply { isDaemon = true }
    }

    /** "http://ip:port/key/" for the code on the TV, or "" when not running. */
    val link: String get() = if (running) "http://${address?.hostAddress}:$port/${key()}/" else ""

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
                    val end = path.substringBefore('?').trimEnd('/')
                    when {
                        method != "POST" -> 0
                        end.endsWith("/api/restore") -> MAX_RESTORE
                        // one of your own font files (OwnFonts)
                        end.endsWith("/api/font") -> com.prismtv.core.looks.OwnFonts.MAX_BYTES
                        else -> MAX_BODY
                    }
                }
                val hostPort = "${address?.hostAddress}:$port"
                val host = req.header("host")
                if (host != hostPort && !(allowLoopback && (host == "localhost:$port" || host == "127.0.0.1:$port"))) throw PhoneHttpError(421, "host")
                // browsers send Origin on a POST: it must be this page
                if (req.method == "POST") req.header("origin")?.let { if (it != "http://$host") throw PhoneHttpError(403, "origin") }
                val route = route(req.path, key()) ?: throw PhoneHttpError(404, "Not found")
                val answer = try {
                    handle(PhoneRequest(req.method, route, req.query, req.headers, req.body))
                } catch (e: Exception) {
                    // never the request's words: they can hold a key or a link
                    log("phone app ${req.method} $route: ${e.javaClass.simpleName}")
                    PhoneAnswer(500, "application/json; charset=utf-8", "{\"error\":\"The box could not do that.\"}".toByteArray())
                }
                val extra = if (answer.type.startsWith("text/html")) listOf("Content-Security-Policy" to PAGE_POLICY) else emptyList()
                PhoneHttp.write(sock.getOutputStream(), answer, extra)
            } catch (e: PhoneHttpError) {
                runCatching { PhoneHttp.write(sock.getOutputStream(), PhoneAnswer.text(e.status, e.message ?: "")) }
            } catch (_: Exception) {
                // the phone went away mid-request (Wi-Fi, screen locked): nothing to answer
            }
        }
    }
}
