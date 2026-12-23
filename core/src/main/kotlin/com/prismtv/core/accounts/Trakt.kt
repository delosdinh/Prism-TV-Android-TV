package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject

/**
 * Trakt's sign-in, as the add-on's sync/trakt.py does it: the person's own Trakt app (its client ID, typed once at
 * the card; Prism TV has none built in), then Trakt's device sign-in: a code to enter at trakt.tv/activate. Apps made
 * since October 2026 have no client secret; an older app's is sent when typed.
 */
class Trakt(private val http: Http, private val keep: Keep, private val clock: () -> Long = { System.currentTimeMillis() / 1000 }) {
    val clientId: String get() = keep[CLIENT_ID].trim()
    private val secret: String get() = keep[CLIENT_SECRET].trim()

    fun ready(): Boolean = clientId.isNotEmpty() && keep.json(TOKEN)("access_token").str.isNotEmpty()

    private fun appHeaders() = mapOf("trakt-api-version" to "2", "trakt-api-key" to clientId)

    fun start(): SignIn {
        if (clientId.isEmpty()) throw SignInTrouble("Trakt needs your app ID first.")
        val a = http.post("$API/oauth/device/code", body(mapOf("client_id" to clientId)), appHeaders())
        val d = parseJson(a.body) as? JsonObject
        if (!a.ok || d == null || d("device_code").str.isEmpty()) {
            throw SignInTrouble(if (a.status in setOf(401, 403)) "Trakt didn’t accept the app ID. Check it at its card." else "Couldn’t start Trakt sign-in (${troubleWords(a.status, false)}).")
        }
        val device = d("device_code").str
        return SignIn(
            code = d("user_code").str,
            url = d("verification_url").str.ifEmpty { "https://trakt.tv/activate" },
            expiresInS = d("expires_in").int ?: 600,
            intervalS = d("interval").int ?: 5,
            steps = STEPS,
        ) { poll(device) }
    }

    /** 200 signed in; 400 waiting; 429 too fast; 410 the code ran out; others (404, 409, 418) did not go through. */
    fun poll(device: String): Poll {
        val ask = mutableMapOf<String, Any?>("code" to device, "client_id" to clientId)
        if (secret.isNotEmpty()) ask["client_secret"] = secret
        val a = http.post("$API/oauth/device/token", body(ask), appHeaders())
        return when (a.status) {
            200 -> if (store(parseJson(a.body) as? JsonObject)) Poll.OK else Poll.FAILED
            0, 400 -> Poll.WAIT
            429 -> Poll.SLOW_DOWN
            410 -> Poll.EXPIRED
            else -> Poll.FAILED
        }
    }

    private fun store(data: JsonObject?): Boolean {
        val access = data("access_token").str
        if (access.isEmpty()) return false
        val made = data("created_at").long ?: clock()
        keep.putJson(TOKEN, mapOf("access_token" to access, "refresh_token" to data("refresh_token").str, "expires_at" to made + (data("expires_in").long ?: 0L)))
        return true
    }

    /** A token that runs out within a day is renewed first. */
    private fun refreshIfNeeded() {
        val t = keep.json(TOKEN)
        val refresh = t("refresh_token").str
        if (refresh.isEmpty() || (t("expires_at").long ?: 0L) - clock() > 24 * 3600) return
        val ask = mutableMapOf<String, Any?>("refresh_token" to refresh, "client_id" to clientId, "grant_type" to "refresh_token")
        if (secret.isNotEmpty()) {
            ask["client_secret"] = secret
            ask["redirect_uri"] = "urn:ietf:wg:oauth:2.0:oob"
        }
        val a = http.post("$API/oauth/token", body(ask), appHeaders())
        if (a.ok) store(parseJson(a.body) as? JsonObject)
    }

    fun headers(): Map<String, String> {
        refreshIfNeeded()
        return appHeaders() + ("Authorization" to "Bearer " + keep.json(TOKEN)("access_token").str)
    }

    fun check(): Check {
        if (clientId.isEmpty()) return Check(false, "No app ID yet")
        if (!ready()) return Check(false, "Not signed in")
        val a = http.get("$API/users/settings", headers())
        if (!a.ok) return Check(false, troubleWords(a.status, true))
        val name = (parseJson(a.body) as? JsonObject)("user").let { (it as? JsonObject)("username").str }
        return Check(true, if (name.isNotEmpty()) "Signed in as $name" else "Signed in")
    }

    fun signOut() = keep.putJson(TOKEN, emptyMap())

    companion object {
        const val API = "https://api.trakt.tv"
        const val CLIENT_ID = "trakt_client_id"
        const val CLIENT_SECRET = "trakt_client_secret"
        const val TOKEN = "trakt_token"
        const val STEPS = "Scan the code, or go to trakt.tv/activate on any device, and enter the code below. This page closes by itself once you approve."

        /** Making one's own Trakt app (accounts.APP_SETUP): the page, and what to do there. */
        const val APP_PAGE = "https://trakt.tv/oauth/applications/new"
        const val APP_STEPS = "Prism TV has no Trakt app of its own: you make a free one, once. Scan the code to open Trakt’s new-app page (trakt.tv/oauth/applications/new). Name it Prism TV, set the redirect URI to http://localhost/callback, leave the rest, and Save App. Then choose Type the client ID and paste its Client ID."
    }
}
