# Prism TV's lyrics translator (native/translate)

Settings › Music › Translate lyrics works on the box itself. `libprismtranslate.so` (built by CI from
`native/translate`, MIT), and the program `prism-translate` for the Kodi add-on, are built from:

- **fxtranslate** 0.5.1 by Greg Tatum (https://crates.io/crates/fxtranslate), **Mozilla Public License 2.0**:
  `MPL-2.0.txt`. Its source is on crates.io; `scripts/fetch-fxtranslate.sh` fetches it (its checksum pinned) and puts
  Prism TV's changes to three of its files on top, `native/translate/neon.patch`, under the same licence.
- **gemmology** by Serge Guelton, MIT: `gemmology-MIT.txt`; **xsimd**, BSD 3-clause: `xsimd-BSD-3.txt` (both come with
  fxtranslate).
- **whatlang** 0.16.4 by Serhii Potapov, MIT: `whatlang-MIT.txt`.
- Rust crates under permissive licences: bytes, combine (MIT); ahash, allocator-api2, cesu8, cfg-if, hashbrown, jni,
  jni-sys, log, memmap2, once_cell, thiserror (MIT or Apache-2.0); memchr (Unlicense or MIT); zerocopy (BSD, Apache-2.0
  or MIT).

`native/translate/src/words.txt` lists the 70 commonest words of each language (Prism TV's own count), counted in the
sentences of **Tatoeba** (https://tatoeba.org), CC BY 2.0 FR; no sentence of it is included.

The **translation models** are the ones Firefox translates pages with, made by Mozilla
(https://github.com/mozilla/translations), **Mozilla Public License 2.0**. They are not in the APK: the app fetches one
when a song first needs it, from this repository's `lyrics-models` release, where CI puts Mozilla's own files unchanged
(`scripts/lyrics-models.py`; the list with each file's SHA-256 is `core/src/main/resources/lyrics/models.txt`).
