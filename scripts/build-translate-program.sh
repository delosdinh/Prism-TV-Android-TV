#!/usr/bin/env bash
# Builds prism-translate, the lyrics translator (native/translate) as a program of its own, for Prism TV's Kodi add-on:
# one file each for 64-bit ARM (CoreELEC boxes) and 64-bit x86 (a PC), with everything in it (musl, static), so it runs
# on any Linux. Usage: build-translate-program.sh OUT. Needs Rust and g++-aarch64-linux-gnu.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p "$1"
OUT="$(cd "$1" && pwd)"
bash scripts/fetch-fxtranslate.sh
cd native/translate
rustup target add aarch64-unknown-linux-musl x86_64-unknown-linux-musl
export CXX_aarch64_unknown_linux_musl=aarch64-linux-gnu-g++ AR_aarch64_unknown_linux_musl=aarch64-linux-gnu-ar
export CARGO_TARGET_AARCH64_UNKNOWN_LINUX_MUSL_LINKER=rust-lld
T="${CARGO_TARGET_DIR:-$PWD/target}"
FXTRANSLATE_REQUIRE_SIMD=1 cargo build --release --locked --bin prism-translate --target aarch64-unknown-linux-musl
cargo build --release --locked --bin prism-translate --target x86_64-unknown-linux-musl
for a in aarch64 x86_64; do
  cp "$T/$a-unknown-linux-musl/release/prism-translate" "$OUT/prism-translate-$a"
  if readelf -d "$OUT/prism-translate-$a" 2>/dev/null | grep NEEDED; then echo "prism-translate-$a isn't one file"; exit 1; fi
done
(cd "$OUT" && sha256sum prism-translate-aarch64 prism-translate-x86_64 | tee SHA256SUMS)
