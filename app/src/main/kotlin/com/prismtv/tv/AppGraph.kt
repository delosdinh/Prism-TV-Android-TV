package com.prismtv.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.SettingsStore
import com.prismtv.design.motion.FocusMotion
import com.prismtv.tv.cc.ControlCentreModel
import com.prismtv.tv.home.HomeModel
import com.prismtv.tv.looks.LooksModel
import com.prismtv.tv.samples.SamplesModel
import com.prismtv.tv.settings.SettingsModel
import com.prismtv.tv.settings.StepsKind
import java.time.LocalTime

/** What Prism TV asks of the box (the activity gives it; tests give a stand-in). */
interface Platform : ControlCentreModel.Asks {
    /** The Play edition: no Software update. */
    val play: Boolean

    /** Looks for a newer Prism TV (GitHub edition); the answer comes back through [AppGraph.offer]. */
    fun checkForUpdate(): Boolean

    /** Installs the update just offered. */
    fun installUpdate()

    /** Leaves Prism TV (to the box's home). */
    fun leave()
}

/** A newer version, waiting for a yes. */
data class UpdateOffer(val versionName: String, val notes: String)

/**
 * Prism TV's parts, made once for the app's life: the settings, the look, and one small model per screen. Keys come
 * in through [onKey]; each screen's model decides what a key does. Nothing here draws.
 */
class AppGraph(
    val store: SettingsStore,
    val platform: Platform,
    minutesNow: () -> Int = { LocalTime.now().let { it.hour * 60 + it.minute } },
) {
    val looks = LooksModel(store, minutesNow)
    val motion = FocusMotion()

    var screen by mutableStateOf(Screen.HOME)
        private set

    /** A short line at the bottom of the screen (something not built yet, an update check's answer). */
    var notice by mutableStateOf<String?>(null)
        private set
    var noticeTick by mutableIntStateOf(0)
        private set

    /** A newer version found by Software update, waiting for OK (install) or Back (not now). */
    var offer by mutableStateOf<UpdateOffer?>(null)
        private set

    val settings = SettingsModel(
        store,
        runAction = ::runAction,
        close = { screen = Screen.HOME },
        hiddenActions = if (platform.play) setOf(AndroidCatalogue.SOFTWARE_UPDATE) else emptySet(),
    )

    val home = HomeModel(
        store,
        motion,
        openSettings = { openSettings() },
        // Back on the bar and OK on the right capsule: Prism TV's own Control Centre, over Home (Trung, 9 Dec 2026:
        // "it should open within the app", not the launcher's)
        back = { openControlCentre() },
        capsule = { openControlCentre() },
        say = ::show,
    )

    val samples = SamplesModel(close = { screen = Screen.HOME })

    val cc = ControlCentreModel(
        store,
        motion,
        ask = platform,
        say = ::show,
        close = { screen = Screen.HOME },
        openSettings = { openSettings() },
    )

    fun show(text: String) {
        notice = text
        noticeTick++
    }

    fun openSettings(tab: String? = null, steps: StepsKind? = null) {
        settings.openAt(tab, steps)
        screen = Screen.SETTINGS
    }

    fun goHome() {
        screen = Screen.HOME
    }

    fun openControlCentre() {
        cc.open()
        screen = Screen.CONTROL_CENTRE
    }

    fun openSamples(page: Int = 0) {
        samples.open(page)
        screen = Screen.SAMPLES
    }

    fun onKey(k: Nav): Boolean {
        offer?.let {
            when (k) {
                Nav.OK -> {
                    offer = null
                    show("Downloading Prism TV ${it.versionName}…")
                    platform.installUpdate()
                }
                Nav.BACK -> offer = null
                else -> Unit
            }
            return true
        }
        val used = when (screen) {
            Screen.HOME -> home.onKey(k)
            Screen.SETTINGS -> settings.onKey(k)
            Screen.SAMPLES -> samples.onKey(k)
            Screen.CONTROL_CENTRE -> cc.onKey(k)
        }
        // a setting may have changed: the look follows at once (a LookState equal to the last changes nothing)
        looks.changed()
        settings.notice?.let {
            show(it)
            settings.notice = null
        }
        return used
    }

    /** Settings' actions that reach outside Settings. */
    private fun runAction(name: String): Boolean = when (name) {
        "android_settings" -> platform.openAndroidSettings()
        AndroidCatalogue.SOFTWARE_UPDATE -> platform.checkForUpdate().also { if (it) show("Looking for a newer Prism TV…") }
        AndroidCatalogue.DESIGN_SAMPLES -> {
            openSamples()
            true
        }
        else -> false
    }

    /** Software update's answer. */
    fun updateFound(offer: UpdateOffer?, failed: String? = null, current: String = "") {
        when {
            failed != null -> show(failed)
            offer == null -> show("Prism TV is up to date ($current).")
            else -> this.offer = offer
        }
    }

    /** Every half minute: Automatic follows the sun at a quiet moment (Home showing, nothing open). */
    fun tick() {
        cc.tick()
        looks.tick(quiet = screen == Screen.HOME && offer == null && home.quiet)
    }
}
