#!/usr/bin/env bash
# Builds Prism TV's lyrics translator (native/translate, Rust and a little C++) for each processor the app runs on, into
# player/src/main/jniLibs. CI runs it after scripts/build-dovi.sh (which empties that folder and installs cargo-ndk).
# Without the library the app shows lyrics with no translation.
set -euo pipefail
cd "$(dirname "$0")/.."
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "no Android NDK found"; exit 1; }
echo "NDK: $NDK"
bash scripts/fetch-fxtranslate.sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked --version 4.1.2
OUT="$PWD/player/src/main/jniLibs"
# 32-bit x86 is the emulators CI takes its pictures on: debug builds only
DEBUG="$PWD/player/src/debug/jniLibs"
cd native/translate
# half a build is none: a library that failed for one processor leaves none behind
trap 'rm -f "$OUT"/*/libprismtranslate.so "$DEBUG"/*/libprismtranslate.so' ERR
# the fast arithmetic must really be there on a TV box's processors, or a song takes ten times as long
ANDROID_NDK_HOME="$NDK" FXTRANSLATE_REQUIRE_SIMD=1 cargo ndk -t arm64-v8a -t armeabi-v7a -P 30 -o "$OUT" build --lib --release --locked
ANDROID_NDK_HOME="$NDK" cargo ndk -t x86_64 -P 30 -o "$OUT" build --lib --release --locked
ANDROID_NDK_HOME="$NDK" cargo ndk -t x86 -P 30 -o "$DEBUG" build --lib --release --locked
ls -l "$OUT"/*/libprismtranslate.so "$DEBUG"/*/libprismtranslate.so
