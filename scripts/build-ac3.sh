#!/usr/bin/env bash
# Builds Prism TV's FFmpeg parts for each processor the app runs on, into player/src/main/jniLibs:
# - native/ac3 (libprismac3.so) on FFmpeg's AC-3 and E-AC-3 encoders, for Settings › Playback › Surround AAC for
#   soundbars;
# - native/ffaudio (libprismff.so) on FFmpeg's sound decoders (Dolby Digital and Digital Plus, TrueHD, DTS and DTS-HD,
#   FLAC, ALAC, Opus, Vorbis) and its resampler, for the sound the box can neither decode nor send on as it is
#   (player/FfAudio.kt).
#
# FFmpeg comes from Ubuntu's ffmpeg source package (apt checks it against the archive's signed lists; the upstream
# tarball's own signature is in the package too). It is configured with nothing but those encoders and decoders and
# WITHOUT --enable-gpl, so it is LGPL 2.1, and built as shared libraries (libavcodec.so, libswresample.so,
# libavutil.so) that the glue links to. CI runs this after scripts/build-dovi.sh (which empties jniLibs first).
# Without the libraries both do nothing: surround sound goes out as plain sound, and sound the box can't play is
# left to Media3 as before.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "no Android NDK found"; exit 1; }
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
API=30
OUT="$ROOT/player/src/main/jniLibs"
WORK="${RUNNER_TEMP:-/tmp}/prism-ffmpeg"
# the sound decoders (mlp goes with truehd; dca is DTS and DTS-HD)
DECODERS=ac3,eac3,truehd,mlp,dca,flac,alac,opus,vorbis
echo "NDK: $NDK"

rm -rf "$WORK"
mkdir -p "$WORK"
cd "$WORK"
# the source lists of the runner's own Ubuntu (ffmpeg is in universe), whatever form its apt lists are in
CODENAME="$(. /etc/os-release && echo "$VERSION_CODENAME")"
{
  for pocket in "" -updates -security; do
    echo "deb-src http://archive.ubuntu.com/ubuntu ${CODENAME}${pocket} main universe"
  done
} | sudo tee /etc/apt/sources.list.d/prism-ffmpeg-src.list >/dev/null
sudo apt-get update -q >/dev/null
apt-get source -q ffmpeg
SRC="$(ls -d "$WORK"/ffmpeg-*/ | head -1)"
echo "FFmpeg source: $(basename "$SRC") ($(ls "$WORK"/ffmpeg_*.dsc))"
# parts that newer FFmpegs no longer have (postproc went in 8.0) are only switched off where they exist
OLDER=""
for part in postproc; do
  if "$SRC/configure" --help | grep -q -- "--disable-$part"; then OLDER="$OLDER --disable-$part"; fi
done

for abi in arm64-v8a armeabi-v7a x86_64; do
  case "$abi" in
    arm64-v8a) ARCH=aarch64; CPU=armv8-a; CC="$TC/bin/aarch64-linux-android$API-clang"; MORE="" ;;
    # 32-bit ARM: FFmpeg's ARM assembly left out (only old boxes run it)
    armeabi-v7a) ARCH=arm; CPU=armv7-a; CC="$TC/bin/armv7a-linux-androideabi$API-clang"; MORE="--disable-asm" ;;
    # the emulator CI pictures on: no NASM needed
    x86_64) ARCH=x86_64; CPU=x86-64; CC="$TC/bin/x86_64-linux-android$API-clang"; MORE="--disable-x86asm" ;;
  esac
  B="$WORK/build-$abi"
  P="$WORK/out-$abi"
  mkdir -p "$B" "$OUT/$abi"
  (
    cd "$B"
    "$SRC/configure" --prefix="$P" --target-os=android --arch="$ARCH" --cpu="$CPU" --enable-cross-compile \
      --cc="$CC" --cxx="$CC++" --ar="$TC/bin/llvm-ar" --nm="$TC/bin/llvm-nm" --ranlib="$TC/bin/llvm-ranlib" \
      --strip="$TC/bin/llvm-strip" --sysroot="$TC/sysroot" \
      --enable-pic --enable-shared --disable-static --disable-programs --disable-doc --disable-debug \
      --disable-everything --disable-avdevice --disable-avformat --disable-avfilter --disable-swscale \
      --disable-network --disable-autodetect $OLDER \
      --enable-encoder=ac3,eac3 --enable-decoder="$DECODERS" --extra-ldflags="-Wl,-z,max-page-size=16384" $MORE >configure-log.txt 2>&1 \
      || { tail -40 configure-log.txt; tail -60 ffbuild/config.log 2>/dev/null; exit 1; }
    grep -E "^License:" configure-log.txt
    grep -q "^License: LGPL" configure-log.txt || { echo "not an LGPL build"; exit 1; }
    make -j"$(nproc)" >make-log.txt 2>&1 || { tail -40 make-log.txt; exit 1; }
    make install >/dev/null
  )
  "$CC" -shared -fPIC -O2 -Wall -I"$P/include" "$ROOT/native/ac3/prism_ac3.c" -L"$P/lib" -lavcodec -lavutil \
    -Wl,-z,max-page-size=16384 -o "$OUT/$abi/libprismac3.so"
  "$CC" -shared -fPIC -O2 -Wall -I"$P/include" "$ROOT/native/ffaudio/prism_ffaudio.c" -L"$P/lib" -lavcodec \
    -lswresample -lavutil -llog -Wl,-z,max-page-size=16384 -o "$OUT/$abi/libprismff.so"
  cp "$P/lib/libavcodec.so" "$P/lib/libswresample.so" "$P/lib/libavutil.so" "$OUT/$abi/"
  "$TC/bin/llvm-strip" --strip-unneeded "$OUT/$abi/libprismac3.so" "$OUT/$abi/libprismff.so" \
    "$OUT/$abi/libavcodec.so" "$OUT/$abi/libswresample.so" "$OUT/$abi/libavutil.so"
  # Android finds a library by its own name only: no version numbers in what the glue asks for
  for lib in libprismac3.so libprismff.so libswresample.so; do
    echo "$abi $lib:"; "$TC/bin/llvm-readelf" -d "$OUT/$abi/$lib" | grep NEEDED
  done
done
find "$OUT" -name 'libav*.so' -o -name 'libsw*.so' -o -name 'libprism*.so' | xargs ls -l
