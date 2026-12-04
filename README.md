# partEB V2

Rewrite of the banda sheet-music app. What it does: [functional specification](partEB%20V2%20–%20Functional%20specification.md).
The authoring tool and the server side live in `../partEB-authoring` (GitHub `partEB-web`).

| Folder | Content |
| --- | --- |
| `android/` | Tablet app, Kotlin + Jetpack Compose, `com.eb19.parteb2` (installs next to V1 `com.eb19.parteb`) |
| `tools/` | Test helpers (e.g. a fake tablet for LAN tests) |
| `docs/samples/` | Real manifests (v44): `server_manifest.json` is the library folder's, `manifest-v44-…` an old-style export |

## Library sources

Every source has the library folder layout: `manifest.json` plus the PDFs at the paths the manifest gives (`path`).
A tablet downloads `base URL + path` (each segment URL-encoded) and stores PDFs by sha256.
Sources: the Internet server (live library folder, read-only), a phone serving an unzipped export, or a ZIP file.

## Build and install

Needs the Android SDK in `~/Android/Sdk` (`android/local.properties`) and a JDK 17+; Android Studio's own works:

```sh
cd android
export JAVA_HOME=/snap/android-studio/current/jbr
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Versions: Gradle 9.9, Android Gradle plugin 9.5 (built-in Kotlin), Kotlin 2.5, compileSdk 37.2, targetSdk 36, minSdk 26.
