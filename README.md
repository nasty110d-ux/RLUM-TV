# LUMTV

LUMTV is an Android OTT streaming and offline download application built with Kotlin, Jetpack Compose, and Material Design 3. It combines movie and web series discovery, personalized recommendations, a modular Vega Smart Provider Manager, Nxsha streaming integration, Media3 playback, and background downloads inside a dark Obsidian Black, Deep Burgundy, Ruby Crimson, and Pearl White interface.

---

## Main Features

- **Home Discovery & Personalized Recommendations:** Dynamic hero spotlight carousel, Continue Watching rail, genre browsing, and adaptive suggestion rows (`Because You Watched`, `Suggested Movies`, `Suggested Series`, and `Fresh New Releases`) weighted by watch history, watchlist, recency, and Hindi audio preferences.
- **Vega Smart Provider Manager:** Dedicated provider management screen accessible from Settings with compact expandable provider cards, independent Streaming and Downloading switches, curated top selective providers prioritizing multi-resolution (`480p` / `720p` / `1080p` / `4K`) and Hindi dual-audio sources, individual health checks, automatic cooldown handling, and manual retry controls.
- **Smart Multi-Source Search:** Search across all enabled providers or filter into a single selected provider, with debounced queries, cancellation of stale requests, and collapsible unavailable provider sections.
- **Unified Source Selection & Auto-Failover:** Separate **Streaming** and **Downloads** tabs on Movie/Series details showing real verified audio tracks and resolutions, with automatic fallback to healthy compatible sources while preserving playback progress and audio preferences.
- **Media3 ExoPlayer & Offline Downloads:** Built-in ExoPlayer supporting HLS/DASH/MP4 playback, audio/resolution selection, subtitle support, Picture-in-Picture (PiP), and WorkManager-backed background downloads (downloads route exclusively through Vega providers).
- **Watchlist, Watch History & Guest Mode:** Save titles to My List and resume playback across sessions using local Room/DataStore storage or optional Google Sign-In with Firebase Firestore sync.

---

## Existing Integrations

- **Catalog & Metadata Discovery:** TMDB / Cinemeta / TVmaze / AniList metadata adapters via Retrofit, OkHttp, and Moshi.
- **Vega Providers (`Zenda-Cross` ecosystem):** Isolated QuickJS (`quickjs-kt`) and Jsoup runtime for provider discovery, streaming, and direct downloading.
- **Nxsha Embed Streaming:** Independent Nxsha streaming integration with multi-language audio priority and server fallback.
- **Firebase & Google Sign-In:** Firebase Authentication (`firebase-auth`), Cloud Firestore (`firebase-firestore`), and Android Jetpack Credential Manager (`androidx.credentials` + `googleid`).
- **Media & Local Persistence:** AndroidX Media3 ExoPlayer (`1.5.1`), WorkManager (`2.10.0`), Room (`2.7.0`), DataStore Preferences (`1.1.7`), and Coil (`2.7.0`).

---

## Download & Install the Debug APK

### Option 1: Latest GitHub Release (Direct Download)
1. Open the **Releases** section on the right side of this GitHub repository.
2. Locate the **Latest** release (tagged `debug-apk-build-<run>-<attempt>`).
3. Under **Assets**, download the file named `<repository-name>-debug-build-<run-number>.apk`.

### Option 2: GitHub Actions Artifact (Backup Download)
1. Open the **Actions** tab at the top of this GitHub repository.
2. Click the latest completed **Build and Release Debug APK** workflow run.
3. Scroll down to the **Artifacts** section and download **`app-debug-apk`** (extract the ZIP to obtain `app-debug.apk`).

### Installing on an Android Device
1. Transfer or download the `.apk` file onto your Android device (Android 7.0 / API 24 or newer).
2. Tap the `.apk` file to open the Android package installer.
3. If prompted, allow installation from unknown sources for your browser or file manager.
4. Tap **Install** and launch **LUMTV**.

> **Note:** GitHub Actions debug APKs are signed with a temporary debug certificate for testing and preview purposes only. They are not Google Play production builds.

---

## System Requirements

### Android Device
- **Minimum Android Version:** Android 7.0 (API 24)
- **Target / Compile SDK:** Android 16 (API 36)
- **Application ID:** `com.aistudio.lumtv.xacjho`

### Local Development Environment
- **JDK:** Temurin / OpenJDK **17** or newer
- **Gradle:** **9.3.1** (installed on `PATH`)
- **Android Gradle Plugin (AGP):** **9.1.1**
- **Kotlin:** **2.4.21**
- **Android SDK:** Build Tools & Platform SDK 36

---

## Building Locally

1. Clone this repository:
   ```bash
   git clone <your-repository-url>
   cd <repository-folder>
   ```
2. *(Optional)* Copy `.env.example` to `.env` if you want to supply optional third-party API keys (such as `TMDB_API_KEY` or `OMDB_API_KEY`). Do **not** commit `.env`.
3. Ensure a debug keystore exists at `./debug.keystore` (matching `app/build.gradle.kts`'s `debugConfig` signing configuration):
   ```bash
   keytool -genkeypair -v \
     -keystore ./debug.keystore \
     -storepass android \
     -alias androiddebugkey \
     -keypass android \
     -keyalg RSA \
     -keysize 2048 \
     -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```
4. Build the Debug APK from the repository root using Gradle `9.3.1` directly (do not use `./gradlew`):
   ```bash
   gradle :app:assembleDebug --stacktrace --no-daemon
   ```
5. The compiled APK will be generated at:
   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```

---

## Google Sign-In & Firebase Configuration

LUMTV integrates Firebase Authentication, Cloud Firestore, and Google Sign-In via Jetpack Credential Manager for application ID `com.aistudio.lumtv.xacjho`.

- **Guest Mode Works Out of the Box:** Users can tap **Continue as Guest** to browse, stream, download, and maintain a local Watchlist and Continue Watching history without signing in.
- **Important Limitation for CI-Built Debug APKs:** The GitHub Actions workflow generates a **fresh temporary debug keystore** on every runner, so the APK's **SHA-1** and **SHA-256** signing fingerprints change with every CI build. In addition, the repository's current `app/google-services.json` contains placeholder project values (`project_id: "remixed-project-id"`).
- **Enabling Google Sign-In on Your Own Build:**
  1. Create or open a Firebase project and add an Android app with package name `com.aistudio.lumtv.xacjho`.
  2. Register the **SHA-1** and **SHA-256** fingerprints of a **stable** debug or release keystore in **Firebase Console → Project Settings → Your Apps** (and ensure the corresponding OAuth Web Client ID is enabled in Google Cloud Console).
  3. Replace `app/google-services.json` locally with your project's downloaded configuration file before building with that stable keystore.

---

## Troubleshooting & Security

- **"App not installed" / signature conflict:** Because each GitHub Actions run uses a new temporary debug keystore, uninstall any previously installed CI debug build before installing a newer CI debug APK.
- **GitHub Release did not publish:** The workflow uploads the backup **`app-debug-apk`** Actions artifact before attempting to publish a GitHub Release. Even if release publishing fails (for example due to repository workflow permissions), the APK remains downloadable from the **Actions** run's **Artifacts** tab.
- **Secrets & Keystores:** Never commit `debug.keystore`, production keystores (`.jks`), `.env` files, or private API credentials to Git. The `.gitignore` file excludes `.env` and `debug.keystore`, and the CI workflow generates its temporary debug keystore strictly at runtime without caching or uploading it.
