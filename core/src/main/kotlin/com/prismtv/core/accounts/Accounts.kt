package com.prismtv.core.accounts

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.prismtv.core.net.Http

/**
 * Every account of the profile in use, as the add-on's Accounts page has them (accounts.py): the sign-ins, the keys,
 * and the sync choices between the tracking services. Network calls block: call them off the main thread.
 */
class Accounts(val http: Http, val keep: Keep, nuvioKey: String = "", version: String = "1") {
    val trakt = Trakt(http, keep)
    val simkl = Simkl(http, keep)
    val plex = Plex(http, keep)
    val stremio = StremioAccount(http, keep)
    val nuvio = Nuvio(http, keep, nuvioKey)
    val jellyfin = MediaServer(MediaServer.JELLYFIN, http, keep, version)
    val emby = MediaServer(MediaServer.EMBY, http, keep, version)

    fun server(id: String): MediaServer = if (id == MediaServer.EMBY) emby else jellyfin

    /** Signed in (or, for MDBList, its key typed): what the cards' ticks and the sync page go by. No network. */
    fun signedIn(id: String): Boolean = when (id) {
        "trakt" -> trakt.ready()
        "simkl" -> simkl.ready()
        "plex" -> plex.ready()
        "stremio" -> stremio.ready()
        "nuvio" -> nuvio.ready()
        "jellyfin" -> jellyfin.ready()
        "emby" -> emby.ready()
        "mdblist" -> keep[KeyCheck.MDBLIST].isNotBlank()
        else -> false
    }

    /** Starts signing in to [id] (Trakt, Simkl, Plex, Stremio, Nuvio). Network. */
    fun start(id: String): SignIn = when (id) {
        "trakt" -> trakt.start()
        "simkl" -> simkl.start()
        "plex" -> plex.start()
        "stremio" -> stremio.start()
        "nuvio" -> nuvio.start()
        else -> throw SignInTrouble("No sign-in for that card.")
    }

    /** Signs out of [id]; it is then no longer read from or sent to (signin.sign_out). Network for Stremio and the servers. */
    fun signOut(id: String) {
        when (id) {
            "trakt" -> trakt.signOut()
            "simkl" -> simkl.signOut()
            "plex" -> plex.signOut()
            "stremio" -> stremio.signOut()
            "nuvio" -> nuvio.signOut()
            "jellyfin", "emby" -> server(id).signOut()
        }
        sync.signedOut(id)
    }

    /** One check of [id] (network); [tmdb] checks TMDb, which the browse code owns. */
    fun check(id: String, tmdb: () -> Check): Check = when (id) {
        "tmdb" -> tmdb()
        "fanart" -> KeyCheck.fanart(http, keep[KeyCheck.FANART])
        "omdb" -> KeyCheck.omdb(http, keep[KeyCheck.OMDB])
        "mdblist" -> KeyCheck.mdblist(http, keep[KeyCheck.MDBLIST])
        "trakt" -> trakt.check()
        "simkl" -> simkl.check()
        "plex" -> plex.check()
        "stremio" -> stremio.check()
        "nuvio" -> nuvio.check()
        "jellyfin", "emby" -> server(id).check()
        "addons" -> keep["addon_links"].split(' ', '\n').count { it.isNotBlank() }.let { n ->
            if (n == 0) Check(false, "None yet (sign in to Nuvio or Stremio, or add a link)") else Check(true, "$n link${if (n == 1) "" else "s"} typed")
        }
        else -> Check(false, "")
    }.let { c -> c.copy(text = c.text + if (c.ok && id in Sync.TRACKERS && sync.mainId == id) " · main source" else "") }

    val sync = Sync(keep, ::signedIn)

    /**
     * A key typed or pasted (on the box, on the phone or in the welcome). MDBList's key is its sign-in: sync starts with
     * it as with the others' sign-ins (Trung, 21 Dec 2026: "default off but turns on once an account is linked or api
     * key entered"), and stops when the key is taken away.
     */
    fun keySaved(field: String, before: String, after: String) {
        val id = KEY_SIGN_INS[field] ?: return
        when {
            before.isBlank() && after.isNotBlank() -> sync.signedIn(id)
            before.isNotBlank() && after.isBlank() -> sync.signedOut(id)
        }
    }

    companion object {
        /** The keys that stand for a sign-in: the setting, then its service. */
        val KEY_SIGN_INS = mapOf(KeyCheck.MDBLIST to "mdblist")
    }
}

/**
 * Sync at a glance (accounts.sync_state, the Sync page): the main source (one tracking service, or every signed-in
 * one combined), and a switch per service for sending what is watched here. A service that is not signed in is
 * neither read nor sent to; the main source is always sent to.
 */
class Sync(private val keep: Keep, private val on: (String) -> Boolean) {
    data class Row(val id: String, val name: String, val on: Boolean, val main: Boolean, val read: Boolean, val send: Boolean)

    val mainId: String get() = keep[MAIN].ifEmpty { "none" }

    fun rows(): List<Row> {
        val main = mainId
        return TRACKERS.map { id ->
            val signed = on(id)
            val isMain = signed && main == id
            Row(id, NAMES.getValue(id), signed, isMain, isMain || (signed && main == COMBINED), signed && (isMain || keep.bool("send_$id")))
        }
    }

    val combined: Boolean get() = mainId == COMBINED && rows().any { it.on }

    /** What the Main source row shows. */
    fun mainLabel(rows: List<Row> = rows()): String = when {
        combined -> "All accounts, combined (" + rows.filter { it.read }.joinToString(", ") { it.name } + ")"
        else -> rows.firstOrNull { it.main }?.name ?: "None"
    }

    /** The Sync row's line (accounts.sync_line). */
    fun line(): String {
        val rows = rows()
        val also = rows.filter { it.send && !it.main }.map { it.name }
        val hasMain = combined || rows.any { it.main }
        if (!hasMain && also.isEmpty()) return "Nothing is synced yet"
        if (combined) {
            return "Main source: all accounts, combined · " + if (also.isNotEmpty()) "Progress sent to: " + also.joinToString(", ") else "Progress sent nowhere yet"
        }
        val main = mainLabel(rows)
        return listOfNotNull("Main source: " + if (main == "None") "none" else main, if (also.isNotEmpty()) "Also sent to: " + also.joinToString(", ") else null).joinToString(" · ")
    }

    /** A card's line: set up or not, then its part in sync (accounts.status_line). */
    fun part(id: String): String? {
        if (id !in TRACKERS || !on(id)) return null
        if (mainId == id) return "Main source"
        val read = mainId == COMBINED
        val sent = keep.bool("send_$id")
        return when {
            read && sent -> "Read and sent"
            read -> "Read"
            sent -> "Progress sent"
            else -> null
        }
    }

    fun makeMain(id: String) {
        keep[MAIN] = id
        keep["send_$id"] = "true"       // the main source always gets what is watched here
    }

    fun combine() {
        keep[MAIN] = COMBINED
    }

    fun noMain() {
        keep[MAIN] = "none"
    }

    fun setSend(id: String, send: Boolean) {
        keep["send_$id"] = send.toString()
    }

    /** Signing in turns sync on: the first service becomes the main source, and each gets what is watched here. */
    fun signedIn(id: String) {
        if (id !in TRACKERS) return
        if (mainId == "none") keep[MAIN] = id
        keep["send_$id"] = "true"
    }

    fun signedOut(id: String) {
        if (id !in TRACKERS) return
        if (mainId == id) keep[MAIN] = "none"
        keep["send_$id"] = "false"
    }

    companion object {
        const val MAIN = "sync_main"
        const val COMBINED = "combined"
        val TRACKERS = listOf("nuvio", "stremio", "trakt", "simkl", "mdblist")
        val NAMES = mapOf("nuvio" to "Nuvio", "stremio" to "Stremio", "trakt" to "Trakt", "simkl" to "Simkl", "mdblist" to "MDBList")
        const val COMBINED_WARNING = "This reads the whole watch history of every signed-in account. The first time, and after a new install, that can take several minutes; rows that follow what you watch fill in when it is done. One account as the main source is quicker."
    }
}

/** A QR code: [size] modules a side, dark where [dark] is true (row by row). */
class QrCode(val size: Int, private val dark: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]

    companion object {
        /** The code for [text] (medium error correction, as the add-on's), without its quiet border. */
        fun of(text: String): QrCode {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0))
            val n = m.width
            return QrCode(n, BooleanArray(n * n) { m.get(it % n, it / n) })
        }
    }
}
