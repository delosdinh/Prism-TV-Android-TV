package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.HttpAnswer
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/**
 * Simkl's sign-in, as the add-on's sync/simkl.py does it: the person's own Simkl app (its client ID, typed once),
 * then Simkl's device sign-in with the scope to write as well as read (an app made since September 2026 gives read
 * access only when no scope is asked for); an older app falls back to the PIN at simkl.com/pin.
 */
class Simkl(private val http: Http, private val keep: Keep, private val clock: () -> Long = { System.currentTimeMillis() / 1000 }) {
    val clientId: String get() = keep[CLIENT_ID].trim()

    fun ready(): Boolean = clientId.isNotEmpty() && keep.json(TOKEN)("access_token").str.isNotEmpty()

    private fun appHeaders() = mapOf("simkl-api-key" to clientId, "User-Agent" to "$APP_NAME/$APP_VERSION")
    private fun url(path: String, extra: Map<String, Any?> = emptyMap()) =
        withQuery(API + path, mapOf("client_id" to clientId, "app-name" to APP_NAME, "app-version" to APP_VERSION) + extra)

    fun start(): SignIn {
        if (clientId.isEmpty()) throw SignInTrouble("Simkl needs your app ID first.")
        val a = http.post(withQuery("$API/oauth2/device", mapOf("app-name" to APP_NAME, "app-version" to APP_VERSION)), body(mapOf("client_id" to clientId, "scope" to SCOPE)), appHeaders())
        val d = parseJson(a.body) as? JsonObject
        if (a.ok && d("device_code").str.isNotEmpty()) {
            val device = d("device_code").str
            return SignIn(
                code = d("user_code").str,
                url = d("verification_uri_complete").str.ifEmpty { d("verification_uri").str }.ifEmpty { "https://simkl.com/pin" },
                expiresInS = d("expires_in").int ?: 900,
                intervalS = d("interval").int ?: 5,
                steps = STEPS,
            ) { pollDevice(device) }
        }
        if (a.status !in setOf(400, 401, 404)) throw SignInTrouble("Couldn’t start Simkl sign-in (${troubleWords(a.status, false)}).")
        // an older app: the PIN
        val p = http.get(url("/oauth/pin"), appHeaders())
        val pin = parseJson(p.body) as? JsonObject
        val code = pin("user_code").str
        if (!p.ok || code.isEmpty()) {
            throw SignInTrouble(if (p.status in setOf(401, 403) || a.status == 401) "Simkl didn’t accept the app ID. Check it at its card." else "Couldn’t start Simkl sign-in (${troubleWords(p.status, false)}).")
        }
        return SignIn(code, pin("verification_url").str.ifEmpty { "https://simkl.com/pin" }, pin("expires_in").int ?: 900, pin("interval").int ?: 5, STEPS) { pollPin(code) }
    }

    fun pollDevice(device: String): Poll {
        val a = http.post(
            withQuery("$API/oauth2/token", mapOf("app-name" to APP_NAME, "app-version" to APP_VERSION)),
            body(mapOf("client_id" to clientId, "device_code" to device, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")),
            appHeaders(),
        )
        if (a.status == 200) return if (store(parseJson(a.body) as? JsonObject)) Poll.OK else Poll.FAILED
        if (a.status == 0) return Poll.WAIT
        return when (errorCode(a)) {
            "authorization_pending" -> Poll.WAIT
            "slow_down" -> Poll.SLOW_DOWN
            "expired_token" -> Poll.EXPIRED
            else -> Poll.FAILED
        }
    }

    fun pollPin(code: String): Poll {
        val a: HttpAnswer = http.get(url("/oauth/pin/$code"), appHeaders())
        if (a.status == 0) return Poll.WAIT
        val d = parseJson(a.body) as? JsonObject
        return when {
            d("result").str == "OK" && d("access_token").str.isNotEmpty() -> {
                keep.putJson(TOKEN, mapOf("access_token" to d("access_token").str))
                Poll.OK
            }
            d("result").str == "KO" -> Poll.WAIT
            else -> Poll.FAILED
        }
    }

    private fun store(data: JsonObject?): Boolean {
        val access = data("access_token").str
        if (access.isEmpty()) return false
        val t = mutableMapOf<String, Any?>("access_token" to access)
        data("scope").str.takeIf { it.isNotEmpty() }?.let { t["scope"] = it }
        data("refresh_token").str.takeIf { it.isNotEmpty() }?.let { t["refresh_token"] = it }
        data("expires_in").long?.let { t["expires_at"] = clock() + it }
        keep.putJson(TOKEN, t)
        return true
    }

    /** An OAuth 2.0 token is renewed a day before it runs out (a PIN's never does). */
    private fun refreshIfNeeded() {
        val t = keep.json(TOKEN)
        val ends = t("expires_at").long ?: return
        val refresh = t("refresh_token").str
        if (refresh.isEmpty() || clock() < ends - 86_400) return
        val a = http.post(
            withQuery("$API/oauth2/token", mapOf("app-name" to APP_NAME, "app-version" to APP_VERSION)),
            body(mapOf("client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refresh)),
            appHeaders(),
        )
        if (a.status == 200) store(parseJson(a.body) as? JsonObject)
    }

    fun headers(): Map<String, String> {
        refreshIfNeeded()
        return appHeaders() + ("Authorization" to "Bearer " + keep.json(TOKEN)("access_token").str)
    }

    /** False for a sign-in given read access only: sign out and in again. */
    fun canWrite(): Boolean = keep.json(TOKEN)("scope").str.let { it.isEmpty() || "media:write" in it }

    fun check(): Check {
        if (clientId.isEmpty()) return Check(false, "No app ID yet")
        if (!ready()) return Check(false, "Not signed in")
        if (!canWrite()) return Check(false, "Signed in, but read only: sign out and sign in again")
        val a = http.post(url("/users/settings"), "", headers())
        if (!a.ok) return Check(false, troubleWords(a.status, true))
        val name = ((parseJson(a.body) as? JsonObject)("user") as? JsonObject)("name").str
        return Check(true, if (name.isNotEmpty()) "Signed in as $name" else "Signed in")
    }

    fun signOut() = keep.putJson(TOKEN, emptyMap())

    companion object {
        const val API = "https://api.simkl.com"
        const val APP_NAME = "prismtv"
        const val APP_VERSION = "0.1"
        const val SCOPE = "media:read media:write"
        const val CLIENT_ID = "simkl_client_id"
        const val TOKEN = "simkl_token"
        const val STEPS = "Scan the code, or go to simkl.com/pin on any device, and enter the code below. This page closes by itself once you approve."
        const val APP_PAGE = "https://simkl.com/settings/developer/new"
        const val APP_STEPS = "Prism TV has no Simkl app of its own: you make a free one, once. Scan the code to open Simkl’s new-app page (simkl.com/settings/developer/new). Name it Prism TV, choose the kind “TV, devices & command line” (no redirect address, no secret) and save. Then choose Type the client ID and paste its Client ID."
    }
}
