package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/**
 * Plex's sign-in, as the add-on's plex.py does it on the TV: a PIN from plex.tv, typed at plex.tv/link. Plex knows
 * the box by a random id of its own, made once and kept (else Plex would see a new device at every sign-in).
 */
class Plex(private val http: Http, private val keep: Keep) {
    fun ready(): Boolean = keep.json(TOKEN)("token").str.isNotEmpty()

    private fun clientId(): String = keep[CLIENT].ifEmpty { UUID.randomUUID().toString().also { keep[CLIENT] = it } }

    fun headers(token: String? = null): Map<String, String> {
        val h = mutableMapOf("X-Plex-Product" to PRODUCT, "X-Plex-Client-Identifier" to clientId(), "Accept" to "application/json")
        if (!token.isNullOrEmpty()) h["X-Plex-Token"] = token
        return h
    }

    fun start(): SignIn {
        val a = http.post("$API/pins?strong=false", "", headers())
        val d = parseJson(a.body) as? JsonObject
        val id = d("id").str
        if (!a.ok || id.isEmpty()) throw SignInTrouble("Couldn’t start Plex sign-in (${troubleWords(a.status, false)}).")
        return SignIn(d("code").str, "https://plex.tv/link", d("expiresIn").int ?: 900, 3, STEPS) { poll(id) }
    }

    fun poll(id: String): Poll {
        val a = http.get("$API/pins/$id", headers())
        if (a.status == 404) return Poll.EXPIRED
        val token = (parseJson(a.body) as? JsonObject)("authToken").str
        if (token.isEmpty()) return Poll.WAIT
        keep.putJson(TOKEN, mapOf("token" to token))
        return Poll.OK
    }

    fun check(): Check {
        val token = keep.json(TOKEN)("token").str
        if (token.isEmpty()) return Check(false, "Not signed in")
        val a = http.get("$API/user", headers(token))
        if (!a.ok) return Check(false, troubleWords(a.status, true))
        val name = (parseJson(a.body) as? JsonObject)("username").str
        return Check(true, if (name.isNotEmpty()) "Signed in as $name" else "Signed in")
    }

    fun signOut() = keep.putJson(TOKEN, emptyMap())

    companion object {
        const val API = "https://plex.tv/api/v2"
        const val PRODUCT = "Prism TV"
        const val TOKEN = "plex_token"
        const val CLIENT = "plex_client_id"
        const val STEPS = "Scan the code, or go to plex.tv/link on any device, and enter the code below. This page closes by itself once you approve."
    }
}
