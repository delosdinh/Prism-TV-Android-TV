#!/usr/bin/env bash
# "What's new" for Software update, newest first, CI/docs-only commits left out: every change since the
# last published update.json (up to 6), topped up with earlier ones to at least 4. A box that skipped a few
# builds (or a big batch followed by a small fix) still sees the changes that matter, not just the last.
# Env: GH_TOKEN, GH_REPO, GITHUB_SHA, RELEASE_TAG (the release published to; preview by default).
# The stable release reads WHATS-NEW.txt instead when it has something in it: a few plain lines for friends,
# written when a version goes out (docs/releasing.md).
set -uo pipefail
if [ "${RELEASE_TAG:-preview}" = "stable" ] && [ -s WHATS-NEW.txt ]; then
  grep -v -e '^#' -e '^[[:space:]]*$' WHATS-NEW.txt | paste -sd ';' | sed 's/;/; /g'
  exit 0
fi
# Changes that only touch how Prism TV is built or checked aren't news on a TV (his AM9 Pro's pop-up showed
# "Ignore the Kotlin compiler's .kotlin/ caches", 21 Dec 2026).
# Nor review rounds and PR bookkeeping; CI's own markers are cut from the words that stay (the launcher's card
# showed "Review fixes for PRs 41 and 42 [skip ci]", 23 Dec 2026).
skip='^(CI|Docs|Merge|Ignore|Lint|Checks|Tests?|Build|Revert)\b|^Check:|[Rr]eview fixes|\bPRs? #?[0-9]|WHATS-NEW'
tidy() { sed -E -e 's/ *\[(skip ci|ci skip|no ci|skip actions|actions skip)\]//g' -e 's/[[:space:]]+$//'; }
PREV="$(gh release download "${RELEASE_TAG:-preview}" -p update.json -O - 2>/dev/null |
  python3 -c 'import json, sys; print(json.load(sys.stdin).get("commit", ""))' 2>/dev/null)"
SINCE=0
if [ -n "$PREV" ]; then
  SINCE="$(gh api "repos/$GH_REPO/compare/$PREV...$GITHUB_SHA" --jq '.commits[].commit.message | split("\n")[0]' 2>/dev/null |
    tidy | grep -v -E "$skip" | wc -l | tr -d ' ')"
fi
WANT=$(( SINCE > 4 ? SINCE : 4 ))
WANT=$(( WANT > 6 ? 6 : WANT ))
NOTES="$(gh api "repos/$GH_REPO/commits?sha=$GITHUB_SHA&per_page=40" --jq '.[].commit.message | split("\n")[0]' 2>/dev/null |
  tidy | grep -v -E "$skip" | head -n "$WANT" | paste -sd '\n' | sed -e 's/$/;/' -e '$ s/;$//' | paste -sd ' ')"
if [ -z "$NOTES" ]; then
  NOTES="$(git log -1 --format=%s | tidy)"
  echo "$NOTES" | grep -q -E "$skip" && NOTES="Behind-the-scenes fixes."
fi
printf '%s' "$NOTES"
