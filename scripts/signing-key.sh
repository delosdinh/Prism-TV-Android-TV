#!/usr/bin/env bash
# Finds Prism TV's permanent signing key for this CI run and hands it to Gradle (via $GITHUB_ENV).
#
# Android installs an update over Prism TV only when both are signed with the same key, so every build that is
# published uses one permanent key: the repository secrets PRISM_KEYSTORE_B64 and PRISM_KEYSTORE_PASSWORD
# (PKCS12, alias "prism"; docs/release-signing.md says how Trung puts them there). Without them the build goes on
# as a test build signed with a throwaway key, and nothing from it is published.
#
# A new key is never made here: a new key would mean every box has to uninstall and reinstall Prism TV.
# Env: RUNNER_TEMP, GITHUB_ENV, PRISM_KEYSTORE_B64 / PRISM_KEYSTORE_PASSWORD (optional).
set -euo pipefail

KEY_DIR="$RUNNER_TEMP/prism-key"
KS="$KEY_DIR/prism.p12"
mkdir -p "$KEY_DIR"
chmod 700 "$KEY_DIR"

if [ -z "${PRISM_KEYSTORE_B64:-}" ] || [ -z "${PRISM_KEYSTORE_PASSWORD:-}" ]; then
  echo "PRISM_SIGNED=false" >> "$GITHUB_ENV"
  echo "::warning title=Signing::No permanent signing key (the PRISM_KEYSTORE_B64 and PRISM_KEYSTORE_PASSWORD secrets aren't set): a test build only, signed with a throwaway key, and never published."
  exit 0
fi

# The launcher's certificate (public: anyone can read it from an APK). Prism TV is signed with the same key, so a
# key that isn't this one was put in the secrets by mistake: nothing is signed or published with it.
EXPECTED_SHA256="5dd96cd5903db218a6473a973a59a6fb47650ba876bd9216c0c2d087217512be"

echo "::add-mask::$PRISM_KEYSTORE_PASSWORD"
echo "$PRISM_KEYSTORE_B64" | base64 -d > "$KS"
keytool -list -storetype PKCS12 -keystore "$KS" -storepass "$PRISM_KEYSTORE_PASSWORD" -alias prism >/dev/null
SHA="$(keytool -list -v -storetype PKCS12 -keystore "$KS" -storepass "$PRISM_KEYSTORE_PASSWORD" -alias prism | sed -n 's/^.*SHA256: *//p' | head -1)"
GOT="$(echo "$SHA" | tr -d ':' | tr 'A-F' 'a-f')"
if [ "$GOT" != "$EXPECTED_SHA256" ]; then
  rm -f "$KS"
  echo "PRISM_SIGNED=false" >> "$GITHUB_ENV"
  echo "::error title=Signing::The key in the secrets isn't Prism TV's permanent key (the launcher's): certificate SHA-256 $SHA. A test build only, never published."
  exit 0
fi
{
  echo "PRISM_KEYSTORE=$KS"
  echo "PRISM_KEYSTORE_PASSWORD=$PRISM_KEYSTORE_PASSWORD"
  echo "PRISM_KEY_ALIAS=prism"
  echo "PRISM_SIGNED=true"
  echo "PRISM_SIGNER_SHA256=$SHA"
} >> "$GITHUB_ENV"
echo "::notice title=Signing::Permanent Prism TV key from the repository secrets, certificate SHA-256 $SHA"
