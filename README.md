# CBSE Board Prep Hub 2027 — Android App

Official Android wrapper application for **[CBSE Class 12 Board Prep Hub 2027](https://examprep12th.netlify.app)**, packaged with Kotlin, AndroidX, Material 3, adaptive branding, offline resource caching, and automated GitHub Actions APK builds.

- **Application Name:** `CBSE Board Prep Hub 2027`
- **Package / Application ID:** `com.cbse.boardprephub2027`
- **Minimum SDK:** Android 8.0 (API 26)
- **Compile / Target SDK:** Android 15 (API 35)
- **Language / Build System:** Kotlin + Gradle Kotlin DSL

---

## Features

- **Preserves the Complete Study Hub Website:** Loads `https://examprep12th.netlify.app` directly with full support for all 7 modules (Dashboard & Schedule, NCERT Syllabus Tracker, 150 Flashcards, 45 Derivations & Equations, 125 PYQ Practice Quiz, Timed Mock Simulator, and Focus Ring & Tasks).
- **Persistent Study Progress:** Keeps `localStorage` (`domStorageEnabled`) and WebView state enabled across launches and device rotations without resetting user progress.
- **Backup Export & Import Support:**
  - **Export Backup:** Captures JSON backups generated via `Blob` URLs and saves them safely to `Downloads` via `MediaStore` (Android 10+) or the system Storage Access Framework (`CreateDocument` on Android 8–9) without requiring broad storage permissions.
  - **Import Backup:** Supports `<input type="file" accept=".json">` via `WebChromeClient.onShowFileChooser`.
- **Strongest Practical Offline Support:**
  - Mirrors visited `https://examprep12th.netlify.app` HTTPS `GET` resources into app-private cache (`OfflineCacheManager`) during normal online browsing.
  - Serves previously cached pages, stylesheets, scripts, and study banks when offline alongside an honest offline-mode banner.
  - Displays a native Material 3 offline/retry screen when uncached content cannot load and automatically retries when `ConnectivityManager.NetworkCallback` detects internet recovery.
- **Native Android Integration:**
  - Android 12+ compatible splash screen (`androidx.core:core-splashscreen`).
  - Adaptive & legacy launcher icons (`XII` academic crest branding).
  - Edge-to-edge layout with system bar & display cutout inset handling.
  - Rotation-safe configuration (`configChanges` + `WebView.saveState`/`restoreState`).
  - Smart Back navigation: WebView history -> return to Dashboard tab -> confirmation dialog if a Timed Mock is active -> double-back to exit.
- **Security Hardening:**
  - HTTPS-only (`usesCleartextTraffic="false"`, `network_security_config.xml`, `MIXED_CONTENT_NEVER_ALLOW`).
  - Strict URL allowlist (`UrlPolicy`) opening external links in Chrome Custom Tabs / external browser and blocking unsafe schemes (`javascript:`, `file:`, `content:`, `data:`).
  - Minimal permissions (`INTERNET` and `ACCESS_NETWORK_STATE` only).

---

## Project Structure

```text
.
├── .github/workflows/android-build.yml   # CI/CD workflow for tests, lint, debug & release APKs
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/cbse/boardprephub2027/
│       │   │   ├── MainActivity.kt
│       │   │   ├── offline/
│       │   │   │   ├── NetworkMonitor.kt
│       │   │   │   └── OfflineCacheManager.kt
│       │   │   └── web/
│       │   │       ├── BackupDownloadBridge.kt
│       │   │       ├── PrepHubWebChromeClient.kt
│       │   │       ├── PrepHubWebViewClient.kt
│       │   │       └── UrlPolicy.kt
│       │   └── res/                      # Layouts, themes, splash, adaptive & legacy icons
│       ├── test/                         # JVM unit tests (UrlPolicyTest, OfflineCacheManagerTest)
│       └── androidTest/                  # Instrumentation test
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
├── build.gradle.kts
├── gradle.properties
└── settings.gradle.kts
```

---

## Building Locally

### Prerequisites
- JDK 17
- Android SDK with Platform 35 (`platforms;android-35`) and Build Tools 35 (`build-tools;35.0.0`)

### Commands

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Run Android Lint
./gradlew lintDebug

# Build Debug APK
./gradlew assembleDebug
```

The generated debug APK will be located at:
`app/build/outputs/apk/debug/app-debug.apk`

On Windows PowerShell:
```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

---

## Automated GitHub Actions APK Builds & Downloading on Android

Every push to `main` (and manual trigger via **Actions → Android Build & APK Release → Run workflow**) runs `.github/workflows/android-build.yml`:

1. Runs unit tests (`testDebugUnitTest`) and Android Lint (`lintDebug`).
2. Builds `app-debug.apk` without requiring any signing secrets.
3. Uploads **`cbse-board-prep-hub-2027-debug-apk`** as a GitHub Actions artifact.

### Installing the APK on Your Android Phone
1. Open the repository on GitHub → **Actions** tab → click the latest successful **Android Build & APK Release** run.
2. Scroll to **Artifacts** and download **`cbse-board-prep-hub-2027-debug-apk`**.
3. Extract the downloaded `.zip` to get `app-debug.apk`.
4. Open `app-debug.apk` on your Android 8.0+ phone and allow **Install unknown apps** for your file manager/browser when prompted.

### Optional Signed Release APK Secrets
To enable signed release APK builds (`app-release.apk`) in GitHub Actions, add these four **Repository Secrets** under **Settings → Secrets and variables → Actions**:

| Secret Name | Description |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded `.jks` / `.keystore` signing file |
| `RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Signing key alias |
| `RELEASE_KEY_PASSWORD` | Key password |

Never commit `.jks` files or passwords into the repository.
