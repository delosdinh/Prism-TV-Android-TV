# Prism TV's Dolby Vision library (native/dovi)

`libprismdovi.so` (built by CI from `native/dovi`, MIT) plays Dolby Vision profile 7 as 8.1. It is built from:

- **dolby_vision** (libdovi) 3.4.0 by quietvoid, MIT: `libdovi-MIT.txt`.
- Rust crates under permissive licences: bitvec, bitvec_helpers, bytes, combine, funty, radium, tap, wyz (MIT);
  anyhow, cfg-if, crc, crc-catalog, jni, jni-sys, log, thiserror, cesu8, bitstream-io, no_std_io2 (MIT or Apache-2.0);
  memchr (Unlicense or MIT); tinyvec (Zlib, Apache-2.0 or MIT).

The crate's tests use two RPU samples from quietvoid's dovi_tool (MIT): `native/dovi/tests/data/NOTICE.md`.
