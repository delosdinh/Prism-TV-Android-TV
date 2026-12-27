#!/usr/bin/env bash
# Publishes a folder of CI output (screenshots, logs) to the `ci-results` branch.
# Usage: publish-ci-results.sh <source-dir> <destination-path-in-branch>
#
# The branch keeps only its newest state (Trung's pick, 23 Dec 2026, to save GitHub space): every folder stays at
# its latest (each branch's pictures, every version's R8 mapping), but each publish replaces the branch with one
# commit that has no parent, so old runs' pictures are no longer kept in its history. A push that finds the branch
# moved since it was read (another job published) reads it again and puts this folder on top of that.
#
# Only the branch's folder list is read, never its files: by 27 Dec 2026 it held about 19 GB of pictures, and a
# build job that checked all of it out once per publish (five times a build, never cleared) filled the runner's disk
# ("No space left on device", the 1.0.3 preview's builds). The new commit's tree is made in git's index: the folder
# is put in place of the old one there, and everything else stays as the branch had it, unread.
set -euo pipefail
SRC="$1"
DEST="${2%/}"
BRANCH=ci-results
[ -d "$SRC" ] || { echo "nothing to publish ($SRC missing)"; exit 0; }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
git -C "$WORK" init -q
git -C "$WORK" config user.name "github-actions[bot]"
git -C "$WORK" config user.email "41898282+github-actions[bot]@users.noreply.github.com"
REMOTE="${PUBLISH_REMOTE:-https://x-access-token:${GITHUB_TOKEN}@github.com/${GITHUB_REPOSITORY}.git}"
git -C "$WORK" remote add origin "$REMOTE"
for i in 1 2 3 4 5 6; do
  rm -f "$WORK/.git/index"
  rm -rf "${WORK:?}/$DEST"
  # the branch as it is now, without its files (empty when there is none yet)
  if git -C "$WORK" fetch -q --depth 1 --filter=blob:none origin "$BRANCH" 2>/dev/null; then
    TIP="$(git -C "$WORK" rev-parse FETCH_HEAD)"
    git -C "$WORK" read-tree FETCH_HEAD
    git -C "$WORK" rm -r -q -f --cached --ignore-unmatch -- "$DEST" > /dev/null
  else
    TIP=""
  fi
  mkdir -p "$WORK/$DEST"
  cp -r "$SRC"/. "$WORK/$DEST/"
  echo "${GITHUB_SHA}" > "$WORK/$DEST/COMMIT"
  # only this folder is added: the rest of the branch is in the index already and isn't in the working folder
  git -C "$WORK" add -f -- "$DEST"
  TREE="$(git -C "$WORK" write-tree --missing-ok)"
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
