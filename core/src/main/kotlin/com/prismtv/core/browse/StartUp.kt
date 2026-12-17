package com.prismtv.core.browse

/**
 * When the start-up screen lifts (the Kodi skin's: Home's first seconds stay behind it). The add-on's rule
 * (service_main.start_rows_done; his word, 0.96.0: "the whole purpose is to make sure the hubs are ready for use"):
 * Watch Now is ready when every one of its rows has its cards, or after [ALL_MS] when the first [SOME] have, or
 * after [MOST_MS] whatever happens. The app loads a hub's rows in one go, so "every row" is "the hub has loaded".
 *
 * The app's own addition: it stays at least [LEAST_MS], once round the travelling light's loop and a little more, so
 * the screen is seen and not a flash when the rows were kept from the last run (Kodi's own start takes longer).
 */
object StartUp {
    const val ALL_MS = 12_000L
    const val SOME = 2
    const val MOST_MS = 25_000L
    const val LEAST_MS = 3_000L

    /** How long the screen takes to fade away (and its mark to grow as it goes). */
    const val FADE_MS = 600

    /** The travelling light goes round in 4.8 s (96 pictures, 50 ms each); the background drifts over 9 s each way. */
    const val LIGHT_MS = 4_800
    const val DRIFT_MS = 9_000
    const val DRIFT = 1.08f

    /** The mark grows to this as the screen fades (the skin's 100 to 118 per cent over 600 ms). */
    const val MARK_GROW = 1.18f

    /**
     * Lift now? [allFilled]: every row of Watch Now has its cards (the hub has loaded); [firstFilled]: its first [SOME]
     * rows have; [waitedMs] since the screen came up.
     */
    fun done(allFilled: Boolean, firstFilled: Boolean, waitedMs: Long): Boolean =
        waitedMs >= MOST_MS || (waitedMs >= LEAST_MS && (allFilled || (waitedMs >= ALL_MS && firstFilled)))
}
