# Editions

Two editions are built from the same code (`app/build.gradle.kts`, product flavours):

| | GitHub edition (`github`) | Play edition (`play`) |
|---|---|---|
| Package | `com.prismtv.tv` | `com.prismtv.tv.play` |
| Who | Trung and his friends (sideloaded with Downloader) | Google Play, later |
| Updates | Settings › System › Software update, from this repository's `stable` release (and `preview` with Preview builds on) | Google Play |
| Install permission | `REQUEST_INSTALL_PACKAGES` (only to install its own updates) | none |

CI builds both on every push: the GitHub edition's APKs (published when signed with the permanent key,
docs/release-signing.md) and the Play edition's bundle (`.aab`, kept with the run, never published).
