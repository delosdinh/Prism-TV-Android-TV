# ASS/SSA subtitles drawn by libass

Prism TV draws ASS and SSA subtitles (fonts, colours, places, karaoke) with libass, as Kodi does, through two
libraries from Maven Central (`io.github.peerless2012:ass-media` and `ass-kt` 0.6.0-rc01, MIT, by peerless2012:
https://github.com/peerless2012/libass-android). `player/.../AssOverlay.kt` is written after ass-media's canvas
overlay (MIT).

Their native library `libass.so` (with `libasskt.so` and the NDK's `libc++_shared.so`) holds:

- **libass** (ISC licence).
- **FreeType** (under the FreeType Licence, one of its two licences).
- **HarfBuzz** (MIT licence).
- **GNU FriBidi** 1.0.16 (LGPL 2.1: `FFmpeg-LGPL-2.1.txt` is the same licence's text). It sits inside `libass.so`, a
  shared library apart from Prism TV's own code, which can be replaced by one built from the libraries' sources.
- **Fontconfig** (its MIT-style licence), with **Expat** (MIT licence): libass finds the box's own fonts with them.
- **libunibreak** (zlib licence).

No GPL code is in them.
