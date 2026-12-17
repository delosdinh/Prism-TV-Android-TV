package com.prismtv.core.sound

/**
 * Prism TV's interface sounds (Prism TV Originals: the launcher's sound/UiSounds.kt cues and the skin's sound roles,
 * licences/sounds). [file] is the sound's name in the app's res/raw, [volume] the launcher's level for it, [kind]
 * the switch in Settings › Sounds › Sound selection that lets it be heard.
 */
enum class Cue(val file: String, val volume: Float, val kind: String) {
    /** The focus moves in lists, menus, Settings, the Control Centre, the player's buttons (the skin's focus_small). */
    FocusSmall("ui_cursor", 0.5f, Sounds.NAV),
    /** Cards and the Spotlight (focus_large). */
    FocusLarge("ui_focus_large", 0.55f, Sounds.NAV),
    /** The bar and the side rails (focus_app). */
    FocusApp("ui_focus_app", 0.55f, Sounds.NAV),
    /** Keyboard keys (focus_key). */
    FocusKey("ui_focus_key", 0.45f, Sounds.NAV),
    /** OK (push). */
    Click("ui_click", 0.6f, Sounds.SELECT),
    /** Back (pop). */
    Back("ui_back", 0.55f, Sounds.SELECT),
    /** A page, a menu or a keyboard opens (the launcher's Open). */
    Open("ui_open", 0.55f, Sounds.SELECT),
    /** A setting changes. */
    Toggle("ui_toggle", 0.6f, Sounds.SELECT),
    /** The Control Centre unfolds from the top right, and folds back. */
    RevealRight("ui_reveal_right", 0.55f, Sounds.SELECT),
    HideRight("ui_hide_right", 0.55f, Sounds.SELECT),
    /** A key typed, a letter deleted, the text cleared. */
    Key("ui_key", 0.5f, Sounds.KEYS),
    Delete("ui_delete", 0.6f, Sounds.KEYS),
    Clear("ui_clear", 0.6f, Sounds.KEYS),
    /** A notice appears. */
    Notify("ui_notify", 0.6f, Sounds.NOTIFY),
    /** Something went through, or failed. */
    Confirm("ui_confirm", 0.6f, Sounds.RESULT),
    Error("ui_error", 0.6f, Sounds.RESULT),
    ;

    val isFocus: Boolean get() = this == FocusSmall || this == FocusLarge || this == FocusApp || this == FocusKey
}

/**
 * What Settings › Sounds allows (the add-on's sounds.py rules): Interface sounds off is silence; each kind has its
 * switch; with "Sounds by what is in focus" off every move is the small tick; the volume is 10 to 100 of each cue's
 * own level. Settings are read when a sound plays, so a change is heard at once.
 */
object Sounds {
    const val ON = "snd_on"
    const val VOLUME = "snd_volume"
    const val BY_FOCUS = "snd_focus"
    const val NAV = "snd_nav"
    const val SELECT = "snd_select"
    const val KEYS = "snd_keys"
    const val NOTIFY = "snd_notify"
    const val RESULT = "snd_result"

    /** The start-up piece: off, orchestral (the default) or crystal. */
    const val HELLO = "snd_hello"
    const val HELLO_ORCHESTRAL = "orchestral"
    const val HELLO_CRYSTAL = "crystal"

    /** Ticks closer together than this are one (an arrow held repeats fast: the launcher's 45 ms). */
    const val FOCUS_GAP_MS = 45L

    private fun on(read: (String) -> String?, id: String) = read(id) != "false"

    /** The cue to play for [cue] under the settings, or null for none. */
    fun pick(cue: Cue, read: (String) -> String?): Cue? {
        if (!on(read, ON) || !on(read, cue.kind)) return null
        if (cue.isFocus && cue != Cue.FocusSmall && !on(read, BY_FOCUS)) return Cue.FocusSmall
        return cue
    }

    /** How loud [cue] plays (0..1). */
    fun volume(cue: Cue, read: (String) -> String?): Float = cue.volume * level(read)

    /** Settings' volume as 0.1..1. */
    fun level(read: (String) -> String?): Float = ((read(VOLUME)?.toIntOrNull() ?: 100).coerceIn(10, 100)) / 100f

    /** The start-up piece's file under the settings, or null for none. */
    fun hello(read: (String) -> String?): String? {
        if (!on(read, ON)) return null
        return when (read(HELLO) ?: HELLO_ORCHESTRAL) {
            HELLO_CRYSTAL -> "ui_startup_crystal"
            HELLO_ORCHESTRAL -> "ui_startup"
            else -> null
        }
    }
}
