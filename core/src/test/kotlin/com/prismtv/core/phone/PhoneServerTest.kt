package com.prismtv.core.phone

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Socket

class PhoneServerTest {
    private val key = "abc123def456"
    private val server = PhoneServer({ key }, { r ->
        when (r.route) {
            "" -> PhoneAnswer.html("<p>page</p>")
            "api/echo" -> PhoneAnswer.json("{\"q\":\"${r.q("q")}\",\"n\":${r.body.size}}")
            else -> PhoneAnswer.NOT_FOUND
        }
    }, allowLoopback = true)

    @After
    fun stop() = server.stop()

    private fun ask(raw: String): String = Socket(InetAddress.getLoopbackAddress(), server.port).use { s ->
        s.getOutputStream().write(raw.toByteArray())
        s.getInputStream().readBytes().toString(Charsets.UTF_8)
    }

    @Test
    fun answersOnlyUnderItsKeyAndHost() {
        assertTrue(server.start(InetAddress.getLoopbackAddress()))
        assertTrue(server.port in PhoneServer.PORTS)
        val host = "127.0.0.1:${server.port}"
        val page = ask("GET /$key/ HTTP/1.1\r\nHost: $host\r\n\r\n")
        assertTrue(page, page.startsWith("HTTP/1.1 200") && page.contains("Content-Security-Policy") && page.endsWith("<p>page</p>"))
        assertTrue(ask("GET /wrong/ HTTP/1.1\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 404"))
        assertTrue(ask("GET /$key/ HTTP/1.1\r\nHost: evil.example:${server.port}\r\n\r\n").startsWith("HTTP/1.1 421"))
        val echo = ask("GET /$key/api/echo?q=a%20b HTTP/1.1\r\nHost: $host\r\n\r\n")
        assertTrue(echo, echo.endsWith("{\"q\":\"a b\",\"n\":0}"))
        val post = ask("POST /$key/api/echo HTTP/1.1\r\nHost: $host\r\nOrigin: http://$host\r\nContent-Length: 2\r\n\r\n{}")
        assertTrue(post, post.endsWith("\"n\":2}"))
        assertTrue(ask("POST /$key/api/echo HTTP/1.1\r\nHost: $host\r\nOrigin: http://evil.example\r\nContent-Length: 2\r\n\r\n{}").startsWith("HTTP/1.1 403"))
    }

    @Test
    fun routesAndKeys() {
        assertEquals("", PhoneServer.route("/$key/", key))
        assertEquals("api/hubs", PhoneServer.route("/$key/api/hubs", key))
        assertEquals(null, PhoneServer.route("/other/api/hubs", key))
        assertEquals(null, PhoneServer.route("/", ""))
        assertEquals(12, PhoneServer.newKey().length)
        assertEquals(mapOf("a" to "1 2", "b" to ""), PhoneHttp.parseQuery("a=1+2&b=&a=3"))
    }
}
