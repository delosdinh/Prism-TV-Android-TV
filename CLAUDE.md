# Prism TV for Android TV: notes for Claude Code

This repository is PUBLIC. Read this first; the code is the truth.

## The owner
Trung. Not a coder, usually on his phone. Short replies, straight to the point, accurate: never guess, say plainly
what could not be checked. Plain words, sentence case, British spelling.

## Never in this repository (or the APK, logs or messages)
- Secrets: app ids, API keys, tokens, logins, signing keys, private addresses. TMDb, Trakt and other app ids come
  from `local.properties` or CI secrets. The signing key is only in the secrets `PRISM_KEYSTORE_B64` /
  `PRISM_KEYSTORE_PASSWORD` (docs/release-signing.md); never create a new key.
- The Watch Party relay address: never committed, never logged. From a local untracked property or the user's own
  entry in Settings.
- His private sound and font files (Apple's), and pictures whose origin is not recorded.
- The name of the add-on that inspired Prism TV, anywhere, in any form. `scripts/privacy-scan.py` (run by CI)
  checks by hash; run it before pushing: `python3 -I scripts/privacy-scan.py .`
- The handover document.

## Design
- The launcher's design language (palettes, focus, rows) with the Kodi skin's layouts. Where the launcher and
  the skin differ, Trung chooses from samples side by side (Settings › System › Design samples; CI pictures them).
  Until he chooses, the skin's version is used. His choices go in the project memory and here.
- Every difference the app can draw either way is a `DesignChoice` (`core/.../looks/DesignChoices.kt`; Settings ›
  System › Design choices, A = launcher, B = skin): the skin's side until he picks, unless noted there. CI pictures
  both sides over the debug build's test picture (`choice-*-launcher.png` / `-skin.png`; `scripts/make-test-backdrop.py`).
  His picks change the defaults there.
- Port the Liquid and Frosted glass values exactly; never retune them without his yes.
- His choices so far: Clear Frosted in Clear Glass follows the launcher: Frosted's dark frost at 70 % of its
  strength, 30343D at 28 % (the skin: white 15 %; his card "Follow the launcher", 9 Dec 2026).
  Clear Frosted and Frosted also take the launcher's frosted rim (1 dp white edge 16 % → 6 %, top sheen; his
  card "Use the launcher's rim", 9 Dec 2026). The Kodi skin keeps its own white frost and rims.
- Skin geometry: 1080p px / 2 = dp; Kodi font px / 2 = sp.

## Licences
Media3 (Apache 2.0), libdovi (MIT), libass (ISC) are fine; FFmpeg / libmpv in LGPL builds only. GPL players and
tools: ideas only, never their code.

## His boxes
NVIDIA Shield (Android 11) and the Ugoos AM9 Pro's Android side. Install, reboot or send keys only with his OK
each time, never while the TV is off, and check his remote is idle first. adb runs on his Windows PC (a Remote
Control session there); a cloud session cannot reach his network.

## Building
- Cloud sessions cannot reach Google's Maven: the Android modules build only on CI (GitHub Actions).
- Plain Kotlin (`:core`, `:party`): `gradle -p tools/jvmcheck test`.
- Shared Compose code compiles against Compose for Desktop: `gradle -p tools/composecheck compileKotlin test`
  (files named `*Android.kt` are Android-only and left out; `tools/composecheck/stubs` stands in).
- `gh api /actions/*` is blocked from cloud sessions: CI writes build logs, test reports and emulator pictures to
  the `ci-results` branch (`build/`, `checks/`, `screenshots/<branch>/api<N>/`).
- Debug builds take intent extras for pictures: `prism.action` (`home`, `settings`, `samples`), `prism.tab`,
  `prism.steps`, `prism.page`, `prism.set.<setting id>`, `prism.keys` (`MainActivity.handle`).
- One model per screen (`AppGraph`), not one giant ViewModel. Keys go `MainActivity.dispatchKeyEvent` →
  `AppGraph.onKey` → the screen's model; no Android focus system.
