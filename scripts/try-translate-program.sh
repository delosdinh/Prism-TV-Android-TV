#!/usr/bin/env bash
# Tries prism-translate as Prism TV's Kodi add-on calls it. Usage: try-translate-program.sh MODELS PROGRAM...
# (MODELS holds en-vi-3.0 and ko-en-3.1; PROGRAM may be an emulator and the program after it).
set -euo pipefail
MODELS="$1"; shift
fail() { echo "FAILED: $1"; exit 1; }
code() { local want="$1"; shift; local got=0; "$@" >/dev/null 2>&1 </dev/null || got=$?; [ "$got" = "$want" ] || fail "exit $got, not $want: ${*: -6}"; }

"$@" --version | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$' || fail version
"$@" --check --models "$MODELS" --from ko --to vi

# a line for each line, the empty one empty, a note as it was, the repeated line the same, a last line without its end
OUT="$(printf 'We drive until the morning\r\n\n♪\nWe drive until the morning' | "$@" --models "$MODELS" --from en --to vi | cat -n)"
echo "$OUT"
[ "$(echo "$OUT" | wc -l)" = 4 ] || fail "not a line for each line"
[ -z "$(echo "$OUT" | sed -n 2p | cut -f2)" ] || fail "the empty line"
[ "$(echo "$OUT" | sed -n 3p | cut -f2)" = "♪" ] || fail "the note"
[ "$(echo "$OUT" | sed -n 1p | cut -f2)" = "$(echo "$OUT" | sed -n 4p | cut -f2)" ] || fail "the repeated line"
echo "$OUT" | sed -n 1p | grep -q "sáng" || fail "not Vietnamese"

# through English, the English line straight; and to English, that line as it is
SONG='오늘 밤 내 손을 놓지 마\nBaby hold on\n'
[ "$(printf "$SONG" | "$@" --detect)" = ko ] || fail "detect"
printf "$SONG" | "$@" --models "$MODELS" --from auto --to vi --threads 1
printf "$SONG" | "$@" --models "$MODELS" --from ko --to en | sed -n 2p | grep -qx "Baby hold on" || fail "the English line"
printf "$SONG" | "$@" --models "$MODELS" --from ko --to ko | cmp -s - <(printf "$SONG") || fail "the same language"

code 1 "$@" --models "$MODELS" --from en
code 1 "$@" --what
code 2 "$@" --check --models "$MODELS" --from fr --to vi
code 2 "$@" --check --models /nowhere --from en --to vi
BAD="$(mktemp -d)"; trap 'rm -rf "$BAD"' EXIT
mkdir "$BAD/en-de-3.0"; echo x > "$BAD/en-de-3.0/model"; echo y > "$BAD/en-de-3.0/vocab"
code 2 "$@" --check --models "$BAD" --from en --to de
echo "all good"
