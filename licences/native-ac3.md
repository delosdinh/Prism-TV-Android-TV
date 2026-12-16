# Prism TV's FFmpeg parts (native/ac3, native/ffaudio)

Two things in the app use FFmpeg:

- Settings › Playback › Surround AAC for soundbars makes plain surround sound Dolby Digital Plus or Dolby Digital
  (FFmpeg's AC-3 and E-AC-3 encoders).
- Sound the box can neither decode nor send on as it is (TrueHD and DTS on most boxes, Dolby on a box without Dolby's
  decoders) is decoded by the app, as Kodi does (FFmpeg's AC-3, E-AC-3, TrueHD/MLP, DTS, FLAC, ALAC, Opus and Vorbis
  decoders, and its resampler).

CI builds these libraries for each processor (`scripts/build-ac3.sh`):

- `libavcodec.so`, `libswresample.so` and `libavutil.so`: **FFmpeg** (https://ffmpeg.org), from Ubuntu's `ffmpeg`
  source package (the version is named in each build's log), configured with only the encoders and decoders above and
  without `--enable-gpl`, so under the **GNU Lesser General Public License 2.1 or later**: `FFmpeg-LGPL-2.1.txt`.
  They are shared libraries: anyone can build their own from the same source with the same script and put them in
  the APK in place of these.
- `libprismac3.so`: Prism TV's own glue for the encoders (`native/ac3/prism_ac3.c`).
- `libprismff.so`: the glue for the decoders (`native/ffaudio/prism_ffaudio.c`), with its Kotlin side in
  `player/.../FfAudio.kt` and `core/.../play/SoundDecoding.kt`. These are adapted from Media3's `decoder_ffmpeg`
  module (Copyright (C) 2016 The Android Open Source Project), **Apache License 2.0**
  (`Apache-2.0.txt`); each file says so and what was changed.

When the second player is in the build (`native-mpv.md`), its fuller FFmpeg libraries (the same source, more
decoders, LGPL 3 or later because of Mbed TLS: `LGPL-3.0.txt`) take these libraries' place, and both glue libraries are
linked against them (`scripts/build-mpv-glue.sh`).

FFmpeg's source is the Ubuntu package named in each build's log (`build/<branch>/ac3/ac3-log.txt` on the
`ci-results` branch); the exact configure line is in `scripts/build-ac3.sh`.
