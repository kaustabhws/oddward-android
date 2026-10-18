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

1. Copy `auth.properties.example` to `auth.properties` in the repository root. Set `API_BASE_URL` to your HTTPS Worker base URL, ending in `/`. The existing testing endpoint is `https://oddward-api-staging.nulldevstudio.workers.dev/`. Set `GOOGLE_WEB_CLIENT_ID` to the matching Firebase project's **Web OAuth client ID**.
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

Milestone 4 uses the existing API URL and Firebase configuration; no additional environment variables or Maps key are needed. Location is optional and approximate, matched locally against the supported Guwahati region. Configure the matching backend with migrations through 0005 and a published catalogue if using your own environment.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Device tests compile with the command above; running them requires a connected authorized device or emulator and `:app:connectedDebugAndroidTest`.

Builds and fake-based unit tests also work without `auth.properties` or `google-services.json`; real sign-in intentionally stays unavailable until you add them. Normal builds use bundled assets and glass code. Do not run asset-fetch/import tools for ordinary setup. If the separate Convx reference is available as a sibling `Convx/`, the source checker additionally compares it; otherwise it verifies all 28 bundled glass hashes. The imported files preserve exact bytes through `.gitattributes` so integrity checks also work after cloning on another OS.

## Before public distribution

Read [BEFORE_PUBLIC_RELEASE.md](BEFORE_PUBLIC_RELEASE.md): publish the three real policy pages and disable the staging bypass before any public beta/release. See [glass attribution and license obligations](core/designsystem/GLASS.md#license-notices). This repository does not contain production signing credentials.
