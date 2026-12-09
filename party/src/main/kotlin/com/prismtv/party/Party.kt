package com.prismtv.party

import com.prismtv.core.net.Http
import com.prismtv.core.net.UrlHttp
import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.int
import com.prismtv.core.net.invoke
import com.prismtv.core.net.long
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str
import com.prismtv.core.net.withQuery
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Watch Party: the part with no Android in it (the Kodi add-on's party_core.py, rule for rule, so a TV with Kodi and
 * a TV with this app keep step in one room). Friends watch one title together, each on their own box. A small relay
 * (each person's own Cloudflare Worker; relay/PROTOCOL.md, version 1) passes on which title, playing or paused, and
 * the position. It never carries a link to a video: every box finds its own stream.
 *
 * Here: codes and addresses, the relay's calls (PartyClient), where the film stands now (View), and what a box does
 * about it (Brain). Brain only decides; the app carries the decisions out. Everything is told the time, so the tests
 * need no clock and no player. Never logged anywhere: the relay's address, the code, a token.
 */

object PartyText {
    /** What someone typed, as a room code ("" when it cannot be one). Small letters, spaces and dashes are fine. */
    fun cleanCode(text: String?): String {
        val code = (text ?: "").uppercase().filter { it in 'A'..'Z' }
        return if (code.length == PartyTiming.CODE_LENGTH && code.all { it in PartyTiming.CODE_LETTERS }) code else ""
    }

    /** KMTQXR as it is shown and read out: KMT QXR. */
    fun splitCode(code: String): String =
        if (code.length == PartyTiming.CODE_LENGTH) code.substring(0, 3) + " " + code.substring(3) else code

    private val ADDRESS = Regex("^(?:(https?)://)?([A-Za-z0-9.-]+(?::\\d{1,5})?)(?:/.*)?$")
    private val HOME_NETWORK = Regex("^(localhost|127\\.|10\\.|192\\.168\\.|172\\.(1[6-9]|2\\d|3[01])\\.)")
    private val INVITE = Regex("^(?:https?://)?([^/\\s]+)/j/([A-Za-z -]+)/?$")

    /**
     * A relay's address as typed or pasted ("name.workers.dev", with or without https://, or a whole invitation
     * link), as "https://host". "" when it is not an address. Plain http only for a relay on this network.
     */
    fun cleanRelay(text: String?): String {
        val found = ADDRESS.find((text ?: "").trim()) ?: return ""
        val host = found.groupValues[2].lowercase()
        if ('.' !in host) return ""
        var scheme = found.groupValues[1].ifEmpty { "https" }
        if (scheme == "http" && !HOME_NETWORK.containsMatchIn(host)) scheme = "https"
        return "$scheme://$host"
    }

    /** (relay, code) from an invitation link "https://host/j/KMTQXR"; ("", code) from a bare code; ("", ""). */
    fun parseInvite(text: String?): Pair<String, String> {
        val t = (text ?: "").trim()
        val found = INVITE.find(t)
        if (found != null) {
            val relay = cleanRelay(t)
            val code = cleanCode(found.groupValues[2])
            return if (relay.isNotEmpty() && code.isNotEmpty()) relay to code else "" to ""
        }
        return "" to cleanCode(t)
    }

    fun inviteLink(relay: String, code: String): String = relay.trimEnd('/') + "/j/" + code

    fun clockText(seconds: Double?): String {
        val s = maxOf(0, (seconds ?: 0.0).toInt())
        val h = s / 3600
        val rest = s % 3600
        return if (h > 0) "%d:%02d:%02d".format(h, rest / 60, rest % 60) else "%d:%02d".format(rest / 60, rest % 60)
    }

    fun watchingText(room: Room): String {
        val names = room.members.map { it.name }
        return if (names.isEmpty()) "" else "${names.size} watching: ${names.joinToString(", ")}"
    }

    /** The relay's words for a refusal, as a sentence for a pop-up. */
    fun why(reason: String): String = when (reason) {
        "no_room" -> "There is no Watch Party with that code."
        "ended" -> "That Watch Party has ended."
        "full" -> "That Watch Party is full."
        "offline" -> "The relay could not be reached. Check the network and the relay address."
        else -> "The relay did not answer as expected. Check the relay address."
    }

    /** Where the steps for making a relay are (the QR code on the "needs a relay" page). */
    const val SETUP_URL = "https://github.com/delosdinh/prism-watch-party-relay#readme"
}

/** What makes two titles the same: the kind, the TMDb number and, for an episode, its season and number. */
data class TitleKey(val type: String, val tmdb: Int, val season: Int?, val episode: Int?)

/** The title as the room holds it: numbers and a name only. */
data class PartyTitle(
    val type: String,
    val tmdb: Int,
    val imdb: String = "",
    val name: String = "",
    val year: Int = 0,
    val season: Int? = null,
    val episode: Int? = null,
) {
    val key: TitleKey get() = TitleKey(type, tmdb, season, episode)

    fun json(): JsonObject = buildJsonObject {
        put("type", type)
        put("tmdb", tmdb)
        put("imdb", imdb)
        put("name", name)
        put("year", year)
        if (type == "episode") {
            put("season", season)
            put("episode", episode)
        }
    }

    companion object {
        private val IMDB = Regex("^tt\\d{5,10}$")

        /** The title as the room holds it; null when it cannot be named (no TMDb number, an episode without one). */
        fun make(
            kind: String,
            tmdb: Int?,
            imdb: String? = "",
            name: String? = "",
            year: Int? = 0,
            season: Int? = null,
            episode: Int? = null,
        ): PartyTitle? {
            if (tmdb == null || tmdb <= 0 || kind !in setOf("movie", "episode")) return null
            if (kind == "episode" && (season == null || episode == null)) return null
            return PartyTitle(
                kind, tmdb, imdb?.takeIf { IMDB.matches(it) } ?: "", (name ?: "").take(24), maxOf(0, year ?: 0),
                season.takeIf { kind == "episode" }, episode.takeIf { kind == "episode" },
            )
        }

        fun from(o: JsonObject?): PartyTitle? {
            o ?: return null
            return make(o("type").str, o("tmdb").int, o("imdb").str, o("name").str, o("year").int, o("season").int, o("episode").int)
        }
    }
}

data class Member(val id: String, val name: String, val host: Boolean)

/** Playing or paused, where, when on the relay's clock (ms), by whom and how. */
data class Play(
    val state: String,
    val position: Double,
    val at: Long,
    val by: String,
    val byId: String,
    val kind: String,
)

/** A room as the relay gave it. */
data class Room(
    val code: String,
    val rev: Long,
    val now: Long,
    val status: String,
    val openControl: Boolean,
    val title: PartyTitle?,
    val play: Play?,
    val members: List<Member>,
    val you: Member?,
) {
    val host: Member? get() = members.firstOrNull { it.host }

    companion object {
        fun from(o: JsonObject?): Room? {
            o ?: return null
            val p = o("play").obj
            fun member(m: JsonObject?) = m?.let { Member(it("id").str, it("name").str, it("host").bool == true) }
            return Room(
                code = o("code").str,
                rev = o("rev").long ?: 0,
                now = o("now").long ?: 0,
                status = o("status").str,
                openControl = o("open_control").bool == true,
                title = PartyTitle.from(o("title").obj),
                play = p?.let {
                    Play(it("state").str, it("position").double ?: 0.0, it("at").long ?: 0, it("by").str, it("by_id").str, it("kind").str)
                },
                members = o("members").objs.mapNotNull(::member),
                you = member(o("you").obj),
            )
        }
    }
}

/** What a box's player is doing: the party's title (key and all) or none, playing or paused, where. */
data class Local(val title: TitleKey?, val info: PartyTitle?, val playing: Boolean, val position: Double) {
    companion object {
        fun of(info: PartyTitle?, playing: Boolean, position: Double) = Local(info?.key, info, playing, position)
    }
}

/** What a box sends to the relay's play call. */
data class Send(val state: String, val position: Double, val kind: String, val title: PartyTitle? = null) {
    fun json(): JsonObject = buildJsonObject {
        put("state", state)
        put("position", position)
        put("kind", kind)
        if (title != null) put("title", title.json())
    }
}

/** What Brain asks the app to do. */
sealed class Step {
    data class Open(val title: PartyTitle) : Step()
    object Pause : Step() { override fun toString() = "Pause" }
    object Resume : Step() { override fun toString() = "Resume" }
    data class Seek(val seconds: Double) : Step()
    data class Out(val body: Send) : Step()
    data class Banner(val text: String) : Step()
    object Leave : Step() { override fun toString() = "Leave" }
    object Ended : Step() { override fun toString() = "Ended" }
    object Rejoin : Step() { override fun toString() = "Rejoin" }
}

/** A call the relay refused or that did not get through. [reason] is the relay's word for it. */
class PartyError(val reason: String, val status: Int = 0) : Exception(reason)

// ---- the relay's calls ----------------------------------------------------------------------------------------------

/**
 * One box's line to a room: the relay's address, the code and this box's token (sent only in the Authorization
 * header, never in a link). Blocking: call from an IO thread. [poll] serves the long wait (it must outlast the
 * relay's 20 seconds); [http] the rest.
 */
class PartyClient(
    relay: String,
    var code: String = "",
    var token: String = "",
    private val http: Http = UrlHttp(8_000, 10_000),
    private val poll: Http = UrlHttp(8_000, PartyTiming.POLL_TIMEOUT_S * 1000),
) {
    val relay: String = relay.trimEnd('/')

    private fun headers() = if (token.isNotEmpty()) mapOf("Authorization" to "Bearer $token") else emptyMap()

    private fun answer(status: Int, body: String): JsonObject {
        val o = parseJson(body).obj
        if (status !in 200..299) {
            val reason = o?.get("error").str
            throw PartyError(reason.ifEmpty { if (status == 0) "offline" else "failed" }, status)
        }
        return o ?: JsonObject(emptyMap())
    }

    private fun post(path: String, body: JsonObject): Room {
        val a = http.post(relay + path, body.toString(), headers())
        return room(answer(a.status, a.body))
    }

    private fun room(o: JsonObject): Room {
        o["token"]?.str?.takeIf { it.isNotEmpty() }?.let { token = it }
        val room = Room.from(o["room"].obj) ?: Room("", 0, 0, "", false, null, null, emptyList(), null)
        if (room.code.isNotEmpty()) code = room.code
        return room
    }

    fun create(name: String, title: PartyTitle? = null, play: Pair<String, Double>? = null, openControl: Boolean = true): Room =
        post("/v1/rooms", buildJsonObject {
            put("name", name)
            if (title != null) put("title", title.json()) else put("title", null as String?)
            put("open_control", openControl)
            if (play != null) put("play", buildJsonObject { put("state", play.first); put("position", play.second) })
        })

    fun join(name: String): Room = post("/v1/rooms/$code/join", buildJsonObject { put("name", name) })

    /** The room once it has changed since [rev], or as it is after [wait] seconds. */
    fun wait(rev: Long, wait: Int = PartyTiming.POLL_WAIT_S): Room {
        val url = withQuery("$relay/v1/rooms/$code", mapOf("rev" to rev, "wait" to wait))
        val a = (if (wait > 0) poll else http).get(url, headers())
        return room(answer(a.status, a.body))
    }

    fun play(body: Send): Room = post("/v1/rooms/$code/play", body.json())

    fun settings(openControl: Boolean): Room = post("/v1/rooms/$code/settings", buildJsonObject { put("open_control", openControl) })

    fun leave(): Room = post("/v1/rooms/$code/leave", JsonObject(emptyMap()))

    fun end(): Room = post("/v1/rooms/$code/end", JsonObject(emptyMap()))
}

// ---- where the film stands ------------------------------------------------------------------------------------------

/** A room as the relay gave it, with the moment it arrived (this box's steady clock, seconds). */
class View(val room: Room, val received: Double) {
    /**
     * Where the film stands at [now]. The relay's own clock says how long it has been playing; this box's clock only
     * adds the time since the answer came in, so two boxes need not agree on the time of day.
     */
    fun expected(now: Double): Double {
        val play = room.play
        val position = play?.position ?: 0.0
        if (play?.state != "playing") return position
        return position + maxOf(0.0, (room.now - play.at) / 1000.0) + maxOf(0.0, now - received)
    }
}

// ---- what a box does ------------------------------------------------------------------------------------------------

/**
 * Decides, for one box in one party. It is told three things and answers with a list of steps:
 * [onView] the relay sent the room; [onLocal] this box's player started, paused, resumed, was moved, stopped;
 * [follow] a second went by. `local` is null while nothing of Prism TV's plays.
 */
class Brain {
    var view: View? = null
        private set
    var me = Member("", "", false)
        private set
    var guardUntil = 0.0       // until then, what the player reports is the room's doing
    var holdUntil = 0.0        // until then, this box's own pause or jump is on its way to the relay
    var ownPause = false       // a guest paused for themself while only the host may pause
    var opened: TitleKey? = null   // the title this box was asked to open (asked once per start)
    var tight = false          // someone just paused, resumed or jumped: line up closely
    var lead = 0.0
    var lastSeek = -1e9
    var lastTick = -1e9
    private var settle = listOf<Double>()  // host: when to say where the player really is (PartyTiming.SETTLE_S)
    private var toldHostOnly = false

    val room: Room? get() = view?.room

    fun canControl(): Boolean = me.host || room?.openControl == true

    private fun byOther(): Boolean = room?.play?.byId != me.id

    private fun settleFrom(now: Double) {
        if (me.host) settle = PartyTiming.SETTLE_S.map { now + it }
    }

    private fun mine(local: Local?): Boolean =
        local?.title != null && local.title == room?.title?.key

    /** Catch Up on the party's page: open the room's title again if needed, and line up closely. */
    fun catchUp() {
        opened = null
        ownPause = false
        tight = true
    }

    fun onView(room: Room, local: Local?, now: Double): List<Step> {
        val old = this.room
        view = View(room, now)
        val you = room.you ?: return listOf(Step.Rejoin)
        val wasHost = me.host
        me = you
        if (room.status != "open") return listOf(Step.Ended)
        val steps = mutableListOf<Step>()
        if (old != null) {
            val before = old.members.associate { it.id to it.name }
            val after = room.members.associate { it.id to it.name }
            for ((id, name) in after) if (id !in before && id != me.id) steps += Step.Banner("$name joined")
            for ((id, name) in before) if (id !in after && id != me.id) steps += Step.Banner("$name left")
            if (me.host && !wasHost) steps += Step.Banner("You are the host now")
            if (old.openControl != room.openControl && !me.host) {
                steps += Step.Banner(if (room.openControl) "Everyone can pause" else "Only the host can pause")
            }
        }
        val play = room.play
        val fresh = old == null || old.play?.at != play?.at || old.play?.kind != play?.kind
        val kind = play?.kind
        if (fresh && kind == "start") opened = null
        if (fresh && kind != "tick" && byOther()) {
            tight = true
            val who = play?.by?.ifEmpty { null } ?: "Someone"
            if (old != null) {
                val text = when (kind) {
                    "pause" -> "Paused by $who"
                    "play" -> "Resumed by $who"
                    "seek" -> "$who skipped to ${PartyText.clockText(play?.position)}"
                    "stop" -> "$who stopped playing"
                    "start" -> "$who started ${room.title?.name?.ifEmpty { null } ?: "a new title"}"
                    else -> null
                }
                if (text != null) steps += Step.Banner(text)
            }
        }
        return steps + follow(local, now)
    }

    /** The player's own events: "started", "paused", "resumed", "seeked", "stopped", "ended". */
    fun onLocal(event: String, local: Local?, now: Double): List<Step> {
        val room = this.room
        if (room == null || room.status != "open") return emptyList()
        val position = local?.position ?: 0.0
        if (event == "started") {
            if (local?.title == null) return emptyList()      // a trailer, a screensaver clip: not the party's
            if (me.host) {
                holdUntil = now + PartyTiming.GUARD_S
                lastTick = now
                settleFrom(now)
                return listOf(Step.Out(Send("playing", position, "start", local.info)))
            }
            if (mine(local)) {
                guardUntil = 0.0                               // the title the room asked for is running: line up now
                tight = true
                return follow(local, now)
            }
            return listOf(Step.Leave, Step.Banner("You left the Watch Party"))
        }
        if (event == "stopped" || event == "ended") {
            return if (me.host && local?.title != null) listOf(Step.Out(Send("waiting", position, "stop"))) else emptyList()
        }
        if (!mine(local) || now < guardUntil) return emptyList()
        if (event !in setOf("paused", "resumed", "seeked")) return emptyList()
        local!!
        if (!canControl()) {
            when (event) {
                "paused" -> ownPause = true                    // their own pause: the room plays on
                "resumed" -> {
                    ownPause = false
                    tight = true                               // and they are brought back to where the room is
                    return follow(local, now)
                }
                else -> if (!toldHostOnly) {
                    toldHostOnly = true
                    return listOf(Step.Banner("Only the host can skip"))
                }
            }
            return emptyList()
        }
        ownPause = false
        holdUntil = now + PartyTiming.GUARD_S                  // the room is not followed until it has heard of this
        if (local.playing) settleFrom(now)                     // a pause stands where it was sent; a resume or a jump may not
        val kind = mapOf("paused" to "pause", "resumed" to "play", "seeked" to "seek").getValue(event)
        return listOf(Step.Out(Send(if (local.playing) "playing" else "paused", position, kind)))
    }

    /** A second went by. */
    fun follow(local: Local?, now: Double): List<Step> {
        val room = this.room
        if (room == null || room.status != "open" || room.title == null) return emptyList()
        val play = room.play
        val state = play?.state
        val host = me.host
        if (!mine(local)) {
            if (host || state == "waiting") return emptyList()     // the host leads: nothing is ever opened on its box
            val key = room.title.key
            if (opened == key) return emptyList()                 // asked once; a viewer who stopped it is left alone
            opened = key
            tight = true
            return listOf(Step.Open(room.title))
        }
        local!!
        if (now < maxOf(guardUntil, holdUntil)) return emptyList()
        val position = local.position
        val playing = local.playing
        val byOther = byOther()
        val roomAt = play?.position ?: 0.0
        if (state != "playing") {
            val steps = mutableListOf<Step>()
            if (playing) {
                if (host && !byOther) return tick(local, now)     // the host's own state leads; the room hears of it
                steps += Step.Pause
            }
            if (state == "paused" && Math.abs(position - roomAt) > PartyTiming.EVENT_DRIFT_S && !(host && !byOther)) {
                steps += Step.Seek(roomAt)
            }
            if (steps.isNotEmpty()) {
                guardUntil = now + PartyTiming.GUARD_S
                tight = false
            }
            return steps
        }
        val target = view!!.expected(now)
        if (!playing) {
            if (ownPause) return emptyList()
            if (host && !byOther) return tick(local, now)
            val steps = mutableListOf<Step>()
            if (Math.abs(position - target) > PartyTiming.EVENT_DRIFT_S) steps += Step.Seek(target)
            steps += Step.Resume
            guardUntil = now + PartyTiming.GUARD_S
            tight = false
            settleFrom(now)
            return steps
        }
        if (host && !(tight && byOther)) return tick(local, now)  // the host's clock leads; it only follows others
        val wasTight = tight
        val limit = if (wasTight) PartyTiming.EVENT_DRIFT_S else PartyTiming.DRIFT_S
        val off = position - target
        if (Math.abs(off) <= limit) {
            tight = false
            return emptyList()
        }
        if (now - lastSeek < PartyTiming.SEEK_GAP_S) return emptyList()
        if (!wasTight && now - lastSeek < 4 * PartyTiming.SEEK_GAP_S && Math.abs(off) < 2 * PartyTiming.MAX_LEAD_S) {
            // the last correction did not land (nobody jumped since): the stream took longer to start again than was
            // allowed for, so the next jump aims that much further ahead
            lead = maxOf(0.0, minOf(PartyTiming.MAX_LEAD_S, lead - off))
        }
        lastSeek = now
        guardUntil = now + PartyTiming.GUARD_S
        tight = false
        settleFrom(now)
        return listOf(Step.Seek(target + lead))
    }

    /**
     * The host's "this is where I am": every half minute, and a few seconds after a start, a resume or a jump. It also
     * mends a pause or jump the relay never heard of.
     */
    private fun tick(local: Local, now: Double): List<Step> {
        if (!me.host || now < maxOf(guardUntil, holdUntil)) return emptyList()
        val due = settle.any { it <= now }
        if (!due && now - lastTick < PartyTiming.TICK_S) return emptyList()
        settle = settle.filter { it > now }
        lastTick = now
        return listOf(Step.Out(Send(if (local.playing) "playing" else "paused", local.position, "tick")))
    }
}
