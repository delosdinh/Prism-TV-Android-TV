package com.prismtv.core.phone

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Socket

class PhoneServerTest {
    private val key = "abc123def456ghi789jkl012"
    private val server = PhoneServer({ key }, { r ->
        when (r.route) {
            "" -> PhoneAnswer.html("<p>page</p>")
            "api/echo" -> PhoneAnswer.json("{\"m\":\"${r.method}\",\"q\":\"${r.q("q")}\",\"n\":${r.body.size}}")
            "backup" -> PhoneAnswer(200, "application/json; charset=utf-8", "{}".toByteArray(), "prismtv-backup.json")
            else -> PhoneAnswer.NOT_FOUND
        }
    }, allowLoopback = true)
    private val box = PhoneSeal.keyOf(key)

    @After
    fun stop() = server.stop()

    private fun ask(raw: String): String = Socket(InetAddress.getLoopbackAddress(), server.port).use { s ->
        s.getOutputStream().write(raw.toByteArray())
        s.getInputStream().readBytes().toString(Charsets.UTF_8)
    }

    /** A sealed request as the page sends it: the status line and the body. */
    private fun sealed(body: ByteArray, origin: String = "http://127.0.0.1:${server.port}"): Pair<String, ByteArray> =
        Socket(InetAddress.getLoopbackAddress(), server.port).use { s ->
            val head = "POST /api HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\nOrigin: $origin\r\n" +
                "Content-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\n\r\n"
            s.getOutputStream().write(head.toByteArray() + body)
            val all = s.getInputStream().readBytes()
            val end = (0 until all.size - 3).first { all[it] == 13.toByte() && all[it + 1] == 10.toByte() && all[it + 2] == 13.toByte() && all[it + 3] == 10.toByte() }
            String(all, 0, end, Charsets.ISO_8859_1).lineSequence().first() to all.copyOfRange(end + 4, all.size)
        }

    @Test
    fun thePageIsOpenAndItsHostChecked() {
        assertTrue(server.start(InetAddress.getLoopbackAddress()))
        assertTrue(server.port in PhoneServer.PORTS)
        val host = "127.0.0.1:${server.port}"
        val page = ask("GET / HTTP/1.1\r\nHost: $host\r\n\r\n")
        assertTrue(page, page.startsWith("HTTP/1.1 200") && page.contains("Content-Security-Policy") && page.endsWith("<p>page</p>"))
        // an address kept from before the requests were sealed still opens the page (which asks for the code again)
        assertTrue(ask("GET /k3y4bcd5efg6/ HTTP/1.1\r\nHost: $host\r\n\r\n").endsWith("<p>page</p>"))
        assertTrue(ask("GET /wrong/place HTTP/1.1\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 404"))
        // the API is never asked in the open any more
        assertTrue(ask("GET /api/echo HTTP/1.1\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 404"))
        assertTrue(ask("GET / HTTP/1.1\r\nHost: evil.example:${server.port}\r\n\r\n").startsWith("HTTP/1.1 421"))
        assertTrue(server.link.endsWith(":${server.port}/#k=$key"))
    }

    @Test
    fun sealedRequestsAreAnsweredSealed() {
        assertTrue(server.start(InetAddress.getLoopbackAddress()))
        val now = System.currentTimeMillis()
        val (status, body) = sealed(PhoneSeal.request("GET", "api/echo?q=a%20b", now, ByteArray(0), box))
        assertEquals("HTTP/1.1 200 OK", status)
        val (head, json) = PhoneSeal.openAnswer(body, box)!!
        assertEquals("{\"s\":200,\"type\":\"application/json; charset=utf-8\"}", head)
        assertEquals("{\"m\":\"GET\",\"q\":\"a b\",\"n\":0}", String(json))
        // a POST's body, and a file's name with its answer
        val (_, posted) = sealed(PhoneSeal.request("POST", "api/echo", now, "{\"a\":1}".toByteArray(), box))
        assertEquals("{\"m\":\"POST\",\"q\":\"\",\"n\":7}", String(PhoneSeal.openAnswer(posted, box)!!.second))
        val (_, file) = sealed(PhoneSeal.request("GET", "backup", now, ByteArray(0), box))
        assertTrue(PhoneSeal.openAnswer(file, box)!!.first.contains("\"file\":\"prismtv-backup.json\""))
        // nobody on the Wi-Fi reads it: the answer doesn't open without the key, nor holds the words in the open
        assertNull(PhoneSeal.openAnswer(body, PhoneSeal.keyOf("another")))
        assertTrue(!String(body, Charsets.ISO_8859_1).contains("a b"))
    }

    @Test
    fun aWrongKeyAnOldTimeACopyOrAnotherSiteAreRefused() {
        assertTrue(server.start(InetAddress.getLoopbackAddress()))
        val now = System.currentTimeMillis()
        assertEquals("HTTP/1.1 401 Unauthorized", sealed(PhoneSeal.request("GET", "api/echo", now, ByteArray(0), PhoneSeal.keyOf("abc123def456"))).first)
        val late = sealed(PhoneSeal.request("GET", "api/echo", now - 10 * 60_000L, ByteArray(0), box))
        assertEquals("HTTP/1.1 409 Conflict", late.first)
        assertTrue(String(late.second).startsWith("{\"error\":\"time\",\"now\":"))
        val once = PhoneSeal.request("GET", "api/echo", now, ByteArray(0), box)
        assertEquals("HTTP/1.1 200 OK", sealed(once).first)
        assertEquals("HTTP/1.1 409 Conflict", sealed(once).first)
        assertEquals("HTTP/1.1 403 Forbidden", sealed(PhoneSeal.request("GET", "api/echo", now, ByteArray(0), box), origin = "http://evil.example").first)
    }

    @Test
    fun keysAndPages() {
        assertTrue(PhoneServer.isPage("/"))
        assertTrue(PhoneServer.isPage("/index.html"))
        assertTrue(PhoneServer.isPage("/abc123def456/"))
        assertTrue(!PhoneServer.isPage("/api"))
        assertTrue(!PhoneServer.isPage("/abc123def456/api/hubs"))
        assertEquals(PhoneServer.KEY_LENGTH, PhoneServer.newKey().length)
        assertTrue(PhoneServer.isOld("abc123def456"))
        assertTrue(PhoneServer.isOld(""))
        assertTrue(!PhoneServer.isOld(PhoneServer.newKey()))
        assertEquals(mapOf("a" to "1 2", "b" to ""), PhoneHttp.parseQuery("a=1+2&b=&a=3"))
    }

    @Test
    fun theKeyIsThePagesNaclHash() {
        // nacl.hash(utf8("abc")).subarray(0, 32), as TweetNaCl gives it (SHA-512's first half)
        val want = "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a"
        assertEquals(want, PhoneSeal.keyOf("abc").joinToString("") { "%02x".format(it.toInt() and 0xff) })
        val sealed = PhoneSeal.request("POST", "api/x?y=1", 5L, byteArrayOf(1, 2, 3), box)
        val inner = PhoneSeal.open(sealed, box)!!
        assertEquals("POST", inner.method)
        assertEquals("api/x", inner.route)
        assertEquals(mapOf("y" to "1"), inner.query)
        assertEquals(5L, inner.time)
        assertArrayEquals(byteArrayOf(1, 2, 3), inner.body)
        assertNull(PhoneSeal.open(sealed.copyOf().also { it[40] = (it[40].toInt() xor 1).toByte() }, box))
    }
}
