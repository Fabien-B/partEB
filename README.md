# partEB V2

Rewrite of the banda sheet-music app. What it does: [functional specification](partEB%20V2%20–%20Functional%20specification.md).
The authoring tool and the server side live in `../partEB-authoring` (GitHub `partEB-web`).

| Folder | Content |
| --- | --- |
| `android/` | Tablet app, Kotlin + Jetpack Compose, `com.eb19.parteb`, named PartEB: installs as an update over V1 (0.2.6) |
| `tools/` | Test helpers (e.g. a fake tablet for LAN tests) |
| `docs/samples/` | Real manifests (v44): `server_manifest.json` is the library folder's, `manifest-v44-…` an old-style export |

## Library sources

Every source has the library folder layout: `manifest.json` plus the PDFs at the paths the manifest gives (`path`).
A tablet downloads `base URL + path` (each segment URL-encoded) and stores PDFs by sha256.
Sources: the Internet server (live library folder, read-only), a phone serving an unzipped export, or a ZIP file.

## Tablet app: what works (Dec 2026)

- Library: catalogue sync from the server (`library.php/`) or a phone (any static server of an unzipped export);
  two addresses, the second used when the first does not answer;
  checks with ETag, PDFs verified by sha256 and stored once; ZIP import (offline); sync choices (carnets, songs outside the carnets (off by default), my instrument or all,
  B&W or colour) and download on request (part, song, carnet, set list); parts not on the tablet are greyed out.
- Browsing: carnets, A–Z, search (title or number, accents ignored), set lists (create, add, reorder, rename, delete;
  the ones published with the library are read-only and can be copied),
  songs already played.
- Part choice: the spec's resolution order (`model/Resolve.kt`, unit-tested), questions when ambiguous; the other voices are in the bottom bar.
- Viewer: Android PdfRenderer, pages rendered once at screen size (about 60 ms on the Go 7) and the next one in advance;
  tap left/right or keys (pedals, page buttons) to turn; pinch zoom; rotation; per-song memory (part, rotation, zoom)
  reset when the PDF changes; screen kept on; local voices (own PDF as an extra part); local songs (not in the library, on this device only: added from a search with no result or the "Hors carnets" / "Morceaux locaux" tabs; never sent to the group).
- LAN group (`model/Group.kt`, unit-tested; `data/GroupLink.kt`): JSON over UDP on port 47319, no server and no
  connection; runs only while the app is in front. Messages to everyone are broadcast and also sent directly to each
  known device (Wi-Fi broadcasts get lost). Devices list (chefs first, connected / reconnexion / en veille); a chef
  (after a confirmation) sends a song (opened at once) or a set list (saved as a copy), acknowledged and repeated
  until received; late devices get the session song as a banner; a device updating from a phone shares that
  address ("Utiliser"). `tools/fake_tablets.py` simulates devices from a laptop on the same Wi-Fi.
- Not yet: "report an issue", annotations.

Test against a local copy: in `../partEB-authoring`, `LIBRARY_ROOT=<unzipped export> PARTEB_READ_PASSWORD=… php -S 127.0.0.1:8766 router.php`,
then `adb reverse tcp:8766 tcp:8766` and use `http://127.0.0.1:8766/library.php/` as the address on the tablet.

## Build and install

Needs the Android SDK in `~/Android/Sdk` (`android/local.properties`) and a JDK 17+; Android Studio's own works:

```sh
cd android
export JAVA_HOME=/snap/android-studio/current/jbr
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk   # the APK to hand out
```

Signing: release builds use the debug key of this laptop (`~/.android/debug.keystore`), the key V1 was signed
with. Keep a backup of that file: without it, a new version can no longer install over the one on the tablets
(they would have to uninstall first). Each release needs a higher `versionCode` (8 for 2.0.0).
Nothing from V1 is carried over: after the update, each device starts at the welcome screen.

Versions: Gradle 9.9, Android Gradle plugin 9.5 (built-in Kotlin), Kotlin 2.5, compileSdk 37.2, targetSdk 36, minSdk 26.
