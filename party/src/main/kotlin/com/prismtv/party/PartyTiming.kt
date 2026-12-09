package com.prismtv.party

/**
 * The Watch Party's timing, matched to the Kodi add-on's prismtv/party_core.py so both apps behave alike in one room
 * (relay/PROTOCOL.md, version 1). The client itself comes in build step 6.
 */
object PartyTiming {
    const val PROTOCOL_VERSION = 1

    /** The long poll: wait this long on the relay, give up on the answer after [POLL_TIMEOUT_S]. */
    const val POLL_WAIT_S = 20
    const val POLL_TIMEOUT_S = 32

    /** Correct only when more than this far off while watching. */
    const val DRIFT_S = 2.0

    /** Right after someone's pause, resume or jump. */
    const val EVENT_DRIFT_S = 0.75

    /** Treat the player's reports as the room's doing for this long after a correction. */
    const val GUARD_S = 2.5

    /** At least this long between corrections. */
    const val SEEK_GAP_S = 5.0

    /** Aim up to this far ahead for a stream that is slow to restart. */
    const val MAX_LEAD_S = 8.0

    /** The host's tick, and the settle ticks after any start, resume or jump. */
    const val TICK_S = 30
    val SETTLE_S = listOf(4, 10)

    /** Room codes: six letters from this alphabet; small letters, spaces and dashes are forgiven. */
    const val CODE_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    const val CODE_LENGTH = 6
    const val MAX_MEMBERS = 12

    /** A room code as typed, or null when it cannot be one. */
    fun code(typed: String): String? {
        val c = typed.uppercase().filter { it != ' ' && it != '-' }
        return c.takeIf { it.length == CODE_LENGTH && it.all { ch -> ch in CODE_LETTERS } }
    }
}
