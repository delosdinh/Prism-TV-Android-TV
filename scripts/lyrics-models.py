#!/usr/bin/env python3
"""The lyrics translator's models: Firefox's own (Mozilla, MPL-2.0), one for each pair of languages.

  python3 -I scripts/lyrics-models.py table           writes the app's list of them again from what Mozilla has now
                                                      (core/src/main/resources/lyrics/models.txt; by hand, rarely)
  python3 -I scripts/lyrics-models.py missing HAVE    the files the list names that HAVE (a file of names) hasn't
  python3 -I scripts/lyrics-models.py make NAME OUT   makes OUT/NAME ("en-vi-3.0.zip") from Mozilla's files

Prism TV serves them from this repository's "lyrics-models" release, not from Mozilla's servers (their use there is
Firefox's). Each file's SHA-256 in the list is the one Mozilla gives for it: checked here, and by the box again.
"""
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
TABLE = ROOT / "core/src/main/resources/lyrics/models.txt"
API = "https://firefox.settings.services.mozilla.com/v1/"
RECORDS = API + "buckets/main/collections/translations-models-v2/records"
TARGETS = ["vi", "de", "es", "fr", "it", "pt", "ru", "zh-Hans", "ja", "ko"]
FILES = ["model", "vocab", "srcvocab", "trgvocab"]


def fetch(url):
    return subprocess.run(["curl", "-sSfL", "--retry", "4", "-m", "300", url], check=True, capture_output=True).stdout


def records():
    return json.loads(fetch(RECORDS))["data"]


def version(v):
    m = re.fullmatch(r"(\d+)\.(\d+)(.*)", v)
    return (int(m[1]), int(m[2]), not m[3], m[3])  # 3.0 is newer than 3.0a1


def table():
    found = records()
    source = (ROOT / "native/translate/src/lib.rs").read_text()
    heard = [c for l in re.findall(r'\(Lang::\w+, "(\w+)"\)', source) for c in (["zh-Hans", "zh-Hant"] if l == "zh" else [l])]
    out = [
        "# Firefox's translation models (Mozilla, MPL-2.0): pair, version, megabytes to fetch, each file's SHA-256.",
        "# Made by scripts/lyrics-models.py table.",
    ]
    for a, b in [("en", t) for t in TARGETS] + [(s, "en") for s in heard if s != "en"]:
        of = [r for r in found if r["sourceLanguage"] == a and r["targetLanguage"] == b and r["fileType"] in FILES]
        newest = max((r["version"] for r in of), key=version)
        of = sorted((r for r in of if r["version"] == newest), key=lambda r: FILES.index(r["fileType"]))
        size = round(sum(r["attachment"]["size"] for r in of) / 1e6)
        out.append(" ".join([f"{a}-{b}", newest, str(size)] + [f"{r['fileType']}={r['decompressedHash']}" for r in of]))
    TABLE.parent.mkdir(parents=True, exist_ok=True)
    TABLE.write_text("\n".join(out) + "\n")
    print(len(out) - 2, "models")


def listed():
    rows = [l.split() for l in TABLE.read_text().splitlines() if l and not l.startswith("#")]
    return {f"{r[0]}-{r[1]}.zip": dict(f.split("=") for f in r[3:]) for r in rows}


def make(name, out):
    base = json.loads(fetch(API))["capabilities"]["attachments"]["base_url"]
    by_hash = {r["decompressedHash"]: r for r in records()}
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(pathlib.Path(out) / name, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for kind, want in listed()[name].items():
            packed = pathlib.Path(tmp) / f"{kind}.zst"
            plain = pathlib.Path(tmp) / kind
            packed.write_bytes(fetch(base + by_hash[want]["attachment"]["location"]))
            subprocess.run(["zstd", "-q", "-d", str(packed), "-o", str(plain)], check=True)
            if hashlib.sha256(plain.read_bytes()).hexdigest() != want:
                raise SystemExit(f"{name}: {kind} isn't the file the list names")
            z.write(plain, kind)


if __name__ == "__main__":
    if sys.argv[1:] == ["table"]:
        table()
    elif len(sys.argv) == 3 and sys.argv[1] == "missing":
        have = set(pathlib.Path(sys.argv[2]).read_text().split())
        print("\n".join(n for n in listed() if n not in have))
    elif len(sys.argv) == 4 and sys.argv[1] == "make":
        make(sys.argv[2], sys.argv[3])
    else:
        raise SystemExit(__doc__)
