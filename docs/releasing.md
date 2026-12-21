# Releasing

Trung's choice (decision card, 20 Dec 2026): **stable, previews opt-in**. Friends' boxes get only versions that
were tried on a box first; his boxes can follow every build.

## Channels

| Release | Built from | Version name | Who follows it |
|---|---|---|---|
| `stable` | `main` | `VERSION` (for example `1.0.0`) | every box (Settings › System › Software update) |
| `v1.0.0`, `v1.0.1`, … | `main` | the same | nobody: each stable version's own APK, kept so it can be installed again |
| `preview` | every other branch (or those in `PREVIEW_BRANCHES`) | `1.0.0-preview.250` | boxes with Settings › System › **Preview builds** on |
| `test` | the branches in the workflow's `TEST_BRANCHES` | `1.0.0-preview.250` | nobody: installed by hand on a test box |

The version code is `1000 + the CI run number` on every branch, so a newer build always has a higher code.
With Preview builds on, a box takes whichever of stable and preview is newer. Turning it off never goes back to
an older version: the box waits until stable passes the version it has.

A stable build (its version has no `-preview`, and not a debug build) leaves the design rows out of Settings ›
System (Design samples, Design choices); previews and debug builds keep them.

The stable release carries no debug APK.

## Putting out a version

1. The work is on its branch, CI is clean (debug-crash.txt and release-smoke.txt on every emulator), and the
   build has been tried on the Shield and the AM9 Pro.
2. `WHATS-NEW.txt` says what's new for friends, one short plain line per change (Software update shows the first
   few). A pull request into `main`; Trung merges it.
3. CI on `main` builds `VERSION`, publishes it to `stable` and to its own `v<VERSION>` release.
4. Straight after, raise `VERSION` on the working branch (`1.0.0` → `1.0.1` for fixes, `1.1.0` for new things),
   so previews are named after the next version. CI refuses to publish a version name that is already out.

## Going back

Android does not install an older version over a newer one without uninstalling (which loses the box's data).
So a bad stable version is fixed by a newer one: revert on the branch, raise `VERSION`, merge, and every box is
offered it. The `v…` releases keep each version's APK for a fresh install.
