package com.prismtv.tv.looks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.core.looks.Appearance
import com.prismtv.core.looks.AutoLook
import com.prismtv.core.looks.LookState
import com.prismtv.core.looks.SystemColour
import com.prismtv.core.looks.fixed
import com.prismtv.core.settings.SettingsStore
import java.time.LocalTime

/**
 * The look in use, from the settings. A change made by hand shows at once; Automatic's change at sunrise or sunset
 * waits for a quiet moment ([tick]), so it never takes a page, a pop-up or a film away.
 */
class LooksModel(
    private val store: SettingsStore,
    private val minutesNow: () -> Int = { LocalTime.now().let { it.hour * 60 + it.minute } },
) {
    /** Sunrise and sunset in minutes after midnight, when the weather has told them (7 am and 7 pm without). */
    var sunrise: Int? = null
    var sunset: Int? = null

    /** What Automatic shows now. */
    private var autoShown: Appearance = AutoLook.look(minutesNow())
    private var system: SystemColour = SystemColour.of(store[SystemColour.ID])

    var look: LookState by mutableStateOf(build())
        private set

    private fun build(): LookState = LookState.of(store.reader()) { s -> s.fixed() ?: autoShown }

    /** A setting changed (by hand, in Settings): apply it now. Choosing Automatic reads the clock at once. */
    fun changed() {
        val now = SystemColour.of(store[SystemColour.ID])
        if (now != system && now == SystemColour.AUTOMATIC) autoShown = AutoLook.look(minutesNow(), sunrise, sunset)
        system = now
        look = build()
    }

    /** The clock's tick (every half minute): Automatic follows the sun, but only when [quiet]. */
    fun tick(quiet: Boolean) {
        if (system != SystemColour.AUTOMATIC) return
        val want = AutoLook.look(minutesNow(), sunrise, sunset)
        if (want != autoShown && quiet) {
            autoShown = want
            look = build()
        }
    }
}
