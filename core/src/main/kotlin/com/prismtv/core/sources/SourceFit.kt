package com.prismtv.core.sources

/**
 * Settings › Sources › Fit sources to my connection (Trung, 23 Dec 2026: the check's speed test should "adapt its
 * recommend sources around it", with room to spare "as to not bottleneck"): in the recommended order, sources whose
 * average bit rate is over a share of the connection's speed go after those that fit, tagged TOO BIG. The speed is
 * the one Check this TV and box measured last on a neutral server (Cloudflare's), so a slow source or debrid server
 * doesn't lower it; or a speed chosen here.
 */
object SourceFit {
    const val ID = "source_fit"
    const val MEASURED = "measured"
    const val OFF = "off"

    /** The speed Check this TV and box measured last (Mbit/s, whole), kept for this; "" before any check. */
    const val SPEED = "net_speed"

    /**
     * The share of the speed a source's average may take: a film's bit rate runs well above its average in busy
     * scenes, and a home connection's speed comes and goes.
     */
    const val SHARE = 0.6

    val CHOICES = listOf(
        MEASURED to "As measured", "25" to "25 Mbit/s", "50" to "50 Mbit/s", "100" to "100 Mbit/s", "250" to "250 Mbit/s", OFF to "Off",
    )

    /** The most a source's average may be (Mbit/s) for [choice] and the [measured] speed; null: no limit. */
    fun limitMbit(choice: String, measured: String): Double? {
        val speed = when (choice) {
            OFF -> null
            MEASURED, "" -> measured.toDoubleOrNull()
            else -> choice.toDoubleOrNull()
        } ?: return null
        return if (speed > 0) speed * SHARE else null
    }

    /**
     * The running time a source's rate is worked out over: the title's, or when it isn't known a long one (an hour for
     * an episode, two and a half for a film), so a size is never taken for a higher rate than it is.
     */
    fun runtime(known: Int, episode: Boolean): Int = if (known > 0) known else if (episode) 60 else 150
}
