#!/usr/bin/env bash
# Puts the translation engine's source (fxtranslate, MPL-2.0, from crates.io, its checksum pinned) into
# native/translate/fxtranslate and adds native/translate/neon.patch: its fast arithmetic for the processors TV boxes
# have (any 64-bit ARM, and 32-bit ARM with NEON; as published it needs a 2020s phone's i8mm and stops elsewhere).
set -euo pipefail
cd "$(dirname "$0")/../native/translate"
VERSION=0.5.1
SHA=6685923b31c98917c0033e92a0a8f37bda5a7dfb8b55a6bf75e43f9bca044da8
[ -f fxtranslate/.patched ] && [ "$(cat fxtranslate/.patched)" = "$VERSION $(sha256sum neon.patch | cut -d' ' -f1)" ] && exit 0
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -sSfL --retry 4 -o "$TMP/crate.tar.gz" "https://static.crates.io/crates/fxtranslate/fxtranslate-$VERSION.crate"
echo "$SHA  $TMP/crate.tar.gz" | sha256sum -c - >/dev/null
tar xzf "$TMP/crate.tar.gz" -C "$TMP"
patch -s -p1 -d "$TMP/fxtranslate-$VERSION" < neon.patch
rm -rf fxtranslate
mv "$TMP/fxtranslate-$VERSION" fxtranslate
echo "$VERSION $(sha256sum neon.patch | cut -d' ' -f1)" > fxtranslate/.patched
echo "fxtranslate $VERSION ready"
