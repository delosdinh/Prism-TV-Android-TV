package com.prismtv.tv.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.Nav

/** A page on the hub bar. */
data class Hub(val id: String, val title: String)

/** Where focus is on Home. */
enum class HomeArea { BAR, CAPSULE, SPOTLIGHT }

/** A made-up Spotlight title for build step 1 (real titles come with the sources in a later step). */
data class SpotTitle(val title: String, val line: String, val picture: Int)

/**
 * Home in build step 1: the hub bar, the right capsule and a Spotlight of made-up titles over three made-up
 * pictures. The Kodi skin's keys: Left and Right along the bar, Right past Search to the right capsule, Down to the
 * Spotlight, Back on the Spotlight to the bar, Back on the bar (or OK on the right capsule) to the Control Centre,
 * Prism TV's own over Home (Trung, 9 Dec 2026: "it should open within the app"). Menu opens Prism TV's Settings.
 */
class HomeModel(
    private val store: SettingsStore,
    private val motion: FocusMotion,
    private val openSettings: () -> Unit,
    /** Back on the bar. */
    private val back: () -> Unit,
    /** OK on the right capsule. */
    private val capsule: () -> Unit,
    private val say: (String) -> Unit,
) {
    /** The hub bar: Watch Now, the hubs switched on in Settings › Home › Hubs and pages (the skin's order), Search. */
    val hubs: List<Hub>
        get() = listOf(Hub("watch", "Watch Now")) +
            ORDER.filter { (id, _) -> store.bool("hub_$id") }.map { (id, title) -> Hub(id, title) } +
            Hub(SEARCH, "Search")

    var area by mutableStateOf(HomeArea.BAR)
        private set

    private var barAtRaw by mutableIntStateOf(0)

    /** The focused (or, off the bar, the active) tab. */
    val barAt: Int get() = barAtRaw.coerceIn(0, hubs.size - 1)

    /** Play (0) or More Info (1). */
    var buttonAt by mutableIntStateOf(0)
        private set

    /** The Spotlight's title on show; it turns every [TURN_MS] ms, and any move restarts the wait. */
    var spotAt by mutableIntStateOf(0)
        private set
    var lastMove = 0L
        private set

    /** Debug builds (CI's pictures): one picture held behind Home whatever the Spotlight shows; null: its own. */
    var pinnedPicture by mutableStateOf<Int?>(null)

    val spotlight = listOf(
        SpotTitle("Northern Lights", "Sample title  ·  2026  ·  Documentary", 2),
        SpotTitle("The Coast Road", "Sample title  ·  2025  ·  Drama", 1),
        SpotTitle("After Dusk", "Sample title  ·  2026  ·  Thriller", 0),
    )

    /** Nothing open and the remote left alone a while: a moment Automatic may change the colours in. */
    val quiet: Boolean get() = FocusMotion.now() - lastMove > 20_000

    fun onKey(k: Nav): Boolean {
        lastMove = FocusMotion.now()
        if (k == Nav.MENU) {
            openSettings()
            return true
        }
        when (area) {
            HomeArea.BAR -> bar(k)
            HomeArea.CAPSULE -> onCapsule(k)
            HomeArea.SPOTLIGHT -> spot(k)
        }
        return true
    }

    private fun bar(k: Nav) {
        val n = hubs.size
        when (k) {
            Nav.LEFT -> if (barAt > 0) {
                barAtRaw = barAt - 1
                motion.moved(-1f, 0f)
            } else {
                motion.bumped(-1f, 0f)
            }
            Nav.RIGHT -> if (barAt < n - 1) {
                barAtRaw = barAt + 1
                motion.moved(1f, 0f)
            } else {
                area = HomeArea.CAPSULE
                motion.moved(1f, 0f)
            }
            Nav.DOWN -> {
                area = HomeArea.SPOTLIGHT
                buttonAt = 0
                motion.moved(0f, 1f)
            }
            Nav.OK -> say("${hubs[barAt].title} comes in a later step.")
            Nav.BACK -> back()
            else -> Unit
        }
    }

    private fun onCapsule(k: Nav) {
        when (k) {
            Nav.LEFT, Nav.BACK -> {
                area = HomeArea.BAR
                barAtRaw = hubs.size - 1
                motion.moved(-1f, 0f)
            }
            Nav.RIGHT -> motion.bumped(1f, 0f)
            Nav.DOWN -> {
                area = HomeArea.SPOTLIGHT
                buttonAt = 0
                motion.moved(0f, 1f)
            }
            Nav.OK -> capsule()
            else -> Unit
        }
    }

    private fun spot(k: Nav) {
        when (k) {
            Nav.LEFT -> if (buttonAt > 0) {
                buttonAt--
                motion.moved(-1f, 0f)
            } else {
                motion.bumped(-1f, 0f)
            }
            Nav.RIGHT -> if (buttonAt < 1) {
                buttonAt++
                motion.moved(1f, 0f)
            } else {
                motion.bumped(1f, 0f)
            }
            Nav.UP, Nav.BACK -> {
                area = HomeArea.BAR
                motion.moved(0f, -1f)
            }
            Nav.DOWN -> motion.bumped(0f, 1f)
            Nav.OK, Nav.PLAY_PAUSE -> say(if (buttonAt == 0 && k == Nav.OK || k == Nav.PLAY_PAUSE) "Playing comes in a later step." else "Title pages come in a later step.")
            else -> Unit
        }
    }

    /** The Spotlight's clock: turns to the next title when [TURN_MS] have passed since the last turn or move. */
    fun turn(now: Long, since: Long): Boolean {
        if (now - maxOf(since, lastMove) < TURN_MS) return false
        spotAt = (spotAt + 1) % spotlight.size
        return true
    }

    companion object {
        const val SEARCH = "search"
        const val TURN_MS = 9_000L

        /** The skin's default order (gen_skin.ORDER_DEFAULT) without YouTube and Add-ons. */
        val ORDER = listOf(
            "movies" to "Movies",
            "tv" to "TV Shows",
            "discover" to "Discover",
            "music" to "Music",
            "upcoming" to "Upcoming",
            "servers" to "Servers",
            "iptv" to "IPTV",
            "photos" to "Photos",
        )
    }
}
