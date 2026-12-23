package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.invoke
import com.prismtv.core.net.str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A web that answers GETs and POSTs from one table (method, link → answer), and writes down what it was asked. */
/**
 * A made-up web for tests. Several threads can ask at once (the source search asks every add-on together), so what
 * it notes is kept under a lock: a plain list lost one add-on's answer on CI now and then.
 */
class Web(private val answer: (String, String, String) -> HttpAnswer) : Http {
    val asked: MutableList<Triple<String, String, Map<String, String>>> = java.util.Collections.synchronizedList(mutableListOf())
    val bodies: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    override fun get(url: String, headers: Map<String, String>): HttpAnswer {
        asked += Triple("GET", url, headers)
        return answer("GET", url, "")
    }

    override fun post(url: String, body: String, headers: Map<String, String>): HttpAnswer {
        asked += Triple("POST", url, headers)
        bodies += body
        return answer("POST", url, body)
    }
}

class AccountsTest {
    private val kept = mutableMapOf<String, String>()
    private val keep = Keep({ kept[it] ?: "" }, { k, v -> kept[k] = v })

    @Test
    fun traktSignsInWithTheirOwnAppIdAndAWaitingCode() {
        var approved = false
        val web = Web { method, url, _ ->
            when {
                url.endsWith("/oauth/device/code") -> HttpAnswer(200, """{"device_code":"dev1","user_code":"AB12CD34","verification_url":"https://trakt.tv/activate","expires_in":600,"interval":5}""")
                url.endsWith("/oauth/device/token") && !approved -> HttpAnswer(400, "")
                url.endsWith("/oauth/device/token") -> HttpAnswer(200, """{"access_token":"acc","refresh_token":"ref","created_at":1000,"expires_in":7776000}""")
                url.endsWith("/users/settings") && method == "GET" -> HttpAnswer(200, """{"user":{"username":"someone"}}""")
                else -> HttpAnswer(404, "")
            }
        }
        val accounts = Accounts(web, keep)
        try {
            accounts.start("trakt")
            error("started without an app ID")
        } catch (e: SignInTrouble) {
            assertEquals("Trakt needs your app ID first.", e.message)
        }
        kept["trakt_client_id"] = "  my-app-id "
        val s = accounts.start("trakt")
        assertEquals("AB12CD34", s.code)
        assertEquals("https://trakt.tv/activate", s.url)
        assertEquals("my-app-id", web.asked.last().third["trakt-api-key"])
        assertEquals(Poll.WAIT, s.poll())
        approved = true
        assertEquals(Poll.OK, s.poll())
        // an app made since October 2026 has no secret: none is sent
        assertFalse("client_secret" in web.bodies.last())
        assertTrue(accounts.signedIn("trakt"))
        accounts.sync.signedIn("trakt")
        assertEquals("trakt", accounts.sync.mainId)
        val check = Accounts(web, keep).check("trakt") { Check(true, "") }
        assertEquals(Check(true, "Signed in as someone · main source"), check)
        assertEquals("Bearer acc", web.asked.last().third["Authorization"])
        accounts.signOut("trakt")
        assertFalse(accounts.signedIn("trakt"))
        assertEquals("none", accounts.sync.mainId)
    }

    @Test
    fun simklFallsBackToThePinForAnOlderApp() {
        kept["simkl_client_id"] = "sid"
        var asked = 0
        val web = Web { _, url, _ ->
            when {
                "/oauth2/device" in url -> HttpAnswer(404, """{"error":"not_found"}""")
                "/oauth/pin/" in url -> if (asked++ == 0) HttpAnswer(200, """{"result":"KO"}""") else HttpAnswer(200, """{"result":"OK","access_token":"tok"}""")
                "/oauth/pin" in url -> HttpAnswer(200, """{"user_code":"XY12","verification_url":"https://simkl.com/pin","expires_in":900,"interval":5}""")
                else -> HttpAnswer(404, "")
            }
        }
        val s = Accounts(web, keep).start("simkl")
        assertEquals("XY12", s.code)
        assertEquals(Poll.WAIT, s.poll())
        assertEquals(Poll.OK, s.poll())
        assertTrue(Simkl(web, keep).canWrite())
    }

    @Test
    fun simklsDeviceSignInAsksToWriteAndReadsItsErrors() {
        kept["simkl_client_id"] = "sid"
        var error = "authorization_pending"
        val web = Web { _, url, _ ->
            when {
                "/oauth2/device" in url -> HttpAnswer(200, """{"device_code":"d","user_code":"C0DE","verification_uri":"https://simkl.com/pin","expires_in":900,"interval":5}""")
                "/oauth2/token" in url -> if (error.isEmpty()) HttpAnswer(200, """{"access_token":"t","scope":"media:read"}""") else HttpAnswer(400, """{"error":"$error"}""")
                else -> HttpAnswer(404, "")
            }
        }
        val s = Simkl(web, keep).start()
        assertTrue("media:write" in web.bodies.first())
        assertEquals(Poll.WAIT, s.poll())
        error = "slow_down"
        assertEquals(Poll.SLOW_DOWN, s.poll())
        error = "expired_token"
        assertEquals(Poll.EXPIRED, s.poll())
        error = ""
        assertEquals(Poll.OK, s.poll())
        // a read-only grant can't send what is watched: the check says to sign in again
        assertEquals("Signed in, but read only: sign out and sign in again", Simkl(web, keep).check().text)
    }

    @Test
    fun plexKeepsOneDeviceIdAndStremioMakesASessionOfItsOwn() {
        val web = Web { _, url, _ ->
            when {
                url.endsWith("/pins?strong=false") -> HttpAnswer(201, """{"id":77,"code":"WXYZ","expiresIn":900}""")
                url.endsWith("/pins/77") -> HttpAnswer(200, """{"id":77,"authToken":"plextok"}""")
                url.endsWith("create?type=Create") -> HttpAnswer(200, """{"result":{"code":"K9","link":"https://link.stremio.com/K9"}}""")
                "read?type=Read" in url -> HttpAnswer(200, """{"result":{"authKey":"linked"}}""")
                url.endsWith("loginWithToken") -> HttpAnswer(200, """{"result":{"authKey":"mine","user":{"_id":"u1"}}}""")
                else -> HttpAnswer(404, "")
            }
        }
        val accounts = Accounts(web, keep)
        val p = accounts.start("plex")
        assertEquals("WXYZ", p.code)
        val device = web.asked.last().third["X-Plex-Client-Identifier"]
        assertNotNull(device)
        assertEquals(Poll.OK, p.poll())
        assertEquals(device, web.asked.last().third["X-Plex-Client-Identifier"])
        assertTrue(accounts.signedIn("plex"))
        val s = accounts.start("stremio")
        assertEquals("https://link.stremio.com/K9", s.url)
        assertEquals(Poll.OK, s.poll())
        assertEquals("mine", keep.json("stremio_token")("auth_key").str)
        assertEquals("u1", keep.json("stremio_token")("user_id").str)
    }

    @Test
    fun aJellyfinServerSignsInByQuickConnectAndKeepsNoPassword() {
        var approved = false
        val web = Web { _, url, body ->
            when {
                url.endsWith("/System/Info/Public") -> HttpAnswer(200, """{"ServerName":"Den"}""")
                url.endsWith("/QuickConnect/Enabled") -> HttpAnswer(200, "true")
                url.endsWith("/QuickConnect/Initiate") -> HttpAnswer(200, """{"Secret":"s3","Code":"123456"}""")
                "/QuickConnect/Connect" in url -> HttpAnswer(200, """{"Authenticated":$approved}""")
                url.endsWith("/Users/AuthenticateWithQuickConnect") -> HttpAnswer(200, """{"AccessToken":"jt","User":{"Id":"u","Name":"Trung"}}""")
                url.endsWith("/Users/AuthenticateByName") -> if ("\"Pw\":\"right\"" in body) HttpAnswer(200, """{"AccessToken":"et","User":{"Id":"e","Name":"Me"}}""") else HttpAnswer(401, "")
                else -> HttpAnswer(404, "")
            }
        }
        val accounts = Accounts(web, keep)
        val address = MediaServer.cleanUrl(" 192.168.1.5:8096/ ")
        assertEquals("http://192.168.1.5:8096", address)
        assertEquals("Den", accounts.jellyfin.find(address))
        val s = accounts.jellyfin.quickConnect(address)!!
        assertEquals("123456", s.code)
        assertEquals(Poll.WAIT, s.poll())
        approved = true
        assertEquals(Poll.OK, s.poll())
        assertTrue(accounts.signedIn("jellyfin"))
        assertTrue(web.asked.last().third["Authorization"]!!.startsWith("MediaBrowser Client=\"Prism TV\""))
        // Emby: a password, sent once, kept nowhere
        assertFalse(accounts.emby.signIn(address, "Me", "wrong"))
        assertTrue(accounts.emby.signIn(address, "Me", "right"))
        assertFalse(kept.values.any { "right" in it })
        assertEquals("Me", accounts.emby.user)
    }

    @Test
    fun theSyncLineSaysWhereProgressComesFromAndGoes() {
        val signed = mutableSetOf<String>()
        val sync = Sync(keep) { it in signed }
        assertEquals("Nothing is synced yet", sync.line())
        signed += "trakt"
        sync.signedIn("trakt")
        signed += "simkl"
        sync.signedIn("simkl")
        assertEquals("Main source: Trakt · Also sent to: Simkl", sync.line())
        assertEquals("Main source", sync.part("trakt"))
        assertEquals("Progress sent", sync.part("simkl"))
        sync.combine()
        assertEquals("All accounts, combined (Trakt, Simkl)", sync.mainLabel())
        assertEquals("Read and sent", sync.part("simkl"))
        sync.setSend("simkl", false)
        assertEquals("Main source: all accounts, combined · Progress sent to: Trakt", sync.line())
    }

    @Test
    fun sendingStartsOffAndTurnsOnWithASignInOrTheMdblistKey() {
        // new installs read every account, combined, and send nowhere until an account is linked (Trung, 21 Dec 2026)
        val d = com.prismtv.core.settings.AndroidCatalogue.defaults
        assertEquals("combined", d[Sync.MAIN])
        Sync.TRACKERS.forEach { assertEquals("false", d["send_$it"]) }
        val stored = mutableMapOf<String, String>()
        val accounts = Accounts(Web { _, _, _ -> HttpAnswer(404, "") }, Keep({ stored[it] ?: d[it].orEmpty() }, { k, v -> stored[k] = v }))
        assertEquals("Nothing is synced yet", accounts.sync.line())
        // the MDBList key typed: MDBList is read and sent to; the main source stays all accounts, combined
        stored[KeyCheck.MDBLIST] = "key"
        accounts.keySaved(KeyCheck.MDBLIST, "", "key")
        assertEquals("true", stored["send_mdblist"])
        assertEquals("combined", accounts.sync.mainId)
        assertEquals("Read and sent", accounts.sync.part("mdblist"))
        // a new key in place of the old one changes nothing; switched off by hand, it stays off
        accounts.sync.setSend("mdblist", false)
        accounts.keySaved(KeyCheck.MDBLIST, "key", "key2")
        assertEquals("false", stored["send_mdblist"])
        // the key taken away: nothing is sent there; other keys are not sign-ins
        accounts.sync.setSend("mdblist", true)
        stored[KeyCheck.MDBLIST] = ""
        accounts.keySaved(KeyCheck.MDBLIST, "key2", "")
        assertEquals("false", stored["send_mdblist"])
        accounts.keySaved(KeyCheck.OMDB, "", "o")
        assertEquals(null, stored["send_omdb"])
    }

    @Test
    fun aQrCodeHoldsTheLink() {
        val q = QrCode.of("https://trakt.tv/activate")
        assertEquals(25, q.size)
        // the three finder squares' corners are dark
        assertTrue(q[0, 0] && q[q.size - 1, 0] && q[0, q.size - 1])
        assertFalse(q[7, 7])
    }

    @Test
    fun nuvioWaitsForAKeyAndReadsItsTokensClaims() {
        val accounts = Accounts(Web { _, _, _ -> HttpAnswer(404, "") }, keep)
        assertFalse(accounts.nuvio.usable())
        // a self-hosted server with its own key can be used
        kept["nuvio_url"] = "https://my.server/"
        kept["nuvio_anon"] = "pub"
        assertTrue(accounts.nuvio.usable())
        assertEquals("https://my.server", accounts.nuvio.url)
        val jwt = "x." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"u9","exp":99}""".toByteArray()) + ".y"
        assertEquals("u9", Nuvio.claims(jwt)("sub").str)
    }
}
