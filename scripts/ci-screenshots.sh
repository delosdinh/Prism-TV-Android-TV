#!/usr/bin/env bash
# Drives Prism TV on an Android TV emulator and takes its pictures: Home, Settings, every slider page in Light,
# Balanced and Dark, the five Material design steps and five Material colours on Home, every design sample, and
# every design choice drawn both ways (choice-*-launcher / -skin).
# Uses the debug build's intent extras (MainActivity.handle: prism.action, prism.tab, prism.steps, prism.page,
# prism.set.<setting>, prism.keys). Then a smoke test of the release build and its cold start.
# Usage: ci-screenshots.sh <debug.apk> <out dir> [release.apk]
set -uo pipefail
APK="${1:-app/build/outputs/apk/github/debug/app-github-debug.apk}"
OUT="${2:-shots}"
RELEASE_APK="${3:-}"
PKG=com.prismtv.tv
ACT="$PKG/.MainActivity"
mkdir -p "$OUT"

adb wait-for-device
for _ in $(seq 1 150); do
  [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break
  sleep 2
done
sleep 8
{
  echo "sdk: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "abi: $(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  echo "device: $(adb shell getprop ro.product.model | tr -d '\r')"
  adb shell wm size
  adb shell wm density
} > "$OUT/device.txt" 2>&1
cat "$OUT/device.txt"

adb install -r -g "$APK" || { echo "install failed"; exit 1; }
adb logcat -c || true
# Warnings and worse from the whole run (a made-up emulator: nothing private), kept if the emulator goes away.
adb logcat -v time '*:W' > "$OUT/logcat-warnings.txt" 2>&1 &
LOGCAT_PID=$!
# The debug build's StrictMode lines (main thread on the disk or the network, streams left open), the whole run.
adb logcat -v time -s StrictMode:V > "$OUT/strictmode.txt" 2>&1 &
STRICT_PID=$!

# The emulator can stop answering (API 34 did, after two pictures): then say where, keep what was seen, and stop
# instead of waiting on a dead emulator until the job's time runs out.
lost() {
  echo "emulator stopped answering at: $1" | tee "$OUT/emulator-lost.txt"
  kill "$LOGCAT_PID" 2>/dev/null
  exit 1
}
alive() {
  [ "$(timeout 15 adb get-state 2>/dev/null | tr -d '\r')" = "device" ] && timeout 15 adb shell true >/dev/null 2>&1
}
# start <extras...>: a fresh Prism TV (settings cleared), then the extras
fresh() {
  timeout 60 adb shell pm clear "$PKG" >/dev/null 2>&1
  timeout 90 adb shell am start -W -n "$ACT" "$@" >/dev/null 2>&1
  sleep 4
}
# again <extras...>: the running Prism TV, given more extras
again() {
  timeout 90 adb shell am start -W -n "$ACT" "$@" >/dev/null 2>&1
  sleep 2.5
}
shot() {
  timeout 60 adb exec-out screencap -p > "$OUT/$1.png"
  if [ ! -s "$OUT/$1.png" ]; then
    rm -f "$OUT/$1.png"
    alive || lost "$1"
    echo "$1: no picture"
    return
  fi
  echo "$1"
}

# API 34: the emulator went away twice when Prism TV went from Home to Settings. Narrow it down, each step checked
# before the next: an idle emulator after start-up, Settings with no glass, Settings opened directly, then Home to
# Settings (the step that failed). emulator-lost.txt names the first that fails.
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]; then
  sleep 90
  alive || lost "probe 0: idle, 90 s after start-up"
  fresh --es prism.set.control_style solid --es prism.action settings --es prism.tab Appearance
  sleep 3; alive || lost "probe 1: Settings with Opaque controls (no glass)"
  shot "probe-1-settings-solid"
  fresh --es prism.action settings --es prism.tab Appearance
  sleep 3; alive || lost "probe 2: Settings opened directly (glass)"
  shot "probe-2-settings-direct"
  fresh --es prism.action home
  sleep 3; again --es prism.action settings --es prism.tab Appearance
  sleep 3; alive || lost "probe 3: Home, then Settings (glass)"
  shot "probe-3-home-then-settings"
fi

for look in light:light middle:balanced dark:dark; do
  val="${look%%:*}"
  name="${look##*:}"
  # Home with the made-up titles (CI has no TMDb key): the bar, the Spotlight's buttons, then the rows
  fresh --es prism.set.appearance "$val" --es prism.sample on --es prism.action home
  shot "home-bar-$name"
  again --es prism.keys down
  shot "home-spotlight-$name"
  again --es prism.keys down,right,right
  sleep 1.5
  shot "home-rows-$name"
  # Settings opens on the list of its sections (the launcher's way); a section's page opens on its first row
  again --es prism.action settings --es prism.tab root
  shot "settings-sections-$name"
  again --es prism.action settings --es prism.tab Appearance --es prism.keys down
  shot "settings-rows-$name"
  for kind in colour material matcolour backdrop menucolour textsize homeview; do
    again --es prism.action settings --es prism.tab Appearance --es prism.steps "$kind"
    shot "steps-$kind-$name"
  done
  # Home layout's page on Peek, then on More rows (Right moves the knob; the next step starts afresh)
  again --es prism.action settings --es prism.tab Appearance --es prism.steps homeview --es prism.keys right
  shot "steps-homeview-peek-$name"
  again --es prism.action settings --es prism.tab Appearance --es prism.steps homeview --es prism.keys right,right
  shot "steps-homeview-more-$name"
  fresh --es prism.set.appearance "$val" --es prism.set.settings_bg medium --es prism.action settings --es prism.tab Appearance
  shot "settings-blurred-$name"
  again --es prism.action settings --es prism.tab System
  shot "settings-system-$name"
  # the end of a long tab (Up on the first row goes round to the last): rows past the first screenful must draw
  fresh --es prism.set.appearance "$val" --es prism.action settings --es prism.tab Playback --es prism.keys up
  shot "settings-end-$name"
done

# Settings › Playback's own player rows (Nuvio's set), as the emulator's box and TV allow them: This TV and box
# (13 rows down), then the Buffer group (17: a section opens on its first row)
downs() { printf 'down%.0s,' $(seq 1 "$1") | sed 's/,$//'; }
fresh --es prism.set.appearance middle --es prism.action settings --es prism.tab Playback --es prism.keys "$(downs 13)"
shot "settings-playback-player"
again --es prism.action settings --es prism.tab Playback --es prism.keys "$(downs 17)"
shot "settings-playback-buffer"

# Channels Watched Lately (pick E17; made-up channels with what is on them, no pictures): Watch Now's sixth row, in
# the made-up rows (without them Home has no rows to go down to)
fresh --es prism.sample on --es prism.action home
sleep 1.5
again --es prism.keys down,down,down,down,down,down,down
sleep 1.5
shot "home-live-recent"

# The Control Centre over Home (Back on the bar opens it): Power in focus, then a circle, in the three looks
for look in light:light middle:balanced dark:dark; do
  fresh --es prism.set.appearance "${look%%:*}" --es prism.action home --es prism.keys back
  shot "cc-${look##*:}"
done
again --es prism.keys down,down,right
shot "cc-circle-dark"
# the weather's card (made-up weather) in focus under the circles, then its choices (OK)
fresh --es prism.sample on --es prism.action home --es prism.keys back
again --es prism.keys down,down,down
sleep 0.6
shot "cc-weather"
again --es prism.keys ok
sleep 0.8
shot "cc-weather-menu"
# the notifications under Watch Party (made up): the first in focus, its Clear box (Left), then Clear All (Up)
fresh --es prism.sample on --es prism.action home --es prism.keys back
again --es prism.keys down,down,down,down,down
sleep 0.8
shot "cc-notes"
again --es prism.keys left
sleep 0.6
shot "cc-notes-clear"
again --es prism.keys right,up
sleep 0.6
shot "cc-notes-clear-all"
# the Spotlight's second title has a long made-up synopsis: cut to "… MORE", Up gives it the focus, OK shows all of it
fresh --es prism.action home --es prism.keys down,right,right
sleep 1.5
again --es prism.keys up
sleep 0.6
shot "home-spotlight-more"
again --es prism.keys ok
sleep 0.6
shot "home-spotlight-fulltext"
# View All at a row's end (Movies › Trending Movies: twelve made-up titles, then the round button), then its page
fresh --es prism.sample on --es prism.action home --es prism.keys right
sleep 2
again --es prism.keys down,down,down,down
again --es prism.keys right,right,right,right,right,right,right,right,right,right,right,right
sleep 1.5
shot "home-view-all"
again --es prism.keys ok
sleep 2
shot "folder-view-all"
# the Sleep Timer's list of times (OK on it while it is off)
fresh --es prism.action home --es prism.keys back
again --es prism.keys right,down,down,ok
sleep 0.8
shot "cc-sleep-menu"
# the network panel (the launcher's, Trung's pick A6 of 1 Jan 2027) out of the Network pill, with made-up values: Wi-Fi
# with a result in Dark, a test running over Ethernet in Light, a weak 2.4 GHz network (its hint) with Network Settings
# in focus, and no network, in Balanced
fresh --es prism.set.appearance dark --es prism.action home --es prism.keys back
again --es prism.action cc --es prism.net wifi
sleep 1
shot "cc-network-wifi-dark"
fresh --es prism.set.appearance light --es prism.action home --es prism.keys back
again --es prism.action cc --es prism.net testing
sleep 1
shot "cc-network-testing-light"
fresh --es prism.set.appearance middle --es prism.action home --es prism.keys back
again --es prism.action cc --es prism.net weak --es prism.keys right
sleep 1
shot "cc-network-weak-balanced"
again --es prism.action cc --es prism.net offline
sleep 1
shot "cc-network-offline-balanced"
# Settings › System › Help and diagnostics: Diagnostics' answer (no keys on CI), then Share the log's code
fresh --es prism.action diagnostics
sleep 6
shot "help-diagnostics"
fresh --es prism.action share_log
sleep 2
shot "help-share-log"
# the welcome (no TMDb key at a start): the phone app's setup code, then Type a key's list
fresh --es prism.action welcome
sleep 2
shot "welcome"
again --es prism.keys down,ok
sleep 0.8
shot "welcome-type-key"
# Done with a (made-up) key in and no watch history source: the question, as the design page's action sheet
fresh --es prism.set.tmdb_api_key made-up --es prism.action welcome
sleep 2
again --es prism.keys ok
sleep 0.8
shot "welcome-sheet"
# the Weather page (made-up weather): the sky, the 7-day card and the tiles; Highlights in focus; Today by the hour
fresh --es prism.sample on --es prism.action weather
sleep 1.5
shot "weather-page"
again --es prism.keys up
sleep 0.6
shot "weather-highlights"
again --es prism.keys right,ok
sleep 0.8
shot "weather-hours"
# The Accounts page (Settings › Accounts), TMDb's card menu and the keyboard, in each look
for look in light:light middle:balanced dark:dark; do
  fresh --es prism.set.appearance "${look%%:*}" --es prism.action accounts --es prism.keys down,right
  shot "accounts-${look##*:}"
done
again --es prism.keys ok
shot "accounts-menu-dark"
again --es prism.keys ok,right,ok,ok,ok
shot "keyboard-dark"
fresh --es prism.action accounts --es prism.keys down,right,ok,ok
again --es prism.keys ok,up,ok,down,down,left,left,left
shot "keyboard-balanced"
# Trakt's card: no app ID yet, so the page that walks through making one (its QR code); then the Sync page
fresh --es prism.action accounts --es prism.keys right,right,ok
shot "accounts-trakt-menu"
again --es prism.keys ok
sleep 0.5
shot "accounts-trakt-appid"
fresh --es prism.action accounts --es prism.keys up,ok
sleep 0.5
shot "accounts-sync"
again --es prism.keys ok
shot "accounts-sync-main"
# The start-up screen (debug builds: prism.action boot keeps it up): his background with the travelling light (a short
# looping film), his mark with the turning ribbon, the three dots; a second picture 2.4 s on, the light moved along
fresh --es prism.sample on --es prism.action boot
sleep 1
shot "startup"
sleep 2.4
shot "startup-later"
# A title's page (made-up titles): a film from the Spotlight's More Info, then a show, its seasons and its cast
fresh --es prism.sample on --es prism.action home
again --es prism.keys down,right,ok
sleep 1.5
shot "title-film"
again --es prism.keys back,back
again --es prism.keys down,right,right,ok
sleep 1.5
shot "title-show"
# its long made-up synopsis is cut to "… MORE": Up gives it the focus, OK shows all of it, OK and Down go back
again --es prism.keys up
sleep 0.6
shot "title-more"
again --es prism.keys ok
sleep 0.6
shot "title-fulltext"
again --es prism.keys ok,down
again --es prism.keys down,right
sleep 1.5
shot "title-seasons"
# the episodes: the skin's cards with the running time, number, name, plot and line; the focused one on its plate
again --es prism.keys down,right
sleep 1.5
shot "title-episodes"
# OK held on an episode: its menu (windows.card_menu), by the card
again --es prism.keys hold
sleep 0.6
shot "menu-episode"
# its first row, Full synopsis: the episode's whole plot in the Spotlight's MORE pop-up (windows._full_text)
again --es prism.keys ok
sleep 0.6
shot "title-episode-synopsis"
again --es prism.keys ok
again --es prism.keys up
sleep 1
# OK on a season: the side bar of every season with its episodes
again --es prism.keys ok
sleep 1
shot "title-season-menu"
# Right: the episodes, each with its picture, "Episode 3 · day" over its title (the add-on's 0.99.118)
again --es prism.keys right
sleep 1.2
shot "title-season-episodes"
again --es prism.keys back,back
# Information, then every trailer and extra of the title (29 Dec 2026), then the cast
again --es prism.keys down,down,down,right
sleep 1.2
shot "title-extras"
again --es prism.keys down
sleep 1
shot "title-cast"
# OK on the cast: the person's page (their films and shows)
again --es prism.keys ok
sleep 2
shot "person"
# Bar labels (Settings › Home): icons and text, then icons only (the skin's hub icons as rounded symbols)
fresh --es prism.sample on --es prism.set.nav_style both --es prism.action home
sleep 1
shot "home-bar-both"
fresh --es prism.sample on --es prism.set.nav_style icons --es prism.action home
sleep 1
shot "home-bar-icons"
# The card stage (the skin's pt.stage): OK on a card of Home's rows grows it into a large card with its neighbours
# peeking in; its words come in a moment later; Right slides to the next title; Down opens the full page
fresh --es prism.sample on --es prism.action home
again --es prism.keys down
again --es prism.keys down,right
# (sent without again's wait: the card is pictured before its words come in)
timeout 90 adb shell am start -W -n "$ACT" --es prism.keys ok >/dev/null 2>&1
sleep 0.8
shot "stage-card"
sleep 1.5
shot "stage-words"
again --es prism.keys right
sleep 1.5
shot "stage-next"
again --es prism.keys down
sleep 1
shot "stage-full"
# Back to the card, Back again: the card's picture shrinks back into its card on Home (520 ms: caught on the way, or
# Home just after)
again --es prism.keys back
timeout 90 adb shell am start -n "$ACT" --es prism.keys back >/dev/null 2>&1
sleep 0.15
shot "stage-shrink"
# The card stage in motion on API 30 (the Shield's Android 11; his video of 13 Dec 2026: the grow flashed, the slide
# looked like a cross-fade): a recording of OK (the grow), Right (the slide) and Back (the shrink), for its frames
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = "30" ]; then
  fresh --es prism.sample on --es prism.action home
  again --es prism.keys down
  again --es prism.keys down,right
  timeout 30 adb shell screenrecord --size 960x540 --bit-rate 2000000 --time-limit 9 /sdcard/stage.mp4 &
  REC=$!
  sleep 1
  timeout 30 adb shell am start -n "$ACT" --es prism.keys ok >/dev/null 2>&1
  sleep 2.5
  timeout 30 adb shell am start -n "$ACT" --es prism.keys right >/dev/null 2>&1
  sleep 2.5
  timeout 30 adb shell am start -n "$ACT" --es prism.keys back >/dev/null 2>&1
  wait "$REC"
  timeout 60 adb pull /sdcard/stage.mp4 "$OUT/stage-motion.mp4" >/dev/null 2>&1 && echo "stage-motion.mp4" || echo "stage-motion: no recording"
  # Home's cards in motion (his word of 14 Dec 2026: "the wobble or tilt is still not present"): Right, Right, Down,
  # Right on the rows, each a second and a bit apart, for the frames of the launcher's lean and grow
  fresh --es prism.sample on --es prism.action home
  again --es prism.keys down
  again --es prism.keys down
  timeout 30 adb shell screenrecord --size 1280x720 --bit-rate 6000000 --time-limit 8 /sdcard/focus.mp4 &
  REC=$!
  sleep 1
  for k in right right down right; do
    timeout 30 adb shell am start -n "$ACT" --es prism.keys "$k" >/dev/null 2>&1
    sleep 1.3
  done
  wait "$REC"
  timeout 60 adb pull /sdcard/focus.mp4 "$OUT/focus-motion.mp4" >/dev/null 2>&1 && echo "focus-motion.mp4" || echo "focus-motion: no recording"
  # Diagnostics' smoothness line after those presses (frames skipped as the focus moved, the screen's rate)
  again --es prism.action diagnostics
  sleep 2
  shot "focus-smoothness"
  # the same moves with the box's animations slowed ten times (Developer options' Animator duration scale, which
  # Compose follows): the lean peaks about 0.8 s after each press instead of 80 ms, so the recording's few frames a
  # second can show whether it is drawn at all
  timeout 30 adb shell settings put global animator_duration_scale 10 >/dev/null 2>&1
  fresh --es prism.sample on --es prism.action home
  again --es prism.keys down
  again --es prism.keys down
  sleep 4
  timeout 30 adb shell screenrecord --size 1280x720 --bit-rate 6000000 --time-limit 14 /sdcard/focus-slow.mp4 &
  REC=$!
  sleep 1
  for k in right down; do
    timeout 30 adb shell am start -n "$ACT" --es prism.keys "$k" >/dev/null 2>&1
    sleep 6
  done
  wait "$REC"
  timeout 30 adb shell settings put global animator_duration_scale 1 >/dev/null 2>&1
  timeout 60 adb pull /sdcard/focus-slow.mp4 "$OUT/focus-motion-slow.mp4" >/dev/null 2>&1 && echo "focus-motion-slow.mp4" || echo "focus-motion-slow: no recording"
fi
# OK held on a card of Home's rows: the card's menu (kodi_items.py's rows and symbols), by the card, in two looks
for look in dark:dark light:light; do
  # keys only once Home has its rows (sent with the start, they came before the rows and moved the bar)
  fresh --es prism.sample on --es prism.set.appearance "${look%%:*}" --es prism.action home
  again --es prism.keys down
  again --es prism.keys down,right
  sleep 1.5
  again --es prism.keys hold
  sleep 0.6
  shot "menu-card-${look##*:}"
done
# (the add-on's 0.99.121) the long-press menu and the show page's side bar on the Menu colour's own glass, in his look:
# Dark with Menu colour Clear (white words; over a bright picture the glass is dimmed further until they read)
fresh --es prism.sample on --es prism.set.appearance dark --es prism.set.menu_colour clear --es prism.action home
again --es prism.keys down
again --es prism.keys down,right
sleep 1.5
again --es prism.keys hold
sleep 0.6
shot "menu-card-clear"
# (Kodi 0.99.154) Clear Glass in Light: Dark's see-through grey with white words
fresh --es prism.sample on --es prism.set.appearance light --es prism.set.menu_colour clear --es prism.action home
again --es prism.keys down
again --es prism.keys down,right
sleep 1.5
again --es prism.keys hold
sleep 0.6
shot "menu-card-light-clear"
fresh --es prism.sample on --es prism.set.appearance dark --es prism.set.menu_colour clear --es prism.action home
again --es prism.keys down,right,right,ok
sleep 1.5
again --es prism.keys up
sleep 0.6
again --es prism.keys ok
sleep 0.6
again --es prism.keys ok,down
again --es prism.keys down,right
sleep 1.5
again --es prism.keys down,right
sleep 1.5
again --es prism.keys up
sleep 1
again --es prism.keys ok
sleep 1.5
shot "title-season-menu-clear"
again --es prism.keys right
sleep 1.2
shot "title-season-episodes-clear"
# Edit Home: Movies' rows in Dark and Light, a row picked up and moved, a row's options (OK held)
for look in dark:dark light:light; do
  fresh --es prism.set.appearance "${look%%:*}" --es prism.action edit_home --es prism.tab movies --es prism.keys down
  sleep 1
  shot "edit-home-${look##*:}"
done
again --es prism.keys ok,down
sleep 0.6
shot "edit-home-moving"
again --es prism.keys ok,hold
sleep 0.6
shot "edit-home-menu"
# Edit the Bar: the pages under "In the bar", "In the Prism menu" and "Off"; then the list's end (Off has none; the
# list goes round, so five more from Discover is the last of the eight)
fresh --es prism.set.appearance dark --es prism.action edit_bar --es prism.keys down,down
sleep 1
shot "edit-bar-dark"
again --es prism.keys down,down,down,down,down
sleep 1
shot "edit-bar-end"
# Add a Row (made-up add-ons and collection): the page on Built In with a row's preview, Your Add-ons' sources, one
# source's rows
fresh --es prism.sample on --es prism.action edit_home --es prism.tab watch --es prism.keys down,left,left,left,ok
sleep 1
shot "add-row"
again --es prism.keys back,right,right,down
sleep 1
shot "add-row-sources"
again --es prism.keys ok
sleep 1
shot "add-row-addon"
# Group catalogues into one row: two made-up catalogues ticked, named, moved to the top of Watch Now; then Home's
# row of catalogue tiles and a tile's page
again --es prism.keys down,ok
again --es prism.keys down,down,ok,down,ok
sleep 0.6
shot "add-row-group"
again --es prism.keys down,ok
sleep 1
again --es prism.done 1
again --es prism.keys back,back,back
again --es prism.keys ok,up,up,up,up,up,up,up,ok
again --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-group-row"
again --es prism.keys ok
sleep 2
shot "folder-catalogue"
# Make Your Own: the builder's fields (from filters) and the preview of the row they make
fresh --es prism.sample on --es prism.action edit_home --es prism.tab watch --es prism.keys down,left,left,left,ok
again --es prism.keys back,left,down
sleep 1
shot "make-row"
# the made-up collection added from the Collections tab and moved to the top of Watch Now; then Home's row of its
# folders and a folder's page
fresh --es prism.sample on --es prism.action edit_home --es prism.tab watch --es prism.keys down,left,left,left,ok
again --es prism.keys back,right,down
sleep 1
again --es prism.keys ok
again --es prism.keys back,back
again --es prism.keys ok,up,up,up,up,up,up,up,ok
again --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-collection-row"
again --es prism.keys ok
sleep 2
shot "folder-collection"
# The Upcoming calendar (made-up titles): the days in Dark and Light, a day's "+N more" focused, its whole-day list
for look in dark:dark light:light; do
  fresh --es prism.set.appearance "${look%%:*}" --es prism.sample on --es prism.action upcoming
  sleep 2
  shot "upcoming-${look##*:}"
done
again --es prism.keys right,right,down,down,down
sleep 0.6
shot "upcoming-more"
again --es prism.keys ok
sleep 0.6
shot "upcoming-day"
# Live TV (made-up channels: CI has no live TV sources): the guide in Light and Dark (the categories fold away while a
# channel of the grid has the focus), a later programme picked, the channel's menu, the categories, What's On, the
# channels without a guide, and the sources menu
for look in light:light dark:dark; do
  fresh --es prism.set.appearance "${look%%:*}" --es prism.action live
  sleep 2
  shot "live-guide-${look##*:}"
done
again --es prism.keys down,right,right
sleep 0.8
shot "live-later"
again --es prism.keys hold
sleep 0.8
shot "live-menu"
again --es prism.keys back,back
sleep 0.8
shot "live-categories"
again --es prism.keys right,hold,down,ok
sleep 0.8
shot "live-whatson"
again --es prism.keys back,left,left,down,down,down,ok
sleep 0.8
shot "live-noguide"
again --es prism.keys left,left,up,ok
sleep 0.8
shot "live-sources"
# the small preview after five seconds on a channel: made-up channels have nothing to play, so it says there is none
fresh --es prism.action live
sleep 4
shot "live-nopreview"
# the guide's Sport page (made-up games and channels): today's scores; a game picked (no channel names its teams: the
# sport channels to pick from); a league chosen; Live Channels; and the rail's Sports button on the guide
fresh --es prism.action sport
sleep 1.5
shot "sport-scores"
again --es prism.keys ok
sleep 0.8
shot "sport-pick"
again --es prism.keys back,up,right,ok
sleep 0.8
shot "sport-league"
again --es prism.keys up,up,up,right,ok
sleep 0.8
shot "sport-channels"
fresh --es prism.action live
sleep 1.5
again --es prism.keys left,left,up,up
sleep 1
shot "live-rail-sport"
# the rail's Series (made-up series of a made-up add-on): a category's series, then a series' episodes
fresh --es prism.action live
sleep 1.5
again --es prism.keys left,left,down,down,down,down,down,ok
again --es prism.keys right
sleep 0.5
shot "live-series"
again --es prism.keys ok
sleep 1
shot "live-series-episodes"
# Photos (made-up photos: CI has no media servers): the library, a photo in focus, a photo on the whole screen, Albums
fresh --es prism.set.appearance dark --es prism.action photos
sleep 2
shot "photos-library"
again --es prism.keys down,right
sleep 0.8
shot "photos-focus"
again --es prism.keys ok
sleep 1
shot "photos-view"
again --es prism.keys back,up,up,right
sleep 1
shot "photos-albums"
# the first photo in focus at the grid's top left corner, grown to 135 % (Kodi 0.99.139) and not cut by the grid's
# edge, with Settings › Appearance › Focus border on (its white border)
fresh --es prism.set.appearance dark --es prism.set.card_ring true --es prism.action photos
sleep 2
again --es prism.keys down
sleep 1
shot "photos-focus-edge"
# Viewing stats (made-up numbers: CI has no watch history): its three pages, turned with Right
fresh --es prism.action stats
sleep 1.5
shot "stats-1"
again --es prism.keys right
sleep 0.8
shot "stats-2"
again --es prism.keys right
sleep 0.8
shot "stats-3"
# The phone app's code page (the emulator's own address), then turned to the phone's Accounts page
fresh --es prism.action phone
sleep 2
shot "phone"
again --es prism.keys up,ok
sleep 0.8
shot "phone-setup"
# Profiles (two made-up ones beside the first): the Control Centre's list, with the picture in its corner once the
# list closes; Who's watching over Home in Light; the picture list
fresh --es prism.action profiles --es prism.page cc
sleep 1.5
shot "profiles-cc"
again --es prism.keys back
sleep 0.8
shot "profiles-cc-face"
fresh --es prism.set.appearance light --es prism.action profiles --es prism.page ask
sleep 2.5
shot "profiles-ask"
fresh --es prism.action profiles --es prism.page pictures
sleep 1.5
shot "profiles-pictures"
# The Music hub (made-up music: CI has no music sources): Listen Now in Dark and Light, a card in focus, its menu,
# Albums as a grid, an album, Now Playing, its Lyrics and Up Next
for look in dark:dark light:light; do
  fresh --es prism.set.appearance "${look%%:*}" --es prism.action music
  sleep 2.5
  shot "music-home-${look##*:}"
done
again --es prism.keys right,down
sleep 1.5
shot "music-card"
again --es prism.keys hold
sleep 0.8
shot "music-card-menu"
# the box's own music (made-up files "on the box" and "on a USB drive", pick E4): Recently Added after the made-up
# catalogue's seven rows
again --es prism.keys back
sleep 0.5
again --es prism.keys down,down,down,down,down,down,down
sleep 1.5
shot "music-files-row"
# Search Music on the side keyboard (Keyboard: ABC, the default; Trung, 15 Dec 2026): what it is for over the keys,
# the text large on the right, then typed with the word chips under it; then Light
fresh --es prism.set.appearance dark --es prism.action music
sleep 2.5
again --es prism.keys right,up,ok
sleep 1
shot "music-search-keyboard"
again --es prism.type "'daft pun'"
sleep 1
shot "music-search-typed"
# its results, the focus moved along them: the cards before the first in view are gone, none under the keys (Trung's
# photo, 28 Dec 2026)
again --es prism.keys right,right,right,right,right,right,right,right,right,right,right
sleep 1
shot "music-search-results-moved"
fresh --es prism.set.appearance light --es prism.action music
sleep 2.5
again --es prism.keys right,up,ok
again --es prism.type "'the weeknd blin'"
sleep 1
shot "music-search-typed-light"
# Search Music on the bottom (QWERTY) keyboard: a search kept, then Search Music again with nothing typed: the recent
# searches in a bar over the title (Kodi 0.99.140's bar over its keys), then the bar in focus (the emulator has
# Android's keyboard: Up that reaches the app goes to the bar)
fresh --es prism.set.appearance dark --es prism.set.kb_layout qwerty --es prism.action music
sleep 2.5
again --es prism.keys right,up,ok
sleep 1
again --es prism.type "'daft punk'"
again --es prism.done on
sleep 2
again --es prism.action music
sleep 1.5
again --es prism.keys right,up,ok
sleep 1.5
shot "music-search-recent-bar"
again --es prism.keys up,up,up,up,up
sleep 1
shot "music-search-recent-bar-focus"
# The side keyboard in German (Keyboard language, the launcher's five; Trung's pick A7 of 1 Jan 2027), the menus still
# in English: "strasse" typed, its German word offered (Straße). (The bottom QWERTY keys are Android's own keyboard on
# a box that has one, the emulator too, so Prism TV's QWERTZ keys are not pictured.)
fresh --es prism.set.appearance dark --es prism.set.kb_language de --es prism.action music
sleep 2.5
again --es prism.keys right,up,ok
again --es prism.type "'ich habe strasse'"
sleep 1
shot "keyboard-german-dark"
# Compact keyboard outside Search (kb_card, the Kodi skin's PTKbCard): a name asked over Home on the launcher's small
# ABC card at the bottom centre, then typed
fresh --es prism.set.appearance dark --es prism.set.kb_card true --es prism.action ask
sleep 2
shot "keyboard-card"
again --es prism.type "'living ro'"
sleep 1
shot "keyboard-card-typed"
# the banner (0.99.122: on the bar's glass), dark and light
# (it stays four seconds: shown once Home is up, pictured within them)
fresh --es prism.set.appearance dark
sleep 2
again --es prism.action notice
shot "notice-dark"
fresh --es prism.set.appearance light
sleep 2
again --es prism.action notice
shot "notice-light"
fresh --es prism.set.appearance dark --es prism.action music --es prism.page albums
sleep 2.5
shot "music-albums"
# the same focus on every page (Trung, 28 Dec 2026): an album of the grid and a round artist, each with its glow
again --es prism.keys right,right
sleep 1.5
shot "music-albums-focus"
fresh --es prism.set.appearance dark --es prism.action music --es prism.page artists
sleep 2.5
again --es prism.keys right,right
sleep 1.5
shot "music-artists-focus"
# (Kodi 0.99.143) the artist's page: its music videos in a row after its own rows, as the search has them
again --es prism.keys ok
sleep 2.5
again --es prism.keys down,down
sleep 1.5
shot "music-artist-videos"
# music videos (Trung, 28 Dec 2026): the Music Videos tab (each video 16:9 at the top of its square), one in focus
fresh --es prism.set.appearance dark --es prism.action music --es prism.page videos
sleep 2.5
shot "music-videos"
again --es prism.keys right
sleep 1.5
shot "music-videos-focus"
# (Kodi 0.99.144) its rows: the playing artist's, a server's, the artists played most, New and Top Music Videos; rows of
# wide cards as close to the next row as album rows; the first row's next videos loaded within 8 of its end
again --es prism.keys down,down,down
sleep 1.5
shot "music-videos-rows"
again --es prism.keys up,up,up,right,right,right,right,right,right,right,right,right,right,right,right,right,right,right,right
sleep 1.5
shot "music-videos-more"
# their Up Next: beside YouTube's player (stepped aside into a window at the left; nothing is played here), then over
# Prism TV's player (a Jellyfin or Emby video's; the test picture stands in for the video), in Light
fresh --es prism.set.appearance dark --es prism.action music --es prism.page video-upnext
sleep 2.5
shot "music-video-upnext"
# Up from the first video: the Subtitles button at the panel's top right (YouTube's own CC button takes no remote;
# Trung, 29 Dec 2026)
again --es prism.keys up
sleep 0.8
shot "music-video-subtitles"
fresh --es prism.set.appearance light --es prism.action music --es prism.page video-upnext-player
sleep 3
shot "music-video-upnext-player"
# the Now Playing side bar's hide button (Kodi 0.99.139; Trung, 28 Dec 2026), then folded: the song as a pill right of
# Search, the cards at the whole width again
fresh --es prism.set.appearance dark --es prism.action music
sleep 2.5
again --es prism.keys right,ok
sleep 2
again --es prism.keys up,right,up
sleep 0.8
shot "music-side-hide"
again --es prism.keys ok
sleep 1.2
shot "music-side-folded"
# the side bar's Up Next songs (the Kodi skin's 0.99.140; Trung, 29 Dec 2026): Down from Play to the first, in Now
# Playing's white box round its cover, then held: its menu (Play Now, Move Down, Remove from Up Next, Like)
fresh --es prism.set.appearance dark --es prism.action music
sleep 2.5
again --es prism.keys right,ok
sleep 2
again --es prism.keys up,right,down,down
sleep 0.8
shot "music-side-upnext"
again --es prism.keys hold
sleep 0.8
shot "music-side-upnext-menu"
# (Kodi 0.99.143) the side bar's Up Next is one list that scrolls, two songs in view: Down past the second
fresh --es prism.set.appearance dark --es prism.action music
sleep 2.5
again --es prism.keys right,ok
sleep 2
again --es prism.keys up,right,down,down,down,down
sleep 1
shot "music-side-upnext-scrolled"
# Now Playing's Music Video button, left of more (the made-up song has a video), in focus
fresh --es prism.set.appearance dark --es prism.action music --es prism.page nowplaying
sleep 6
again --es prism.keys up,left
sleep 0.8
shot "music-nowplaying-video"
# Down from the controls: Stop first (Trung, 29 Dec 2026)
again --es prism.keys down,down
sleep 0.8
shot "music-nowplaying-stop"
# Playlists start with Import a Playlist (a Spotify, YouTube or Deezer link; Trung's music list, 21 Dec 2026),
# in focus, then OK: the keyboard asks for the link
fresh --es prism.set.appearance dark --es prism.action music --es prism.page playlists
sleep 2.5
again --es prism.keys right
sleep 0.8
shot "music-playlists"
again --es prism.keys ok
sleep 1
shot "music-import-link"
fresh --es prism.set.appearance dark --es prism.action music --es prism.page album
sleep 2.5
shot "music-album"
again --es prism.keys down,down
sleep 0.8
shot "music-album-tracks"
# music's Play from… page (the add-on's prismtv-musicsources.xml) with three made-up add-ons, then a move down
fresh --es prism.set.appearance dark --es prism.action music --es prism.page sources
sleep 6
shot "music-sources"
again --es prism.keys down
sleep 0.8
shot "music-sources-down"
for page in nowplaying lyrics queue; do
  fresh --es prism.set.appearance dark --es prism.action music --es prism.page "$page"
  sleep 6
  shot "music-$page"
done
# Settings › Music › Translate lyrics in Vietnamese (Trung, 29 Dec 2026): the made-up song's words with their own
# translation under each line, then Now Playing's more menu's list of languages
fresh --es prism.set.appearance dark --es prism.set.lyrics_translate vi --es prism.action music --es prism.page lyrics
sleep 6
shot "music-lyrics-vi"
again --es prism.keys up,ok
sleep 0.8
again --es prism.keys down,down,down,ok
sleep 0.8
shot "music-lyrics-languages"
# the song to its end, over its pause: the page closed the app as a song moved on a line with translations under them
# (both boxes, 2 Jan 2027); the crash log at the end tells
again --es prism.keys back
sleep 26
shot "music-lyrics-vi-end"
# the same words translated for real by the box's own translator (native/translate): its library, the model fetched
# from the lyrics-models release, and what the log says of it
fresh --es prism.set.appearance dark --es prism.translate real --es prism.set.lyrics_translate vi --es prism.action music --es prism.page lyrics
sleep 4
shot "music-lyrics-fetching"
for _ in $(seq 1 20); do
  timeout 20 adb logcat -d -s PrismTV:V 2>/dev/null | grep "Lyrics translation" > "$OUT/lyrics-translation.txt" || true
  grep -qE "lines,|failed|not fetched|no room|no library" "$OUT/lyrics-translation.txt" && break
  sleep 3
done
sleep 2
shot "music-lyrics-real"
fresh --es prism.set.appearance dark --es prism.translate off --es prism.set.lyrics_translate off --es prism.action music --es prism.page queue
sleep 6
# Up Next's own menu on a song (hold OK; Trung, 21 Dec 2026), then Move Down: the song and the focus go down one;
# autoplay has filled the list (the made-up artist's songs) past the 8 songs the queue started with
again --es prism.keys down,hold
sleep 0.8
shot "music-queue-menu"
again --es prism.keys down,ok
sleep 0.8
shot "music-queue-moved"
# the music plays on: the Control Centre's Now Playing card (a button in focus, then the cover)
again --es prism.action cc
again --es prism.keys down,down,down
sleep 0.8
shot "cc-nowplaying"
again --es prism.keys left
sleep 0.6
shot "cc-nowplaying-cover"
# under the card the weather, then Watch Party: the column scrolls up to show it (the skin's list)
again --es prism.keys down,down
sleep 0.8
shot "cc-nowplaying-party"
# the screensaver while music plays (true black, the album moving), then with photos (made-up), the song in a corner
fresh --es prism.action music --es prism.page saver
sleep 4
shot "music-saver"
fresh --es prism.action music --es prism.page saver-photos
sleep 5
shot "music-saver-photos"
# real music through the box's own player and its media session: the made-up songs play a public test file (CI had
# only ever played silence, and the Shield stopped when music played, 14 Dec 2026). Whether the app lived, the crash
# buffer, and the media session as Android sees it.
fresh --es prism.action music --es prism.page nowplaying --es prism.musicurl "https://storage.googleapis.com/exoplayer-test-media-0/play.mp3"
sleep 10
shot "music-real"
if adb shell pidof "$PKG" >/dev/null 2>&1; then echo "MUSIC ALIVE" > "$OUT/music-real.txt"; else echo "MUSIC DIED" > "$OUT/music-real.txt"; fi
timeout 20 adb logcat -d -b crash >> "$OUT/music-real.txt" 2>&1 || true
timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -i -A6 "$PKG" | head -40 >> "$OUT/music-real.txt" || true
timeout 20 adb logcat -d -s PrismTV:V ExoPlayerImpl:V MediaSessionService:V AndroidRuntime:E | tail -60 >> "$OUT/music-real.txt" 2>&1 || true
# Back out of Now Playing, then out of the page it came back to, with the remote's own Back key: the song plays on
# (Trung, 15 Dec 2026: "Navigating back should also not stop the play"). state=3 is playing.
timeout 10 adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1
sleep 3
timeout 10 adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1
sleep 8
shot "music-back"
{
  if adb shell pidof "$PKG" >/dev/null 2>&1; then echo "MUSIC ALIVE"; else echo "MUSIC DIED"; fi
  timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -A12 "package=$PKG" | grep -o "state=PlaybackState {state=[0-9]*, position=[0-9]*" | head -3
} > "$OUT/music-back.txt" 2>&1 || true
# ASS subtitles drawn by libass over a real video (tools/testmedia/ass-test.mkv, made here: a gradient, silence and
# styled, placed, turned, moving and karaoke lines), through the box's own player (Media3 1.8): at 6 s and 12 s, then
# with The subtitles' own style off (Media3's plain lines in the subtitle style). The file goes into the app's own
# folder through run-as (the debug build); what the player said goes to ass-test.txt.
ASS_FILE="$(dirname "$0")/../tools/testmedia/ass-test.mkv"
ass_video() {
  fresh
  timeout 60 adb push "$ASS_FILE" /data/local/tmp/ass-test.mkv >/dev/null 2>&1
  timeout 60 adb shell "cat /data/local/tmp/ass-test.mkv | run-as $PKG sh -c 'mkdir -p files && cat > files/ass-test.mkv'" 2>&1
  timeout 20 adb logcat -c || true
  again --es prism.set.subtitle_mode always "$@" --es prism.action video --es prism.url "file:///data/data/$PKG/files/ass-test.mkv"
}
ass_video
sleep 4
shot "ass-subtitles"
sleep 6
shot "ass-subtitles-later"
{
  if adb shell pidof "$PKG" >/dev/null 2>&1; then echo "ASS ALIVE"; else echo "ASS DIED"; fi
  timeout 20 adb logcat -d -b crash 2>&1
  timeout 20 adb logcat -d -s AssHandler:V ExoPlayerImpl:V MediaCodecVideoRenderer:V PrismTV:V AndroidRuntime:E 2>&1 | tail -80
} > "$OUT/ass-test.txt"
ass_video --es prism.set.sub_own_style false
sleep 6
shot "ass-plain"
# the test video's four chapters (0, 5, 10, 15 s): marks on the bar at a quarter, a half and three quarters, and Start
# over named Previous chapter (the skin's PTOSDHint); then OK on it (Kodi's GetPreviousChapter: within 5 s of a
# chapter's start, the one before's start, else that chapter's own)
again --es prism.keys up,left,left
sleep 1
shot "player-chapters"
again --es prism.keys ok
sleep 1
shot "player-chapters-previous"
# (the add-on's 0.99.120) a film's Chapters button (the Episodes button's place) and its side bar: the chapters with
# the title's picture and each one's number, "Chapter 3 · 0:10" over its name, the one that plays in green
again --es prism.keys left
sleep 0.5
shot "player-chapters-button"
again --es prism.keys ok
sleep 1.2
shot "player-chapters-bar"
again --es prism.keys back
# mpv, the second player (Settings › Playback › Video player: mpv for every video; scripts/build-mpv.sh): the same test
# video through libmpv (its own subtitles by libass, the picture by OpenGL ES), then Stream info ("Player: mpv ...").
# Whether the app lived, and mpv's error lines (and in this debug build its decoder lines), go to mpv-test.txt.
timeout 20 adb logcat -c || true
ass_video --es prism.set.player_engine mpv
sleep 6
shot "mpv-video"
again --es prism.keys up,right,right,right,right,right,right,ok
sleep 1
shot "mpv-info"
{
  if adb shell pidof "$PKG" >/dev/null 2>&1; then echo "MPV ALIVE"; else echo "MPV DIED"; fi
  timeout 20 adb logcat -d -b crash 2>&1
  # debug builds also list the box's video decoders and mpv's decoder / picture lines (MpvPlayer.TRACED)
  timeout 20 adb logcat -d -s PrismMpv:V PrismTV:V AndroidRuntime:E 2>&1 | tail -300
  echo "--- Android's codec lines"
  timeout 20 adb logcat -d -s CCodec:W MediaCodec:W Codec2Client:W MediaCodecList:W 2>&1 | tail -40
} > "$OUT/mpv-test.txt"
# Settings › Playback › Network: a 23 MB made-up video over HTTP from the runner (the emulator reaches it at 10.0.2.2),
# each connection held to about 2 MB/s as a debrid server might: three connections at once, and the disk cache filling
NET_FILE="net-media/net-test.mkv"
if [ -f "$NET_FILE" ]; then
  python3 -I "$(dirname "$0")/range-server.py" net-media 8765 > "$OUT/net-server.txt" 2>&1 &
  NET_SERVER=$!
  sleep 1
  fresh
  timeout 20 adb logcat -c || true
  again --es prism.set.net_connections 3 --es prism.set.net_cache 1024 --es prism.action video --es prism.url "http://10.0.2.2:8765/net-test.mkv"
  sleep 12
  shot "net-video"
  {
    if adb shell pidof "$PKG" >/dev/null 2>&1; then echo "NET ALIVE"; else echo "NET DIED"; fi
    echo "disk cache (KB):"
    timeout 20 adb shell "run-as $PKG du -sk cache/video" 2>&1
    timeout 20 adb logcat -d -b crash 2>&1
    timeout 20 adb logcat -d -s ExoPlayerImpl:V PrismTV:V AndroidRuntime:E 2>&1 | tail -60
    echo "server:"
    tail -40 "$OUT/net-server.txt"
  } > "$OUT/net-test.txt"
  kill "$NET_SERVER" 2>/dev/null || true
else
  echo "no network test video (ffmpeg step failed)" > "$OUT/net-test.txt"
fi
# The source list (made-up sources: CI has no add-ons): the list, the 4K filter from the Filters menu, a tab
fresh --es prism.sample on --es prism.action sources
sleep 1.5
shot "sources-list"
again --es prism.keys left,ok
sleep 1
shot "sources-filters"
again --es prism.keys down,ok
sleep 1
shot "sources-4k"
again --es prism.keys up,right
sleep 1
shot "sources-tab"
fresh --es prism.sample on --es prism.set.appearance light --es prism.action sources
sleep 1.5
shot "sources-list-light"
# OK on a made-up source (its address leads nowhere): back on the list, which says why it didn't play
again --es prism.keys down,ok
sleep 20
shot "sources-note-light"
fresh --es prism.sample on --es prism.set.appearance dark --es prism.action sources
sleep 1.5
again --es prism.keys down,ok
sleep 20
shot "sources-note"
# the skin's loading page (Finding sources… / Starting…)
fresh --es prism.sample on --es prism.action loading
sleep 2
shot "loading"
# (the glass panel's row, the default: Episodes, Streams, Audio, Subtitles, Start over, Back 10, Play, Forward 10, Skip, Stop,
# Stream info, Watch Party; it opens on Play and goes round)
# the player on a made-up episode (CI has no video: the test picture behind): the buttons, the bar, the Subtitles
# list, Stream info, Skip Intro (at 1:10, in the made-up intro), Up Next (at 43:10, in the credits)
player() { fresh --es prism.sample on --es prism.set.osd_hide_secs 0 --es prism.action player "$@"; sleep 2; }
player --es prism.at 600
again --es prism.keys up
shot "player-buttons"
again --es prism.keys down
shot "player-bar"
# OK during a film opens the buttons with Play / Pause in focus (Kodi's Select in a film is its OSD)
player --es prism.at 600
again --es prism.keys ok
shot "player-ok"
player --es prism.at 600
again --es prism.keys up,left,left,left,ok
shot "player-subtitles"
player --es prism.at 600
again --es prism.keys up,right,right,right,right,ok
shot "player-info"
# Episodes (the add-on's 0.99.116): the seasons side bar over the video on the episode playing (green "Playing now"),
# the flat panel filled as Kodi's pop-ups over a film (95 %)
player --es prism.at 600
again --es prism.keys up,right,right,right,right,right,right,ok
sleep 1
shot "player-episodes"
again --es prism.keys left
shot "player-episodes-seasons"
# Cast (this episode's people, its guests after them) and Continue Watching (his ask of 29 Dec 2026): Right to the
# episodes again, Up to the pills (the fourth episode plays), then along them
again --es prism.keys right,up,up,up,up,right,down,down
sleep 0.5
shot "player-cast"
again --es prism.keys up,up,right,down
sleep 0.5
shot "player-continue"
player --es prism.set.appearance light --es prism.at 600
again --es prism.keys up,right,right,right,right,right,right,ok
sleep 1
shot "player-episodes-light"
# Streams: the sources panel from the right, the one playing tagged (his ask of 13 Dec 2026); then the next one
player --es prism.at 600
again --es prism.keys up,right,right,right,right,right,right,right,ok
shot "player-sources"
again --es prism.keys down,down
shot "player-sources-down"
player --es prism.set.appearance light --es prism.at 600
again --es prism.keys up,right,right,right,right,right,right,right,ok
shot "player-sources-light"
# Back during a film (his ask of 13 Dec 2026): Home with the film playing on behind it (CI has no video: black under
# Home's shades), then the Control Centre's Now Playing card for the film (Back 10 / Play / Stop / Forward 10)
player --es prism.at 600
again --es prism.keys back,back
sleep 1
shot "home-film-behind"
again --es prism.action cc
sleep 1
shot "cc-film-playing"
player --es prism.at 70
sleep 1
shot "player-skip"
# the end screen (the add-on's 0.99.128 to 0.99.132; his pick of 27 Dec 2026 from the sample pictures): the video in the
# corner (CI: the test picture), the next episode over the screen with its countdown; Spoilers on Hide: the picture
# blurred, only the season and episode; a film: More Like This, Watch Credits and its two scenes above the corner
player --es prism.at 2590
sleep 1
shot "end-next"
player --es prism.set.spoilers hide --es prism.at 2590
sleep 1
shot "end-next-hidden"
player --es prism.film true --es prism.at 2410
sleep 1
shot "end-film"
again --es prism.keys up,right,right
shot "end-film-corner"
again --es prism.keys down,right
shot "end-film-scene"
player --es prism.film true --es prism.set.appearance light --es prism.at 2410
sleep 1
shot "end-film-light"
player --es prism.set.appearance light --es prism.at 600
again --es prism.keys up
shot "player-buttons-light"
# paused (gen_player.seek_bar): the picture dimmed, the title, the episode's synopsis and "Ends at" under it in the soft
# ink; on the glass panel the capsule holds the time and the weather, and with the row open the time and "Ends at"
# (the add-on's 0.99.120)
player --es prism.at 600
again --es prism.keys play_pause
sleep 2
shot "player-paused"
player --es prism.set.osd_layout panel --es prism.at 600
again --es prism.keys play_pause
sleep 2
shot "player-paused-panel"
again --es prism.keys up
sleep 0.6
shot "player-paused-panel-row"
# the glass panel layout (Settings › Playback › Player controls): the bar alone, then the row open
player --es prism.set.osd_layout panel --es prism.at 600
shot "player-panel-bar"
again --es prism.keys up
shot "player-panel"
player --es prism.set.osd_layout panel --es prism.set.appearance light --es prism.at 600
again --es prism.keys up
shot "player-panel-light"
# Watch Party (a made-up room of three, this box the host; CI has no relay): its page, the Control Centre's pill,
# the player's button while in a party, the page that says a relay is needed, Settings' menu
fresh --es prism.action party
sleep 1
shot "party-page"
again --es prism.keys back
shot "home-party"
fresh --es prism.set.appearance light --es prism.action party
sleep 1
shot "party-page-light"
again --es prism.action cc
again --es prism.keys down,down,down,down
shot "cc-party"
again --es prism.sample on --es prism.set.osd_hide_secs 0 --es prism.action player --es prism.at 600
sleep 2
again --es prism.keys up,right,right,right,right,right
shot "player-party"
fresh --es prism.action party --es prism.party relay
sleep 1
shot "party-relay"
fresh --es prism.action party --es prism.party setup
sleep 1
shot "party-setup"
# Keyboard colour Light over Dark (Settings › System): the side keyboard in its own colour
fresh --es prism.sample on --es prism.set.appearance dark --es prism.set.keyboard_colour light --es prism.action search
sleep 1
shot "search-side-kb-light"
# Search's side keyboard (the default; made-up titles): empty, typed with chips, a misspelling corrected, a held
# letter's accents, then the results grid in focus. Text with spaces goes in single quotes inside the double ones:
# adb hands the device's shell one line, which would split it
fresh --es prism.sample on --es prism.action search
sleep 1
shot "search-side-empty"
again --es prism.type "'the dar'"
sleep 2
shot "search-side-typed"
fresh --es prism.sample on --es prism.action search
sleep 1
again --es prism.type "'teh '"
sleep 2
shot "search-side-corrected"
again --es prism.keys hold
sleep 1
shot "search-side-accents"
fresh --es prism.sample on --es prism.action search
sleep 1
again --es prism.type "or"
sleep 2
again --es prism.keys right,right,right,right,right,right
sleep 1.5
shot "search-side-results"
# Recent searches (the Kodi skin's 0.99.140; Trung, 29 Dec 2026: "Search history somewhere for everywhere search is"):
# that search run, then Search again with nothing typed: "Recent Searches" down the right half, then Right from the
# keys' last column onto the list
again --es prism.done on
sleep 2
again --es prism.action search
sleep 1.5
shot "search-side-recent"
again --es prism.keys right,right,right,right,right,right
sleep 1
shot "search-side-recent-focus"
# OK on a recent search puts it in the field, the focus on the blue Search key (Kodi 0.99.141; Trung, 30 Dec 2026)
again --es prism.keys ok
sleep 2
shot "search-side-recent-picked"
# the cursor keys in the top row (abc, 123, ‹, ›, mic, Search): typed, then ‹ three times
fresh --es prism.sample on --es prism.action search
sleep 1
again --es prism.type "'the dar'"
sleep 1.5
again --es prism.keys up,right,right,ok,ok,ok
sleep 1
shot "search-side-cursor"
# Search with the bottom keyboard (Keyboard in Search: Android's keyboard): the keyboard, then results for what was
# typed, then the results focused
fresh --es prism.sample on --es prism.set.kb_layout qwerty --es prism.action search
shot "search-empty"
again --es prism.type "or"
sleep 2
shot "search-results"
again --es prism.keys up,up,up
sleep 1
shot "search-suggest"
again --es prism.keys up,up,up,right
sleep 1
shot "search-results-focus"
# Search (the blue key): the results page, then its People tab
fresh --es prism.sample on --es prism.set.kb_layout qwerty --es prism.action search
again --es prism.type "or"
sleep 2
again --es prism.done on
sleep 2
shot "search-page"
again --es prism.keys right,down
sleep 1.5
shot "search-page-people"
# Search again with nothing typed: the recent searches as the suggestions over the text, each with a clock
again --es prism.action search
sleep 1.5
shot "search-recent"
# a result opened from that page: the card stage with its neighbours, as a collection's (Kodi 0.99.139)
fresh --es prism.sample on --es prism.set.kb_layout qwerty --es prism.action search
again --es prism.type "or"
sleep 2
again --es prism.done on
sleep 2
again --es prism.keys ok
sleep 2
shot "search-page-stage"
# a list of links (Settings › Sources and media › Add-ons): OK on one opens its moves over the list (Kodi 0.99.139)
fresh --es prism.action links
sleep 2
again --es prism.keys ok
sleep 1
shot "links-moves-over"
# Settings › Home › Home layout: More rows (his friend's ask, 21 Dec 2026): while the rows have the focus the bar steps
# away, the words go to the top and two or three rows show under them. Watch Now's wide cards, the next row, the Spotlight
# above them (as in Spotlight), then Discover's Top 10 posters
fresh --es prism.sample on --es prism.set.home_view more --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-more-rows"
again --es prism.keys down,right
sleep 1.5
shot "home-more-rows-next"
again --es prism.keys up,up
sleep 1.5
shot "home-more-spotlight"
fresh --es prism.sample on --es prism.set.home_view more --es prism.action home --es prism.keys right,right,right
again --es prism.keys down,down
sleep 1.5
shot "home-more-rows-posters"
# More rows with Hide the bar in the rows off: the bar stays and the words and rows stand under it
fresh --es prism.sample on --es prism.set.home_view more --es prism.set.bar_hide_more false --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-more-rows-bar"
# Settings › Home › Home layout › Peek (27 Dec 2026): the bar stays, the title's words under it with two lines of
# synopsis, the focused row under them and the next row peeking in at the foot; the next row; a row of posters; then
# with Hide the bar in the rows on (the bar gone in the rows, back above them)
fresh --es prism.sample on --es prism.set.home_view peek --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-peek-rows"
again --es prism.keys down,right
sleep 1.5
shot "home-peek-rows-next"
again --es prism.keys up,up
sleep 1.5
shot "home-peek-spotlight"
fresh --es prism.sample on --es prism.set.home_view peek --es prism.action home --es prism.keys right,right,right
again --es prism.keys down,down
sleep 1.5
shot "home-peek-rows-posters"
fresh --es prism.sample on --es prism.set.home_view peek --es prism.set.bar_hide_peek true --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-peek-rows-nobar"
# Spotlight and Rows only with Hide the bar in the rows on
fresh --es prism.sample on --es prism.set.bar_hide_spotlight true --es prism.action home
again --es prism.keys down
again --es prism.keys down
sleep 1.5
shot "home-rows-nobar"
# (the keys after the rows have come, as for home-rows-only-rows: sent with the start they moved along the bar)
fresh --es prism.sample on --es prism.set.home_view rows --es prism.set.bar_hide_rows true --es prism.action home
sleep 1.5
again --es prism.keys down,right
sleep 1.5
shot "home-rows-only-nobar"
# Settings › Home › Home layout › Rows only (23 Dec 2026): the bar stays, the rows fill the screen under it over the
# picture blurred and darkened; on the bar, in the rows (the lit card's name and facts by its row's name), Plain dark
fresh --es prism.sample on --es prism.set.home_view rows --es prism.action home
sleep 1.5
shot "home-rows-only"
again --es prism.keys down,right
sleep 1.5
shot "home-rows-only-rows"
fresh --es prism.sample on --es prism.set.home_view rows --es prism.set.rows_bg dark --es prism.action home --es prism.keys down,down
sleep 1.5
shot "home-rows-only-dark"
# Settings › Home › Row guide: up as the focus moves from row to row and gone two seconds after the last move, so its
# pictures are taken just after the key, once the rows have slid (API 30's emulator draws slowly), and once more after
# it has gone (More rows, then Spotlight's layout)
quick() {
  timeout 30 adb shell am start -W -n "$ACT" "$@" >/dev/null 2>&1
  sleep 0.9
}
fresh --es prism.sample on --es prism.set.home_view more --es prism.set.row_guide true --es prism.action home
again --es prism.keys down
again --es prism.keys down
quick --es prism.keys down
shot "home-row-guide-more"
sleep 3
shot "home-row-guide-gone"
fresh --es prism.sample on --es prism.set.row_guide true --es prism.action home
again --es prism.keys down
again --es prism.keys down,down
quick --es prism.keys down
shot "home-row-guide"
# (Kodi 0.99.146) in Light on the context menu's glass: the picture not dimmed, lifted and whitened under dark words
fresh --es prism.sample on --es prism.set.appearance light --es prism.set.row_guide true --es prism.action home
again --es prism.keys down
again --es prism.keys down,down
quick --es prism.keys down
shot "home-row-guide-light"
# Home before a TMDb key is added (what a friend sees first), and Discover's Top 10 posters (made-up titles)
fresh --es prism.action home
shot "home-nokey"
fresh --es prism.sample on --es prism.action home --es prism.keys right,right,right
again --es prism.keys down,down
sleep 1.5
shot "home-top10"
again --es prism.keys down,down,down,down,right
sleep 1.5
shot "home-rows-next"
# A streaming service's page (made-up): OK on the Discover hub's services row, the tabs, then the posters
again --es prism.keys ok
sleep 2
shot "folder-tabs"
again --es prism.keys down,right,right
sleep 1.5
shot "folder-posters"
# Spread out: Up to the tabs, Up to the button, OK lays the tab out eight across; then Down into the grid's 2nd row
again --es prism.keys up,up,ok
sleep 1.5
shot "folder-spread"
again --es prism.keys down,down,down
sleep 1.5
shot "folder-spread-focus"
# The bar's menu tab (Prism): its drop-down (Upcoming, Servers, IPTV); then the Servers hub (made-up Plex,
# Jellyfin and Emby rows) as its row takes the focus, and its rows
fresh --es prism.sample on --es prism.action home --es prism.keys right,right,right,right,right
sleep 1.5
shot "home-menu-tab"
again --es prism.keys down,down
sleep 1.5
shot "home-servers-bar"
again --es prism.keys ok,down
sleep 1.5
shot "home-servers-rows"
again --es prism.keys down,down,down
sleep 1.5
shot "home-servers-episodes"
# the side menu (Settings > Home > Bar position: Side menu): Home opens on the content with the menu tucked away;
# Back brings it out on Watch Now; the menu tab's row shows its fly-out; Right, Down: Servers beside it
fresh --es prism.sample on --es prism.set.nav_position side --es prism.action home
sleep 1.5
shot "home-side-content"
again --es prism.keys back
sleep 1.5
shot "home-side-menu"
again --es prism.keys down,down,down,down,down
sleep 1.5
shot "home-side-prism"
again --es prism.keys right,down
sleep 1.5
shot "home-side-servers"

for m in glass_clear glass classic_clear classic solid; do
  fresh --es prism.set.control_style "$m" --es prism.action home
  shot "home-material-$m"
done
for c in look light bal dark clear; do
  fresh --es prism.set.nav_classic_bar "$c" --es prism.action home
  shot "home-matcolour-$c"
done
fresh --es prism.set.appearance auto --es prism.action settings --es prism.tab Appearance --es prism.steps colour
shot "steps-colour-automatic"

for look in middle:balanced light:light; do
  val="${look%%:*}"
  name="${look##*:}"
  fresh --es prism.set.appearance "$val"
  for p in 0 1 2 3 4 5 6 7; do
    again --es prism.action samples --ei prism.page "$p"
    shot "sample-$((p + 1))-$name"
  done
done

# The design choices (Settings › System › Design choices): each place where the launcher and the Kodi skin differ,
# drawn both ways, A (launcher) and B (skin), on Home over the debug build's test picture (prism.picture 3: a made-up
# city full of edges), with the slow movement off so A and B line up to the pixel. Balanced throughout.
# front: Prism TV is the window in front (a slow start can leave the TV's home showing when the picture is taken)
front() { timeout 15 adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus" | grep -q "$PKG"; }
choice() {  # choice <picture name> <setting id> <extras...>
  local name="$1" id="$2"; shift 2
  for side in launcher skin; do
    # Down: the focus to the Spotlight, so no lit tab covers the bar's glass
    fresh --es prism.set.backdrop_motion false --es "prism.set.$id" "$side" "$@" --ei prism.picture 3 --es prism.action home --es prism.keys down
    front || { sleep 4; fresh --es prism.set.backdrop_motion false --es "prism.set.$id" "$side" "$@" --ei prism.picture 3 --es prism.action home --es prism.keys down; }
    shot "choice-$name-$side"
  done
}
for mc in clear bal; do
  for step in glass_clear glass_veil glass; do
    choice "liquid-tint-$step-$mc" ds_liquid_tint --es prism.set.control_style "$step" --es prism.set.nav_classic_bar "$mc"
  done
  for step in classic_clear classic; do
    choice "frosted-tint-$step-$mc" ds_frosted_tint --es prism.set.control_style "$step" --es prism.set.nav_classic_bar "$mc"
  done
  choice "opaque-$mc" ds_opaque --es prism.set.control_style solid --es prism.set.nav_classic_bar "$mc"
done
# (Kodi 0.99.155) Light's Frosted Glass (pale, dark words) and Clear Frosted (A: the see-through grey with white words)
for step in classic_clear classic; do
  choice "frosted-tint-$step-light" ds_frosted_tint --es prism.set.control_style "$step" --es prism.set.nav_classic_bar light
done
choice "liquid-inside" ds_liquid_inside --es prism.set.control_style glass
# the bend shows through sharp glass: both sides with the inside sharp
choice "liquid-lens" ds_liquid_lens --es prism.set.control_style glass --es prism.set.ds_liquid_inside launcher
choice "liquid-rim" ds_liquid_rim --es prism.set.control_style glass
choice "frosted-rim" ds_frosted_rim --es prism.set.control_style classic --es prism.set.nav_classic_bar bal
# The three Liquid steps as built (Trung's pick of 27 Dec 2026, "Match Kodi: three steps": Clear Liquid, Thin Liquid
# and Liquid Glass at the Kodi skin's halfway tint, with Android's rim), on Home over the test picture, in Light,
# Balanced and Dark.
for look in light middle dark; do
  for m in glass_clear glass_veil glass; do
    fresh --es prism.set.appearance "$look" --es prism.set.backdrop_motion false --es prism.set.control_style "$m" --ei prism.picture 3 --es prism.action home --es prism.keys down
    front || { sleep 4; fresh --es prism.set.appearance "$look" --es prism.set.backdrop_motion false --es prism.set.control_style "$m" --ei prism.picture 3 --es prism.action home --es prism.keys down; }
    shot "liquid-$look-$m"
  done
done
# switches, then rows at rest, each on its own, on a real Settings page (System: Software update's rows on top)
for look in middle:balanced light:light; do
  for id in switch row_idle; do
    for side in launcher skin; do
      fresh --es prism.set.appearance "${look%%:*}" --es "prism.set.ds_$id" "$side" --es prism.action settings --es prism.tab System
      front || { sleep 4; fresh --es prism.set.appearance "${look%%:*}" --es "prism.set.ds_$id" "$side" --es prism.action settings --es prism.tab System; }
      shot "choice-settings-$id-${look##*:}-$side"
    done
  done
done

# the Settings background both ways (Trung, 13 Dec 2026: "Make like the launchers"): over Home on the test picture
for side in launcher skin; do
  fresh --es prism.set.backdrop_motion false --ei prism.picture 3 --es prism.set.ds_settings_bg "$side" --es prism.action settings --es prism.tab System
  front || { sleep 4; fresh --es prism.set.backdrop_motion false --ei prism.picture 3 --es prism.set.ds_settings_bg "$side" --es prism.action settings --es prism.tab System; }
  shot "choice-settings-bg-$side"
done

# a YouTube trailer in YouTube's own player inside Prism TV (YouTube's sample video from its API documentation): what
# the player said (ready, its states: 1 playing, 3 loading; errors), no picture of the video. Then OK pauses (2) and
# Back closes it.
fresh --es prism.action youtube
sleep 25
again --es prism.keys ok
sleep 3
timeout 30 adb logcat -d -s PrismYT:I > "$OUT/youtube.txt" 2>&1 || true
again --es prism.keys back
shot "youtube-closed"

# Prism TV's words in other languages (29 Dec 2026, Settings › Appearance › Language): a section of Settings and a
# show's page, in a long one (German), one with marks (Vietnamese) and one with its own signs (Japanese)
for l in de vi ja; do
  fresh --es prism.set.app_language "$l" --es prism.sample on --es prism.action settings --es prism.tab Playback
  shot "words-$l-settings"
  again --es prism.action home
  again --es prism.keys down,right,right,ok
  sleep 1.5
  shot "words-$l-title"
done
fresh --es prism.set.app_language ru --es prism.sample on --es prism.action cc
sleep 1.5
shot "words-ru-control-centre"
# a line longer than its box scrolls up by itself (the Kodi skin's 0.99.144; his test of 30 Dec 2026: "Any setting
# description texts that's cutting off make it scrollable"): Home layout's line in German at the largest text size
# (four lines: its box holds three), still, then 6 s on, moving
fresh --es prism.set.app_language de --es prism.set.text_size larger --es prism.sample on --es prism.action settings --es prism.tab Appearance --es prism.steps homeview
sleep 1.5
shot "words-de-homeview"
sleep 9
shot "words-de-homeview-scrolled"

# How Home moves under the remote (the debug build with the made-up titles: slower than the release build, so compare
# runs, not numbers): keys sent one by one through Android's input, as a remote's are. Frame times over the moves, the
# app's memory before and after, and after opening and closing the title page 8 times.
PERFD="$OUT/perf-debug.txt"
press() { local k="$1" n="$2"; for _ in $(seq 1 "$n"); do timeout 10 adb shell input keyevent "$k"; sleep 0.1; done; }
memline() { timeout 30 adb shell dumpsys meminfo "$PKG" | tr -d '\r' | grep -E "^ *(Java Heap|Native Heap|Graphics|TOTAL PSS|TOTAL):" | sed -E 's/ +/ /g' | paste -sd ';'; }
frames() { timeout 30 adb shell dumpsys gfxinfo "$PKG" | tr -d '\r' | grep -E "Total frames|Janky frames:|50th percentile|90th percentile|95th percentile|99th percentile|Number Slow UI|Number Slow bitmap|Number Frame deadline" | sed "s/^/$1: /"; }
fresh --es prism.sample on --es prism.action home
sleep 8
echo "memory idle: $(memline)" | tee "$PERFD"
timeout 30 adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
press KEYCODE_DPAD_DOWN 1; press KEYCODE_DPAD_RIGHT 12; press KEYCODE_DPAD_DOWN 1; press KEYCODE_DPAD_RIGHT 12
press KEYCODE_DPAD_DOWN 1; press KEYCODE_DPAD_LEFT 8; press KEYCODE_DPAD_UP 2
sleep 2
frames rows | tee -a "$PERFD"
echo "memory after rows: $(memline)" | tee -a "$PERFD"
timeout 30 adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
for _ in 1 2 3 4 5 6 7 8; do press KEYCODE_DPAD_CENTER 1; sleep 3; press KEYCODE_BACK 1; sleep 2; done
frames title | tee -a "$PERFD"
echo "memory after title pages: $(memline)" | tee -a "$PERFD"
shot "perf-after"

timeout 30 adb logcat -d -b crash > "$OUT/debug-crash.txt" 2>&1 || true
# StrictMode's lines in short: each kind of violation, and the app's own frame that caused it, counted
kill "$STRICT_PID" 2>/dev/null
{
  echo "kinds:"; grep -oE "android\.os\.strictmode\.[A-Za-z]+" "$OUT/strictmode.txt" | sort | uniq -c | sort -rn
  echo "first app frames:"; awk '/policy violation/ {want=1; next} want && /at com\.prismtv\./ {sub(/.*at /, ""); print; want=0}' "$OUT/strictmode.txt" | sort | uniq -c | sort -rn | head -40
} > "$OUT/strictmode-summary.txt" 2>&1

if [ -n "$RELEASE_APK" ] && [ -f "$RELEASE_APK" ]; then
  # The optimised (R8) build: it must start and stay up; how long a cold start takes (emulator: compare runs only).
  echo "release build"
  adb uninstall "$PKG" >/dev/null 2>&1
  adb install -r -g "$RELEASE_APK"
  adb logcat -c || true
  adb shell am start -W -n "$ACT" >/dev/null 2>&1
  sleep 8
  # no TMDb key on CI: the welcome comes once Home is up (Back closes it)
  shot "release-home"
  adb shell input keyevent KEYCODE_BACK; sleep 2
  shot "release-after-welcome"
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 2
  shot "release-spotlight"
  adb shell input keyevent KEYCODE_MENU; sleep 3
  shot "release-settings"
  PID="$(adb shell pidof "$PKG" | tr -d '\r')"
  adb logcat -d -b crash > "$OUT/release-crash.txt" 2>&1 || true
  if [ -n "$PID" ] && ! grep -q "$PKG" "$OUT/release-crash.txt"; then echo "RELEASE OK (pid $PID)" | tee "$OUT/release-smoke.txt"; else echo "RELEASE FAILED" | tee "$OUT/release-smoke.txt"; fi
  PERF="$OUT/perf.txt"
  echo "apk bytes: $(stat -c %s "$RELEASE_APK")" | tee "$PERF"
  median() { sort -n | awk '{a[NR]=$1} END {if (NR) print a[int((NR+1)/2)]; else print "n/a"}'; }
  cold=""
  for _ in 1 2 3 4 5; do
    adb shell am force-stop "$PKG"; sleep 2
    t="$(adb shell am start -W -n "$ACT" 2>/dev/null | tr -d '\r' | awk -F': ' '/TotalTime/ {print $2}')"
    cold="$cold $t"; sleep 4
  done
  echo "cold start ms: $cold  (median $(echo $cold | tr ' ' '\n' | median))" | tee -a "$PERF"
  # (Home has no titles here: no TMDb key on CI. Before, this read 3 or 4 frames of an idle Home.) Settings moved
  # through with the remote instead: the sections list, a section's rows, back out; the app's memory after.
  sleep 4
  adb shell input keyevent KEYCODE_BACK; sleep 2
  adb shell input keyevent KEYCODE_MENU; sleep 3
  echo "memory in settings: $(memline)" | tee -a "$PERF"
  adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
  press KEYCODE_DPAD_DOWN 6; press KEYCODE_DPAD_RIGHT 1; sleep 1; press KEYCODE_DPAD_DOWN 15; press KEYCODE_DPAD_UP 15
  press KEYCODE_BACK 1; press KEYCODE_DPAD_DOWN 1; press KEYCODE_DPAD_RIGHT 1; sleep 1; press KEYCODE_DPAD_DOWN 12
  sleep 2
  frames settings | tee -a "$PERF"
  echo "memory after settings: $(memline)" | tee -a "$PERF"
fi
kill "$LOGCAT_PID" 2>/dev/null
echo "done"
