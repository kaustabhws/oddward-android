# Build Oddward on a new laptop

This repository contains the complete Android source, original Gradle wrapper, fonts/photos/logo, imported glass code with license notices, and public API test fixtures. No sibling repository is needed to build or run unit tests. The app calls the separately deployed [Oddward backend](https://github.com/kaustabhws/oddward-backend).

## Prerequisites

- Install JDK 21 and set `JAVA_HOME` to that installation.
- Install Android Studio/Android SDK with Android platform 36 and Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK directory, or let Android Studio create ignored `local.properties` with `sdk.dir`.
- Use the committed Gradle wrapper (8.13); dependencies download on the first build. Python 3.11+ is needed only for the optional source checker.

## Clone and configure

```sh
git clone https://github.com/kaustabhws/oddward-android.git
cd oddward-android
```

1. Copy `auth.properties.example` to `auth.properties` in the repository root. Set `API_BASE_URL` to your HTTPS Worker base URL, ending in `/`. The existing testing endpoint is `https://oddward-api-staging.nulldevstudio.workers.dev/`. Set `GOOGLE_WEB_CLIENT_ID` to the matching Firebase project's **Web OAuth client ID**. For maps, set `MAPBOX_ACCESS_TOKEN` to a public `pk.` token from your Mapbox account; never use an `sk.` secret token.
2. Register the Android package `com.oddward.app` in the same Firebase project. Download its Android configuration as `app/google-services.json`. A web client alone does not provide this file. Enable Google and Email/Password providers and complete the Firebase settings described in [README.md](README.md#account-configuration).
3. Run `./gradlew :app:signingReport` (Windows: `.\gradlew.bat :app:signingReport`). Register this laptop's debug SHA-1 and SHA-256 in Firebase, then download an updated `google-services.json` if needed.

The public API URL/client ID and Firebase Android configuration identify the project; they are still deliberately excluded from Git. Database URLs, service-account JSON, Worker secrets and passwords do not belong in this app. Keep private values in local/provider configuration only.

A different laptop normally generates a different debug signing key. To install over the currently installed debug app while preserving its data and certificate, transfer the existing debug keystore securely outside Git, or register the new certificate and use a separate test installation. The usual debug keystore is under the user's `.android/debug.keystore`. Never commit it or a production signing key.

## Build and check

Windows PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug --console=plain
python tools/check_foundation.py
```

macOS/Linux:

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug --console=plain
python3 tools/check_foundation.py
```

Milestone 6 adds the public Mapbox token above. The Mapbox Maven repository and pinned NDK-27 SDK/Compose libraries are configured; no secret download token is needed for these artifacts. Missing token leaves a recoverable map/list state. Location is optional; map viewports go to the API and map tiles load from Mapbox. Configure your backend through migration 0007 with reviewed public map positions. No database/Mapbox secret belongs in Android.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Device tests compile with the command above; running them requires a connected authorized device or emulator and `:app:connectedDebugAndroidTest`.

Builds and fake-based unit tests also work without `auth.properties` or `google-services.json`; real sign-in intentionally stays unavailable until you add them. Normal builds use bundled assets and glass code. Do not run asset-fetch/import tools for ordinary setup. If the separate Convx reference is available as a sibling `Convx/`, the source checker additionally compares it; otherwise it verifies all 28 bundled glass hashes. The imported files preserve exact bytes through `.gitattributes` so integrity checks also work after cloning on another OS.

## Before public distribution

Read [BEFORE_PUBLIC_RELEASE.md](BEFORE_PUBLIC_RELEASE.md): publish the three real policy pages and disable the staging bypass before any public beta/release. See [glass attribution and license obligations](core/designsystem/GLASS.md#license-notices). This repository does not contain production signing credentials.


## Internal release APK for device testing

This uses the real `release` variant: non-debuggable, R8 optimized and resource-shrunk, with the unchanged `com.oddward.app` application ID. It is an internal staging test artifact, not a public-production release.

The local `signing.properties` contains `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. The current reusable test certificate is in `internal-test.keystore`. Both files are ignored; keep a secure backup outside Git to preserve Firebase fingerprints across laptops/builds. Never regenerate the key just to rebuild, and never use this temporary key for Play publication.

With Firebase, the public Mapbox token and the staging API configured as above, run:

```powershell
.\gradlew.bat :app:assembleRelease '-Poddward.internalTesting=true'
```

Output: `app/build/outputs/apk/release/app-release.apk`. Register this certificate's SHA-1 and SHA-256 under the existing Firebase **Android** app. It has a different certificate from debug, so Android cannot install it over the debug app; uninstalling debug erases its local app data. Account records remain on the server. Do not uninstall automatically.

The `oddward.internalTesting` flag defaults to false. Opting in is restricted at build time to the exact Oddward staging API origin. It permits only the server-declared staging policy test mode; it does not bypass Firebase identity, server validation, ownership or abuse controls. Ordinary releases continue to reject the staging policy bypass. Public release still requires the policy checklist and a real production signing key.


Map distance now starts at 5 km. Map area explicitly removes the radius while retaining visible-viewport bounds. This preference is in the in-memory map session and resets to its default for a new session/account.

## Offline source (0.7.0)

Gradle resolves pinned Room 2.8.4, WorkManager 2.12.0 and KSP 2.3.9. The first JVM persistence tests also download Robolectric's API 28 test runtime. Room schema snapshots under `app/schemas/` are source artifacts: keep them for future migrations; do not enable destructive migration fallback. App-private Room/WorkManager databases and offline media are runtime data, excluded from backup and Git. There is no additional environment variable or encryption-key file to configure.

Use a matching logged-in account, create/download a list while connected, then verify airplane mode and restart before relying on offline travel content. Pending/review state is visible in Downloads & sync. Removing a device download preserves its cloud list. No basemap tiles are included. Android source publication is a separate explicit founder action.
