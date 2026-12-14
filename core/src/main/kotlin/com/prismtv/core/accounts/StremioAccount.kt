package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.invoke
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject

/**
 * A Stremio account, as the add-on's sync/stremio_account.py signs in (from Stremio's own published client code):
 * link.stremio.com gives a code and a link, the person signs in on a phone, and the session comes back here; then
 * this box gets a session of its own (loginWithToken). Neither an address nor a password is asked for or kept: only
 * the session key and the user id.
 */
class StremioAccount(private val http: Http, private val keep: Keep) {
    fun ready(): Boolean = keep.json(TOKEN)("auth_key").str.isNotEmpty()

    fun start(): SignIn {
        val a = http.get(withQuery(LINK + "create", mapOf("type" to "Create")))
        val row = ((parseJson(a.body) as? JsonObject)("result") as? JsonObject)
        val code = row("code").str
        val link = row("link").str
        if (!a.ok || code.isEmpty() || link.isEmpty()) throw SignInTrouble("Couldn’t start Stremio sign-in (${troubleWords(a.status, false)}).")
        return SignIn(code, link, 300, 3, STEPS) { poll(code) }
    }

    fun poll(code: String): Poll {
        val a = http.get(withQuery(LINK + "read", mapOf("type" to "Read", "code" to code)))
        val linked = ((parseJson(a.body) as? JsonObject)("result") as? JsonObject)("authKey").str
        if (linked.isEmpty()) return Poll.WAIT
        var key = linked
        var user = call("loginWithToken", mapOf("type" to "LoginWithToken", "token" to linked))?.let { made ->
            made("authKey").str.takeIf { it.isNotEmpty() }?.let { key = it }
            made("user") as? JsonObject
        }
        if (user == null) user = call("getUser", mapOf("type" to "GetUser", "authKey" to linked)) ?: return Poll.FAILED
        keep.putJson(TOKEN, mapOf("auth_key" to key, "user_id" to user("_id").str))
        return Poll.OK
    }

    /** Stremio's answer's `result`, or null when it failed or refused. */
    private fun call(path: String, ask: Map<String, Any?>): JsonObject? {
        val a = http.post(API + path, body(ask))
        val d = parseJson(a.body) as? JsonObject
        if (!a.ok || d == null || d["error"] != null && d["error"].toString() != "null") return null
        return d("result") as? JsonObject
    }

    private fun withKey(ask: Map<String, Any?>) = ask + ("authKey" to keep.json(TOKEN)("auth_key").str)

    /** The account's add-ons, in its order: (manifest link, name). Add-ons on the device Stremio runs on are left out. */
    fun addons(): List<Pair<String, String>> {
        if (!ready()) return emptyList()
        val rows = call("addonCollectionGet", withKey(mapOf("type" to "AddonCollectionGet", "update" to true)))("addons").objs
        return rows.mapNotNull { r ->
            val link = r("transportUrl").str
            if (!link.startsWith("http") || "//127.0.0.1" in link || "//localhost" in link) null
            else link to (r("manifest") as? JsonObject)("name").str
        }
    }

    /**
     * Every title in the account's library (datastoreGet of `libraryItem`, as Stremio's apps read it): what was
     * played, where it was stopped, which episodes are watched. Null when Stremio did not answer. Network.
     */
    fun library(): List<JsonObject>? {
        if (!ready()) return emptyList()
        val a = http.post(API + "datastoreGet", body(withKey(mapOf("collection" to "libraryItem", "ids" to emptyList<String>(), "all" to true))))
        val d = parseJson(a.body) as? JsonObject
        if (!a.ok || d == null || d["error"] != null && d["error"].toString() != "null") return null
        return d("result").objs.filter { it("_id").str.isNotEmpty() }
    }

    /** The library's items for these IMDb ids (datastoreGet with ids): null when Stremio did not answer. Network. */
    fun items(ids: List<String>): List<JsonObject>? {
        if (!ready()) return null
        val a = http.post(API + "datastoreGet", body(withKey(mapOf("collection" to "libraryItem", "ids" to ids, "all" to false))))
        val d = parseJson(a.body) as? JsonObject
        if (!a.ok || d == null || d["error"] != null && d["error"].toString() != "null") return null
        return d("result").objs.filter { it("_id").str.isNotEmpty() }
    }

    /** Writes library items back (datastorePut), as Stremio's apps do: false when it was refused. Network. */
    fun put(changes: List<Map<String, Any?>>): Boolean {
        if (!ready()) return false
        if (changes.isEmpty()) return true
        val a = http.post(API + "datastorePut", body(withKey(mapOf("collection" to "libraryItem", "changes" to changes))))
        val d = parseJson(a.body) as? JsonObject
        return a.ok && d != null && (d["error"] == null || d["error"].toString() == "null")
    }

    fun check(): Check {
        if (!ready()) return Check(false, "Not signed in")
        val a = http.post(API + "getUser", body(withKey(mapOf("type" to "GetUser"))))
        val d = parseJson(a.body) as? JsonObject
        if (!a.ok) return Check(false, troubleWords(a.status, true))
        if (d("result") !is JsonObject) return Check(false, "Sign-in refused: sign in again")
        return Check(true, "Signed in")
    }

    /** Ends the session at Stremio too (as well as it can), then forgets it here. */
    fun signOut() {
        if (ready()) http.post(API + "logout", body(withKey(mapOf("type" to "Logout"))))
        keep.putJson(TOKEN, emptyMap())
    }

    companion object {
        const val API = "https://api.strem.io/api/"
        const val LINK = "https://link.stremio.com/api/v2/"
        const val TOKEN = "stremio_token"
        const val STEPS = "Scan the code with your phone and sign in to Stremio there; or open the link on any device and enter the code below. This page closes by itself once you are signed in."
    }
}
