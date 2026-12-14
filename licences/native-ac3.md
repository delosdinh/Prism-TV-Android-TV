# Prism TV's Dolby encoder (native/ac3)

Settings › Playback › Surround AAC for soundbars makes plain surround sound Dolby Digital Plus or Dolby Digital. CI
builds three libraries for each processor (`scripts/build-ac3.sh`):

- `libavcodec.so` and `libavutil.so`: **FFmpeg** (https://ffmpeg.org), from Ubuntu's `ffmpeg` source package
  (6.1.1 on Ubuntu 24.04), configured with only its AC-3 and E-AC-3 encoders and without `--enable-gpl`, so under
  the **GNU Lesser General Public License 2.1 or later**: `FFmpeg-LGPL-2.1.txt`. They are shared libraries: anyone
  can build their own from the same source with the same script and put them in the APK in place of these.
- `libprismac3.so`: Prism TV's own glue (`native/ac3/prism_ac3.c`), linked to the two above.

FFmpeg's source is the Ubuntu package named in each build's log (`build/<branch>/ac3/ac3-log.txt` on the
`ci-results` branch); the exact configure line is in `scripts/build-ac3.sh`.
