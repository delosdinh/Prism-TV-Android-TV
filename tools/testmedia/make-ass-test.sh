#!/usr/bin/env bash
# Prism TV's ASS subtitle test video (tools/testmedia/ass-test.mkv), made here from nothing but ffmpeg's own test
# sources and ass-test.ass: 20 s of a dark gradient picture (H.264), silence (AAC, Japanese so Subtitles > Auto
# turns English on) and the ASS track (English, default), with four chapters (0, 5, 10 and 15 s: the player's chapter
# marks and its Previous / Next chapter buttons). CI plays it on the emulators (scripts/ci-screenshots.sh).
set -euo pipefail
cd "$(dirname "$0")"
chapters="$(mktemp)"
trap 'rm -f "$chapters"' EXIT
{
  echo ";FFMETADATA1"
  for n in 0 1 2 3; do
    printf '[CHAPTER]\nTIMEBASE=1/1000\nSTART=%d\nEND=%d\ntitle=Part %d\n' $((n * 5000)) $((n * 5000 + 5000)) $((n + 1))
  done
} > "$chapters"
ffmpeg -hide_banner -loglevel error -y \
  -f lavfi -i "gradients=s=1280x720:r=24:d=20:c0=0x101820:c1=0x304868:x0=0:y0=0:x1=1280:y1=720:speed=0.002" \
  -f lavfi -i "anullsrc=r=48000:cl=stereo" \
  -i ass-test.ass \
  -i "$chapters" \
  -map 0:v -map 1:a -map 2:s -map_chapters 3 -t 20 \
  -c:v libx264 -preset veryslow -crf 38 -pix_fmt yuv420p -g 48 \
  -c:a aac -b:a 32k -c:s ass \
  -metadata:s:a:0 language=jpn -metadata:s:s:0 language=eng -metadata:s:s:0 title="English (ASS)" \
  -disposition:s:0 default \
  ass-test.mkv
ls -l ass-test.mkv
