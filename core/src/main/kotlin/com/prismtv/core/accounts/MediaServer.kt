package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.bool
import com.prismtv.core.net.invoke
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/**
 * Your own Jellyfin or Emby server, as the add-on's mediaserver.py signs in: the server's address, then Jellyfin's
 * Quick Connect (a code approved in a Jellyfin app already signed in: nothing typed on the TV) or a user name and
 * password. A password goes to the person's own server once and is never kept: only the address, the access token
 * and the user id are. Jellyfin reads `Authorization: MediaBrowser ...`, Emby `X-Emby-Authorization` and the token
 * in `X-Emby-Token`.
 */
class MediaServer(val kind: String, private val http: Http, private val keep: Keep, private val version: String = "1") {
    val name: String get() = if (kind == JELLYFIN) "Jellyfin" else "Emby"
    private val id = if (kind == JELLYFIN) "jellyfin_login" else "emby_login"

    val url: String get() = keep.json(id)("url").str
    val user: String get() = keep.json(id)("user").str

    val userId: String get() = keep.json(id)("user_id").str

    /** An answer of the signed-in server as JSON ([path] after its address), or null. */
    fun getJson(path: String, params: Map<String, Any?> = emptyMap()): JsonObject? {
        if (!ready()) return null
        val a = http.get(withQuery(url + path, params), headers())
        return if (a.ok) parseJson(a.body) as? JsonObject else null
    }

    /** An answer of the signed-in server, whatever its shape (a list or an object), or null. Blocking. */
    fun getAny(path: String, params: Map<String, Any?> = emptyMap()): JsonElement? {
        if (!ready()) return null
        val a = http.get(withQuery(url + path, params), headers())
        return if (a.ok) parseJson(a.body) else null
    }

    /** Sends [values] as JSON to the signed-in server ([path] after its address); true when it took them. Blocking. */
    fun postJson(path: String, values: Map<String, Any?>): Boolean {
        if (!ready()) return false
        return http.post(url + path, body(values), headers()).ok
    }

    fun ready(): Boolean = keep.json(id).let { it("url").str.isNotEmpty() && it("token").str.isNotEmpty() && it("user_id").str.isNotEmpty() }

    private fun deviceId(): String = keep[DEVICE].ifEmpty { UUID.randomUUID().toString().also { keep[DEVICE] = it } }

    private fun client() = "Client=\"Prism TV\", Device=\"Android TV\", DeviceId=\"${deviceId()}\", Version=\"$version\""

    fun headers(token: String? = keep.json(id)("token").str): Map<String, String> = if (kind == JELLYFIN) {
        mapOf("Authorization" to "MediaBrowser ${client()}" + if (!token.isNullOrEmpty()) ", Token=\"$token\"" else "")
    } else {
        mapOf("X-Emby-Authorization" to "Emby ${client()}") + if (!token.isNullOrEmpty()) mapOf("X-Emby-Token" to token) else emptyMap()
    }

    /** The server's name at [address], or null when no such server answers there. */
    fun find(address: String): String? {
        val a = http.get("$address/System/Info/Public", headers(""))
        val d = parseJson(a.body) as? JsonObject
        if (!a.ok || d == null) return null
        return d("ServerName").str.ifEmpty { name }
    }

    /** Jellyfin's Quick Connect, when the server has it switched on: a code to approve in a Jellyfin app. */
    fun quickConnect(address: String): SignIn? {
        if (kind != JELLYFIN) return null
        if (parseJson(http.get("$address/QuickConnect/Enabled", headers("")).body).bool != true) return null
        val row = parseJson(http.post("$address/QuickConnect/Initiate", "{}", headers("")).body) as? JsonObject
        val secret = row("Secret").str
        val code = row("Code").str
        if (secret.isEmpty() || code.isEmpty()) return null
        return SignIn(code, "", 300, 3, QUICK_STEPS) { pollQuick(address, secret) }
    }

    fun pollQuick(address: String, secret: String): Poll {
        val state = http.get(withQuery("$address/QuickConnect/Connect", mapOf("secret" to secret)), headers(""))
        if (state.status == 0) return Poll.WAIT
        if (state.status == 404 || state.status == 401) return Poll.EXPIRED
        if ((parseJson(state.body) as? JsonObject)("Authenticated").bool != true) return Poll.WAIT
        return if (store(address, http.post("$address/Users/AuthenticateWithQuickConnect", body(mapOf("Secret" to secret)), headers("")))) Poll.OK else Poll.FAILED
    }

    /** Signs in with a user name and password; the password is sent once and not kept. */
    fun signIn(address: String, user: String, password: String): Boolean =
        store(address, http.post("$address/Users/AuthenticateByName", body(mapOf("Username" to user, "Pw" to password)), headers("")))

    private fun store(address: String, a: HttpAnswer): Boolean {
        val d = parseJson(a.body) as? JsonObject
        val token = d("AccessToken").str
        val who = d("User") as? JsonObject
        if (!a.ok || token.isEmpty() || who("Id").str.isEmpty()) return false
        keep.putJson(id, mapOf("url" to address, "token" to token, "user_id" to who("Id").str, "user" to who("Name").str))
        return true
    }

    fun check(): Check {
        if (!ready()) return Check(false, "Not signed in")
        val a = http.get("$url/System/Info", headers())
        if (!a.ok) return Check(false, troubleWords(a.status, true))
        val server = (parseJson(a.body) as? JsonObject)("ServerName").str.ifEmpty { url.substringAfter("//") }
        return Check(true, "Signed in · $server")
    }

    fun signOut() {
        if (ready()) http.post("$url/Sessions/Logout", "{}", headers())
        keep.putJson(id, emptyMap())
    }

    companion object {
        const val JELLYFIN = "jellyfin"
        const val EMBY = "emby"
        const val DEVICE = "server_device_id"
        const val QUICK_STEPS = "In a Jellyfin app where you are signed in, open Settings › Quick Connect and enter the code below. This page closes by itself once you approve."

        /** "192.168.1.5:8096" → "http://192.168.1.5:8096" (no slash at the end). */
        fun cleanUrl(text: String): String {
            val t = text.trim().trimEnd('/')
            return if (t.isNotEmpty() && "://" !in t) "http://$t" else t
        }
    }
}
