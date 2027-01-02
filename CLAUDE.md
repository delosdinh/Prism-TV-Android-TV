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
- One design language for the app, the launcher and the Kodi skin: the launcher's design language (palettes, focus,
  rows) with the Kodi skin's layouts, and Trung's answer of 9 Dec 2026 to the list of 15 differences (his two
  documents, one for the launcher and one for the Kodi skin, carry it to those projects). A new difference: show him
  A (launcher) beside B (skin) and let him choose; until then, the skin's.
- Every difference the app can draw either way is a `DesignChoice` (`core/.../looks/DesignChoices.kt`; Settings ›
  System › Design choices, A = launcher, B = skin), its default his answer. CI pictures both sides over the debug
  build's test picture (`choice-*-launcher.png` / `-skin.png`; `scripts/make-test-backdrop.py`).
- His answer (9 Dec 2026). For the glass and the rows his rule: "Which ever is closest to actual tvOS 27, you pick
  or do one better" (Claude picked, and told him): 1 Liquid tint: since 27 Dec 2026 the Kodi skin's (his card "Match Kodi: three steps": each Liquid step halfway
  between the skin's older tint and the launcher's veil, and a third step, Thin Liquid Glass, between Clear and Liquid;
  was A, the launcher's light veil); 2 inside Liquid:
  Clear and Thin Liquid Glass always sharp, Liquid Glass blurred (Apple's clear and regular glass); 3 the launcher's deep lens;
  4 the launcher's Liquid rim; 5 since 31 Dec 2026 the launcher's frost for Frosted and Clear Frosted in every colour
  mode (his "looks better on the launcher app, especially in clear. Can we replicate that?": its tint, 34 dp blur with
  no colour lift; pop-ups and side panels keep the skin's denser frost; was the skin's); since Kodi 0.99.155 one shade,
  the launcher bar's 55 %, on the bar and every control, and Light's Clear Frosted a see-through grey 8E8E96 at 40 % with
  white words (his pick there; Settings-type pages keep dark words), a dark layer under it over very bright pictures; 6 the launcher's frosted rim
  (his card; a 1 dp edge, no sheen, as the launcher draws its frost); 7 Opaque fully solid
  (A); 8 the skin's small green switch; 9 the skin's lighter rows; 10 the skin's Settings background, Blurred to
  start ("B medium by default"; 13 Dec 2026 he asked for the launcher's look behind it: `SETTINGS_BACKDROP` A, the
  whole Home screen frosted at the launcher's radius); 11 the skin's five text sizes; 12 the skin's names; 13 the launcher's slider pages;
  14 the launcher's Settings layout (a list of sections, each its own page); 15 new installs start on Liquid Glass.
  Light's smoky glass over a film stays the skin's whatever the tint (white words must read).
- Apple's blue (`AppleBlue`): 0088FF in Light, 0091FF in Balanced and Dark, the 26 releases' system blue that tvOS 27
  kept (his word, 9 Dec 2026: "whichever is closest to tvOS 27 or iOS 27"); the launcher and the Kodi skin follow.
- Port the Liquid and Frosted glass values exactly; never retune them without his yes.
- Skin geometry: 1080p px / 2 = dp; Kodi font px / 2 = sp.

## Licences
Media3 (Apache 2.0), libdovi (MIT), libass (ISC) are fine; FFmpeg / libmpv in LGPL builds only. GPL players and
tools (Nuvio, Kodi): what their playback code shows may be used freely (settings, sizes, thresholds, the order of
steps, which Android and Media3 calls they make, workarounds; a standard API call may come out the same), his word of
24 Dec 2026; never lift their own distinctive code (whole classes or files): if a fix needs that, ask him first.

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
- Never leave a loop early inside a composable (`return@forEach`, `continue`) once something was drawn in it: two such
  ways out in one loop closed the app in Compose itself (the lyrics page, 2 Jan 2027). Choose the lines first, then plain
  `if` / `else` in `key(i)`. Pages drawn for real on this computer (Linux, needs Google's Maven):
  `gradle -p tools/composecheck :test -Prender` (`tools/composecheck/render`).
- One model per screen (`AppGraph`), not one giant ViewModel. Keys go `MainActivity.dispatchKeyEvent` →
  `AppGraph.onKey` → the screen's model; no Android focus system.
