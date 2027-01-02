# Editions

Two editions are built from the same code (`app/build.gradle.kts`, product flavours):

| | GitHub edition (`github`) | Play edition (`play`) |
|---|---|---|
| Package | `com.prismtv.tv` | `com.prismtv.tv.play` |
| Who | Trung and his friends (sideloaded with Downloader) | Google Play, later |
| Updates | Settings › System › Software update, from this repository's `stable` release (and `preview` with Preview builds on) | Google Play |
| Install permission | `REQUEST_INSTALL_PACKAGES` (only to install its own updates) | none |
| Music and photos on the box | `READ_MEDIA_AUDIO`, `READ_MEDIA_IMAGES` (`READ_EXTERNAL_STORAGE` up to Android 12) | the same; Google Play asks for a declaration of why an app reads all photos, to be made before publishing |

CI builds both on every push: the GitHub edition's APKs (published when signed with the permanent key,
docs/release-signing.md) and the Play edition's bundle (`.aab`, kept with the run, never published).
