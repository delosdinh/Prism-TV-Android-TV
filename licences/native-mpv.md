# Prism TV's second player (native/mpv)

Settings › Playback › Video player: when Media3 can't play a video, **mpv** tries it (or plays every video, if chosen).
CI builds it for each processor (`scripts/build-mpv.sh`, then `scripts/build-mpv-glue.sh` puts it in the APK). Every
part is under the LGPL or a more liberal licence; nothing GPL-only is built in.

The libraries in the APK:

- `libmpv.so`: **mpv** (https://mpv.io), built with `-Dgpl=false`, so under the **GNU Lesser General Public License
  2.1 or later** (`FFmpeg-LGPL-2.1.txt` is that licence's text). `-Dgpl=false` leaves out mpv's GPL-only files (X11,
  OSS, VDPAU, DVD, CD, DVB, JACK and caca outputs and inputs, none of which Android has); the build stops if mpv's own
  configuration says otherwise. Linked into it, as static libraries:
  - **libplacebo** (https://code.videolan.org/videolan/libplacebo), LGPL 2.1 or later (`FFmpeg-LGPL-2.1.txt`);
  - **libass** (https://github.com/libass/libass), ISC licence (`libass.md`);
  - **FreeType** (https://freetype.org), under the FreeType Licence (`FreeType-FTL.txt`). Portions of this software
    are copyright © 1996-2025 The FreeType Project (https://freetype.org). All rights reserved.
  - **HarfBuzz** (https://harfbuzz.github.io), "Old MIT" licence (`HarfBuzz-MIT.txt`);
  - **GNU FriBidi** (https://github.com/fribidi/fribidi), LGPL 2.1 or later (`FFmpeg-LGPL-2.1.txt`);
  - **fast_float** (https://github.com/fastfloat/fast_float), MIT licence (`fast_float-MIT.txt`);
  - **Mbed TLS** (https://www.trustedfirmware.org/projects/mbed-tls), Apache License 2.0 (`Apache-2.0.txt`), for
    https links;
  - the NDK's C++ library (LLVM libc++), Apache License 2.0 with LLVM exceptions (`Apache-2.0.txt`).
- `libavcodec.so`, `libavformat.so`, `libavfilter.so`, `libavutil.so`, `libswresample.so`, `libswscale.so`:
  **FFmpeg** (https://ffmpeg.org), configured without `--enable-gpl` and with `--enable-version3` (Mbed TLS is
  Apache 2.0), so under the **GNU Lesser General Public License 3 or later** (`LGPL-3.0.txt`, which builds on
  `GPL-3.0.txt`). With the second player in the build, these replace the smaller FFmpeg libraries of
  `native-ac3.md`, and the Dolby encoder's and the sound decoders' glue are linked against them.
- `libprismmpv.so`: Prism TV's own glue (`native/mpv/prism_mpv.c`), with its Kotlin side in
  `player/.../MpvNative.kt`, `player/.../MpvEngine.kt` and `core/.../play/MpvPlayer.kt`.

mpv, FFmpeg and their parts stay shared or are linked into one shared library that the app only reaches through
libmpv's public interface: anyone can build their own from the same sources with the same scripts and put them in the
APK in place of these, as the LGPL asks.

The sources are Ubuntu's source packages (`mpv`, `ffmpeg`, `libplacebo`, `libass`, `freetype`, `harfbuzz`,
`fribidi`, `fast-float`, `mbedtls`), fetched by `apt-get source` on the build machine; the versions each build used
are in `build/<branch>/mpv/versions.txt` on the `ci-results` branch, and every configure line is in
`scripts/build-mpv.sh`.
