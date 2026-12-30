# Prism TV for Android TV

Prism TV as an Android TV app: the Kodi skin and add-on's design and features, on Android, with the launcher's
design language. A private build for Trung and his friends; a Play edition later.

Build step 1 (this): the project, the design system, Home's bar and Spotlight (made-up titles), Settings with
System colour (with Automatic), Material design, Material colour, Menu colour, Settings background and Text size,
glass with a live blur on Android 12 and later and blurred stills on Android 11 (the Shield), and the design
samples (where the launcher and the Kodi skin differ).

- `app/` the app (screens, keys, Software update); `design/` the design system (palettes, glass, rows,
  switches, slider); `core/` settings and looks (plain Kotlin); `party/` Watch Party (plain Kotlin);
  `player/`, `probe/` later steps.
- Install: docs/release-signing.md ("Installing and updating"). Editions: docs/editions.md.
- Rules for anyone working here: CLAUDE.md.

Licences: Inter (SIL Open Font License, `licences/Inter-OFL.txt`); Material Symbols (Apache 2.0, through
Compose's material-icons-extended); Media3 and the parts adapted from it (Apache 2.0, `licences/Apache-2.0.txt`);
FFmpeg (LGPL 2.1, `licences/native-ac3.md`; LGPL 3 when the second player is in the build); libdovi and hdr10plus
(MIT, `licences/native-dovi.md`); libass and the libraries it is built with (`licences/libass.md`); mpv, the second
player, and the libraries it is built with (LGPL and more liberal, `licences/native-mpv.md`); the lyrics translator's
engine and Firefox's translation models (MPL 2.0, `licences/native-translate.md`).
