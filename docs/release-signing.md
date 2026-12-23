# Release signing: the key for the friends' build

Every Prism TV build that is published is signed with one permanent key. Android installs an update over an
installed Prism TV only when both are signed with the same key, so this key must never change. Prism TV uses the
**same key as Prism TV Launcher**: two secrets in this repository hold it.

Until both secrets are set, every build is a test build signed with a throwaway key, and nothing is published.

## 1. Get the two key files

You have them from the launcher: `prism.p12` and the text of `prism-p12-password.txt`. They are in the
launcher repository's draft release **"Prism TV signing key (private, never publish or delete)"** (download both;
do not publish, edit or delete the draft), or in your own safe copy.

Keep them private. Anyone with both can sign apps as Prism TV.

## 2. Turn the key file into text

**Windows (PowerShell)**, in the folder the files are in:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("prism.p12")) | Set-Clipboard
```

(macOS: `base64 -i prism.p12 | pbcopy`.)

## 3. Add two repository secrets

1. On GitHub, this repository: **Settings › Secrets and variables › Actions › New repository secret**.
2. Name `PRISM_KEYSTORE_B64`, value: paste from step 2. **Add secret**.
3. New repository secret again. Name `PRISM_KEYSTORE_PASSWORD`, value: the text in `prism-p12-password.txt`,
   exactly, with no extra space or new line.

## 4. Check it worked

Open **Actions**, the next run of **Android CI** (or **Run workflow**). In **Build APKs and Play bundle**, the
**Signing key** step says `Permanent Prism TV key from the repository secrets, certificate SHA-256 …`: the same
fingerprint the launcher's runs show. `scripts/signing-key.sh` checks that itself: a key whose certificate is not
the launcher's (`5dd96cd5…7512be`, public, as any APK shows it) is refused with an error, and the build stays a
test build. The **Publish release** job then puts the build up (docs/releasing.md).

Then delete the downloaded files (keep your safe copy).

## Installing and updating

- First install, with Downloader on the box:
  `https://github.com/delosdinh/Prism-TV-Android-TV/releases/download/stable/prismtv.apk`
  (previews: `.../download/preview/prismtv.apk`).
- After that Prism TV updates itself: Settings › System › Software update asks first, then installs. It follows
  the stable release, and the preview release too when **Preview builds** is on (docs/releasing.md).
- The repository variable `PREVIEW_BRANCHES` (Settings › Secrets and variables › Actions › Variables), when set,
  limits which branches publish previews. Unset: every branch but main does. main always publishes stable.
