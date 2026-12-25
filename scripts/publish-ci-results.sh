#!/usr/bin/env bash
# Publishes a folder of CI output (screenshots, logs) to the `ci-results` branch.
# Usage: publish-ci-results.sh <source-dir> <destination-path-in-branch>
#
# The branch keeps only its newest state (Trung's pick, 23 Dec 2026, to save GitHub space): every folder stays at
# its latest (each branch's pictures, every version's R8 mapping), but each publish replaces the branch with one
# commit that has no parent, so old runs' pictures are no longer kept in its history. A push that finds the branch
# moved since it was read (another job published) reads it again and puts this folder on top of that.
set -euo pipefail
SRC="$1"
DEST="$2"
BRANCH=ci-results
[ -d "$SRC" ] || { echo "nothing to publish ($SRC missing)"; exit 0; }
WORK="$(mktemp -d)"
git -C "$WORK" init -q
git -C "$WORK" config user.name "github-actions[bot]"
git -C "$WORK" config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git -C "$WORK" remote add origin "https://x-access-token:${GITHUB_TOKEN}@github.com/${GITHUB_REPOSITORY}.git"
for i in 1 2 3 4 5 6; do
  # the branch as it is now (empty when there is none yet)
  rm -rf "${WORK:?}"/* 2>/dev/null || true
  if git -C "$WORK" fetch -q --depth 1 origin "$BRANCH" 2>/dev/null; then
    TIP="$(git -C "$WORK" rev-parse FETCH_HEAD)"
    git -C "$WORK" checkout -q -f -B work FETCH_HEAD
  else
    TIP=""
    git -C "$WORK" checkout -q -f --orphan "work$i"
    git -C "$WORK" rm -rq --cached . 2>/dev/null || true
  fi
  rm -rf "${WORK:?}/$DEST"
  mkdir -p "$WORK/$DEST"
  cp -r "$SRC"/. "$WORK/$DEST/"
  echo "${GITHUB_SHA}" > "$WORK/$DEST/COMMIT"
  git -C "$WORK" add -A
  TREE="$(git -C "$WORK" write-tree)"
  NEW="$(git -C "$WORK" commit-tree "$TREE" -m "CI results: $DEST @ ${GITHUB_SHA::7} (newest state only)")"
  # replaces the branch only if it is still what was read: another job's publish is never lost
  if git -C "$WORK" push -q --force-with-lease="refs/heads/$BRANCH:$TIP" origin "$NEW:refs/heads/$BRANCH"; then
    echo "published to $BRANCH:$DEST"
    exit 0
  fi
  echo "the branch moved while publishing: reading it again" >&2
  sleep $((i * 3))
done
echo "publish failed" >&2
exit 1
