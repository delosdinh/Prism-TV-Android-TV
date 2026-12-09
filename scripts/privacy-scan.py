#!/usr/bin/env python3
"""Fails when the repository holds what must never be public (CLAUDE.md, "Never in this repository").

- Names that must not appear: compared by SHA-256 of each word and each pair of words (lower case), against
  scripts/forbidden.sha256, so the names themselves are written nowhere.
- Secrets: private keys, keystores, GitHub and Google keys, and 32-hex API keys after a key-like name.
Prints only the file and line of a find, never the text. Usage: privacy-scan.py [root]
"""
import hashlib
import os
import re
import subprocess
import sys

ROOT = sys.argv[1] if len(sys.argv) > 1 else "."
HERE = os.path.dirname(os.path.abspath(__file__))
with open(os.path.join(HERE, "forbidden.sha256"), encoding="utf-8") as fh:
    FORBIDDEN = {line.strip() for line in fh if line.strip()}

SECRETS = [
    ("private key", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |ENCRYPTED )?PRIVATE KEY-----")),
    ("GitHub token", re.compile(r"\b(?:ghp|gho|ghs|ghu|github_pat)_[A-Za-z0-9_]{20,}")),
    ("Google API key", re.compile(r"\bAIza[0-9A-Za-z_\-]{35}\b")),
    ("API key", re.compile(r"(?i)(?:api[_-]?key|client[_-]?id|client[_-]?secret|app[_-]?id)\s*[=:]\s*[\"']?[0-9a-f]{32,64}\b")),
]
BINARY_SECRETS = (".p12", ".jks", ".keystore", ".pem")
WORD = re.compile(r"[a-z0-9]+")


def files():
    out = subprocess.run(["git", "-C", ROOT, "ls-files", "-z"], capture_output=True, check=True).stdout
    return [f for f in out.decode().split("\0") if f]


def sha(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def main():
    found = 0
    for name in files():
        path = os.path.join(ROOT, name)
        if name.lower().endswith(BINARY_SECRETS):
            print(f"{name}: a key file must never be committed")
            found += 1
            continue
        try:
            with open(path, encoding="utf-8") as fh:
                lines = fh.read().split("\n")
        except (UnicodeDecodeError, OSError):
            continue
        for n, line in enumerate(lines, 1):
            words = WORD.findall(line.lower())
            grams = words + [a + " " + b for a, b in zip(words, words[1:])]
            if any(sha(g) in FORBIDDEN for g in grams):
                print(f"{name}:{n}: a name that must not appear in this repository")
                found += 1
            for kind, rx in SECRETS:
                if rx.search(line):
                    print(f"{name}:{n}: looks like a {kind}")
                    found += 1
    if found:
        print(f"{found} finding(s): remove them before this is pushed.")
        return 1
    print("privacy scan: clean")
    return 0


if __name__ == "__main__":
    sys.exit(main())
