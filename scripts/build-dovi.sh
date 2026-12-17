#!/usr/bin/env bash
# Builds Prism TV's Dolby Vision library (native/dovi: libdovi, Rust) for each processor the app runs on, into
# player/src/main/jniLibs. CI runs it before the APKs; GitHub's Ubuntu runners have Rust and Android's NDK. Without the
# library the app plays Dolby Vision profile 7 as before (its HDR10 picture on boxes without a decoder for it).
set -euo pipefail
cd "$(dirname "$0")/.."
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "no Android NDK found"; exit 1; }
echo "NDK: $NDK"
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked --version 4.1.2
OUT="$PWD/player/src/main/jniLibs"
rm -rf "$OUT"
(cd native/dovi && ANDROID_NDK_HOME="$NDK" cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -P 30 -o "$OUT" build --release --locked)
find "$OUT" -name '*.so' -exec ls -l {} \;
