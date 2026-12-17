# Interface sounds: Prism TV Originals

The interface sounds in `app/src/main/res/raw/ui_*.flac` are Prism TV's own sound set, the same one the Prism TV
launcher and the Prism TV Kodi skin use. They are procedurally synthesised (the launcher's
`tools/ui-sounds/generate_sounds.py`; the skin's `tools/gen_sounds.py`) and are licensed GPL-2.0-or-later (see
`COPYING`). They are stored as lossless FLAC, sample for sample the same audio as the generators' WAV files.

The two start-up pieces (`ui_startup.flac`, Orchestral, "First Light"; `ui_startup_crystal.flac`, Crystal) come
from the skin's sound set. First Light is an original arrangement played on recordings from Versilian Studios' VS
Chamber Orchestra 2 Community Edition, released under Creative Commons Zero 1.0 Universal: see `SAMPLE-CREDITS.md`
and `CC0-1.0.txt`.

| File | Heard when |
| --- | --- |
| ui_cursor | The focus moves in lists, menus, Settings, the Control Centre and the player's buttons |
| ui_focus_large | The focus moves across cards and the Spotlight |
| ui_focus_app | The focus moves along the bar and the side rails |
| ui_focus_key | The focus moves across keyboard keys |
| ui_click | OK |
| ui_back | Back |
| ui_open | A page, menu or keyboard opens |
| ui_toggle | A setting changes |
| ui_reveal_right / ui_hide_right | The Control Centre opens and closes |
| ui_key / ui_delete / ui_clear | A key typed, a letter deleted, the text cleared |
| ui_notify | A notice appears |
| ui_confirm / ui_error | Something went through, or failed |
| ui_startup / ui_startup_crystal | Prism TV opens fresh (Settings › Sounds › Start-up sound) |
