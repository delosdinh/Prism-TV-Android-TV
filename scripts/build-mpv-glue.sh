#!/usr/bin/env bash
# Puts the second player (libmpv, scripts/build-mpv.sh) into the APK for each processor it was built for:
# player/src/main/jniLibs/<abi>/ gets libmpv.so, FFmpeg's full shared libraries (in place of the smaller ones
# scripts/build-ac3.sh made: the same FFmpeg, with more decoders) and Prism TV's glue libprismmpv.so (native/mpv).
# The Dolby encoder's and the sound decoders' glue are linked again against that FFmpeg.
# A processor without a libmpv build is left as scripts/build-ac3.sh made it (the app then plays with Media3 only).
# 32-bit x86 (the emulators CI takes its pictures on) goes to player/src/debug/jniLibs: debug builds only.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "no Android NDK found"; exit 1; }
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
API=30
MPV="${MPV_OUT:-${RUNNER_TEMP:-/tmp}/prism-mpv/out}"
OUT="$ROOT/player/src/main/jniLibs"
done_any=""
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
  M="$MPV/$abi"
  if [ ! -f "$M/lib/libmpv.so" ]; then echo "$abi: no libmpv build, left as it was"; continue; fi
  case "$abi" in
    arm64-v8a) CC="$TC/bin/aarch64-linux-android$API-clang" ;;
    armeabi-v7a) CC="$TC/bin/armv7a-linux-androideabi$API-clang" ;;
    x86_64) CC="$TC/bin/x86_64-linux-android$API-clang" ;;
    x86) CC="$TC/bin/i686-linux-android$API-clang" ;;
  esac
  DEST="$OUT"
  [ "$abi" = x86 ] && DEST="$ROOT/player/src/debug/jniLibs"
  G="${RUNNER_TEMP:-/tmp}/prism-mpv-glue-$abi"
  rm -rf "$G"; mkdir -p "$G" "$DEST/$abi"
  # everything links in a scratch folder first, so a failure leaves the APK's libraries as they were
  cp "$M"/lib/*.so "$G/"
  "$CC" -shared -fPIC -O2 -Wall -I"$M/include" "$ROOT/native/mpv/prism_mpv.c" -L"$G" -lmpv -lavcodec -llog \
    -Wl,-z,max-page-size=16384 -o "$G/libprismmpv.so.new"
  "$CC" -shared -fPIC -O2 -Wall -I"$M/include" "$ROOT/native/ac3/prism_ac3.c" -L"$G" -lavcodec -lavutil \
    -Wl,-z,max-page-size=16384 -o "$G/libprismac3.so.new"
  "$CC" -shared -fPIC -O2 -Wall -I"$M/include" "$ROOT/native/ffaudio/prism_ffaudio.c" -L"$G" -lavcodec \
    -lswresample -lavutil -llog -Wl,-z,max-page-size=16384 -o "$G/libprismff.so.new"
  for l in libprismmpv libprismac3 libprismff; do mv "$G/$l.so.new" "$G/$l.so"; done
  "$TC/bin/llvm-strip" --strip-unneeded "$G"/libprism*.so
  cp "$G"/*.so "$DEST/$abi/"
  echo "$abi:"
  for l in libprismmpv.so libmpv.so libprismac3.so libprismff.so; do
    echo "  $l: $("$TC/bin/llvm-readelf" -d "$DEST/$abi/$l" | grep NEEDED | sed 's/.*\[\(.*\)\]/\1/' | tr '\n' ' ')"
  done
  done_any=1
done
{ find "$OUT" "$ROOT/player/src/debug/jniLibs" -name '*.so' 2>/dev/null || true; } | sort | xargs ls -l
[ -n "$done_any" ] || { echo "no libmpv build for any processor"; exit 1; }
