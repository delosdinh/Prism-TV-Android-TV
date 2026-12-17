package com.prismtv.core.accounts

import com.prismtv.core.net.Http
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import java.util.Base64
import java.util.UUID

/**
 * A Nuvio account, as the add-on's sync/nuvio.py signs in (the calls Nuvio's own TV app makes): a device login with
 * a QR code at nuvio.tv/link, then the account's tokens, renewed when they run out. Nuvio's server wants a public
 * (publishable) key in an `apikey` header: Nuvio's own one ([publicKey]) or a self-hosted server's, typed at the
 * card with the server's address.
 */
class Nuvio(
    private val http: Http,
    private val keep: Keep,
    /** Nuvio's own public key: empty while none is built in (then only a self-hosted server can be used). */
    private val publicKey: String,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    val url: String get() = keep[SERVER].trim().trimEnd('/').ifEmpty { DEFAULT_URL }
    private val anon: String get() = keep[SERVER_KEY].trim().ifEmpty { if (keep[SERVER].isBlank()) publicKey else "" }

    /** A key to reach the server with (Nuvio's own, or the self-hosted server's). */
    fun usable(): Boolean = anon.isNotEmpty()

    fun ready(): Boolean = keep.json(TOKEN)("refresh_token").str.isNotEmpty()

    private fun publicHeaders() = mapOf("apikey" to anon, "Accept" to "application/json")

    private fun clientId(): String = keep.json(TOKEN)("client_id").str.ifEmpty { keep[CLIENT].ifEmpty { UUID.randomUUID().toString().also { keep[CLIENT] = it } } }

    fun start(): SignIn {
        if (!usable()) throw SignInTrouble("Nuvio sign-in isn’t ready in this version yet.")
        val nonce = UUID.randomUUID().toString()
        val a = http.post(
            "$url/rest/v1/rpc/start_device_login_session",
            body(mapOf("p_device_nonce" to nonce, "p_redirect_base_url" to DEVICE_PAGE, "p_device_type" to "tv", "p_device_name" to DEVICE_NAME)),
            publicHeaders(),
        )
        val row = firstObject(a)
        if (a.ok && row("device_code").str.isNotEmpty()) {
            val device = row("device_code").str
            return SignIn(
                row("user_code").str,
                row("verification_uri_complete").str.ifEmpty { row("verification_uri").str }.ifEmpty { DEVICE_PAGE },
                600, row("poll_interval_seconds").int ?: 3, STEPS,
            ) { poll(device, nonce) }
        }
        if (a.status != 404 && "start_device_login_session" !in a.body) throw SignInTrouble("Couldn’t start Nuvio sign-in (${troubleWords(a.status, false)}).")
        // the older call, as Nuvio's TV app falls back to it
        val b = http.post(
            "$url/rest/v1/rpc/start_tv_login_session",
            body(mapOf("p_device_nonce" to nonce, "p_redirect_base_url" to LOGIN_PAGE, "p_device_name" to DEVICE_NAME)),
            publicHeaders(),
        )
        val old = firstObject(b)
        val code = old("code").str
        if (!b.ok || code.isEmpty()) throw SignInTrouble("Couldn’t start Nuvio sign-in (${troubleWords(b.status, false)}).")
        return SignIn(code, old("web_url").str.ifEmpty { LOGIN_PAGE }, 600, old("poll_interval_seconds").int ?: 3, STEPS) { poll(code, nonce) }
    }

    fun poll(device: String, nonce: String): Poll {
        val a = http.post("$url/rest/v1/rpc/poll_tv_login_session", body(mapOf("p_code" to device, "p_device_nonce" to nonce)), publicHeaders())
        if (a.status == 0) return Poll.WAIT
        return when (firstObject(a)("status").str.lowercase()) {
            "approved" -> {
                val t = http.post("$url/functions/v1/tv-logins-exchange", body(mapOf("code" to device, "device_nonce" to nonce)), publicHeaders())
                if (store(parseJson(t.body) as? JsonObject)) Poll.OK else Poll.FAILED
            }
            "expired" -> Poll.EXPIRED
            "used", "cancelled" -> Poll.FAILED
            else -> Poll.WAIT
        }
    }

    private fun store(data: JsonObject?): Boolean {
        val access = data("access_token").str
        if (access.isEmpty()) return false
        val old = keep.json(TOKEN)
        val claims = claims(access)
        keep.putJson(
            TOKEN,
            mapOf(
                "access_token" to access,
                "refresh_token" to data("refresh_token").str.ifEmpty { old("refresh_token").str },
                "user_id" to claims("sub").str.ifEmpty { old("user_id").str },
                "email" to claims("email").str.ifEmpty { old("email").str },
                "client_id" to clientId(),
            ),
        )
        return true
    }

    /** An access token that works, renewed when it is about to run out; null when the sign-in is gone. */
    fun access(): String? {
        val t = keep.json(TOKEN)
        val access = t("access_token").str
        if (access.isNotEmpty() && (claims(access)("exp").long ?: 0L) - 60 > clock()) return access
        val refresh = t("refresh_token").str
        if (refresh.isEmpty()) return null
        val a = http.post("$url/auth/v1/token?grant_type=refresh_token", body(mapOf("refresh_token" to refresh)), publicHeaders())
        val d = parseJson(a.body) as? JsonObject
        return if (a.ok && store(d)) d("access_token").str else null
    }

    fun headers(): Map<String, String>? = access()?.let { publicHeaders() + ("Authorization" to "Bearer $it") }

    /**
     * The profile of the Nuvio account this Prism TV profile syncs with (the add-on's nuvio_profile, kept with this
     * profile's settings): its progress, watched titles, library, add-ons and collections.
     */
    val profile: Int get() = keep[PROFILE].toIntOrNull()?.coerceAtLeast(1) ?: 1

    /** Every profile on the account, in Nuvio's order: (index, name). Empty when not signed in or not answered. Network. */
    fun profiles(): List<Pair<Int, String>> {
        if (!ready()) return emptyList()
        val h = headers() ?: return emptyList()
        val a = http.post("$url/rest/v1/rpc/sync_pull_profiles", "{}", h)
        if (!a.ok) return emptyList()
        return parseJson(a.body).objs.sortedBy { it("profile_index").int ?: 99 }
            .mapIndexed { i, r -> (r("profile_index").int ?: (i + 1)) to r("name").str }
    }

    /** The account's first profile's name (for the card's check). */
    fun check(): Check {
        if (!ready()) return Check(false, "Not signed in")
        val h = headers() ?: return Check(false, "Sign-in refused: sign in again")
        val a = http.post("$url/rest/v1/rpc/sync_pull_profiles", "{}", h)
        if (!a.ok) return Check(false, troubleWords(a.status, true))
        val name = parseJson(a.body).objs.minByOrNull { it("profile_index").int ?: 99 }("name").str
        return Check(true, if (name.isNotEmpty()) "Signed in · $name" else "Signed in")
    }

    /** The account whose data the profile reads (a shared account's owner), else the signed-in user. */
    private fun owner(h: Map<String, String>): String {
        val a = http.post("$url/rest/v1/rpc/get_sync_owner", "{}", h)
        val id = if (a.ok) (parseJson(a.body) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty() else ""
        return id.ifEmpty { keep.json(TOKEN)("user_id").str }
    }

    /**
     * The profile's collections as Nuvio's apps sync them (sync_pull_collections: one collections_json per profile,
     * in the collection file's format; also those sent to Nuvio from kaptain.stream). Null when not signed in or
     * not answered; an empty list when the account has none. Network.
     */
    fun collections(profile: Int = this.profile): kotlinx.serialization.json.JsonElement? {
        if (!ready()) return null
        val h = headers() ?: return null
        val a = http.post("$url/rest/v1/rpc/sync_pull_collections", "{\"p_profile_id\":$profile}", h)
        if (!a.ok) return null
        val rows = parseJson(a.body)
        val first = (rows as? kotlinx.serialization.json.JsonArray)?.firstOrNull() ?: rows
        val blob = (first as? JsonObject)?.get("collections_json") ?: return kotlinx.serialization.json.JsonArray(emptyList())
        val list = if (blob is kotlinx.serialization.json.JsonPrimitive && blob.isString) parseJson(blob.content) else blob
        return list as? kotlinx.serialization.json.JsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())
    }

    /** The account's add-ons, in its order, switched-on ones only: (manifest link, name). Network. */
    fun addons(profile: Int = this.profile): List<Pair<String, String>> {
        if (!ready()) return emptyList()
        val h = headers() ?: return emptyList()
        val a = http.get(
            withQuery("$url/rest/v1/addons", mapOf("select" to "*", "user_id" to "eq.${owner(h)}", "profile_id" to "eq.$profile", "order" to "sort_order.asc")),
            h,
        )
        if (!a.ok) return emptyList()
        return parseJson(a.body).objs.mapNotNull { r ->
            val link = r("url").str
            val on = (r("enabled") as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull != false
            if (link.isEmpty() || !on) null else link to r("name").str
        }
    }

    fun signOut() = keep.putJson(TOKEN, emptyMap())

    companion object {
        /** The setting of the Nuvio profile this one syncs with (the add-on's id). */
        const val PROFILE = "nuvio_profile"
        const val DEFAULT_URL = "https://api.nuvio.tv"

        /**
         * Nuvio's own public (publishable) key, the one every Nuvio app ships to reach Nuvio's server: not a secret
         * and not the person's. Trung's yes to building it in (decision card, 9 Dec 2026).
         */
        const val PUBLISHED_KEY = "sb_publishable_1Clq8rlTVACkdcZuqr6_AD__xUUC_EN"
        const val DEVICE_PAGE = "https://nuvio.tv/link"
        const val LOGIN_PAGE = "https://nuvio.tv/tv-login"
        const val DEVICE_NAME = "Prism TV (Android TV)"
        const val TOKEN = "nuvio_token"
        const val CLIENT = "nuvio_client_id"
        const val SERVER = "nuvio_url"
        const val SERVER_KEY = "nuvio_anon"
        const val STEPS = "Scan the code with your phone and approve Prism TV there; or go to nuvio.tv/link on any device and enter the code below. This page closes by itself once you approve."

        /** A JWT's claims (its middle part); empty when it is not one. */
        fun claims(token: String): JsonObject? = try {
            val part = token.split('.').getOrNull(1) ?: ""
            parseJson(String(Base64.getUrlDecoder().decode(part.padEnd((part.length + 3) / 4 * 4, '=')), Charsets.UTF_8)) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
