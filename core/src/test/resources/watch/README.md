# Watch here test films

Made for these tests on 22 Dec 2026 with FFmpeg from its own test pattern (`testsrc2`) and sine tones: nothing
recorded, nobody else's work.

- `h264-aac.mkv`: 8 s, 128x72, 24 fps H.264 with B-frames (`libx264 -preset medium -bf 3 -g 48 -crf 45`), AAC mono
  440 Hz, language eng.
- `hevc-dts-eac3.mkv`: 8 s, 128x72, 23.976 fps HEVC Main 10 with B-frames and open GOPs (`libx265 bframes=4
  keyint=48 crf=45`), DTS stereo 300 Hz (the default sound), E-AC-3 stereo 500 Hz, language fre.
- `hdr10-aac-ac3.mkv`: 4 s, 128x72, 24 fps HEVC Main 10 tagged HDR10 (`libx265 crf=45 keyint=48 bframes=3
  colorprim=bt2020 transfer=smpte2084 colormatrix=bt2020nc hdr10=1`), AAC mono 440 Hz (language eng, the default) and
  AC-3 stereo 660 Hz (language fre). Made on 23 Dec 2026 the same way.
