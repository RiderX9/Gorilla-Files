# 🦍 Gorilla Files

A fast, offline-first native Android file manager built with Kotlin, Jetpack Compose, and Material Design 3.

## 📱 Screenshots

| Home | Search | Settings | Player |
|:---:|:---:|:---:|:---:|
| <img src="screenshots/home.jpg" width="200" alt="Home" /> | <img src="screenshots/search.jpg" width="200" alt="Search" /> | <img src="screenshots/settings.jpg" width="200" alt="Settings" /> | <img src="screenshots/player.jpg" width="200" alt="Player" /> |

## ✨ Features

* **Customizable Home Dashboard:** OneUI-style collapsible header with recent files, smart categories, storage & RAM summary, and utilities. Long-press and drag to reorder Home cards any way you like.
* **Smart Categories & Full-Text Search:** Instant browsing across Recent files, Images, Videos, Audio, Documents, Downloads, and Apps, backed by an offline Room FTS4 search index.
* **Storage & Memory Manager:** Visual storage breakdown, large & duplicate file finder, junk cleaner, leftover APK cleanup, and live RAM / running-apps monitor.
* **Apps & APK Installer:** Installed app manager with App/Data/Cache size breakdown (`StorageStatsManager`), APK export, and an in-app APK/APKM/XAPK installer with a requested-permissions inspector.
* **Built-in Audio Player (from Gorilla Music):** Media3/ExoPlayer playback ported from **Gorilla Music** with a blurred album-art backdrop, Apple-style track transitions, synced `.lrc` / embedded / online lyrics, audio output device picker, sleep timer, queue manager, and audio quality badge.
* **Built-in Media, Document & Code Viewers:**
  * **Photo & Video (from Gorilla Gallery):** Zoomable photo viewer and hardware-accelerated Media3 video player ported from **Gorilla Gallery** with Picture-in-Picture (PiP) and loop support.
  * **Documents & Text:** Built-in PDF and Office viewer (`docx`, `xlsx`, `pptx` via Apache POI) plus a text/code viewer & editor.
  * **Archives:** Inspect, extract, and compress `.zip` (with optional password protection), `.7z`, and `.tar.gz` archives, plus `.rar` extraction.
* **Encrypted Vault & App Lock:** Private Vault powered by Google Tink streaming encryption with Biometric or PIN unlock and configurable auto-lock (`Immediately`, `1 minute`, `5 minutes`), plus optional App Lock and Recents privacy cover.
* **Recycle Bin:** Safe file deletion with configurable retention (`7`, `14`, or `30` days).
* **Root Explorer (Optional):** Browse root directories and remount `/system` read-write via `libsu` on rooted devices.
* **Deep Personalization:**
  * `System`, `Light`, `Dark`, and `AMOLED` themes with `Adaptive` + 19 accent color presets.
  * 7 selectable font styles (`Default`, `System`, `Comic Sans`, `Zilla Slab`, `JetBrains Mono`, `SF Pro`, `Linotte`).
  * Switchable **Icon Packs** (`Default`, `Blue`, `Yellow`) with matching splash screens and Google Monet themed icons.

## 🎵 Supported Media Formats & Codecs

Powered by **Media3 / ExoPlayer** + **Jellyfin FFmpeg Decoder (`media3-ffmpeg-decoder`)** alongside hardware `MediaCodec`:

* **Audio Formats:** `MP3`, `M4A`, `AAC`, `OGG`, `OGA`, `OPUS`, `WAV`, `FLAC`, `AMR`, `MID`
* **Video Formats:** `MP4`, `MKV`, `MOV`, `WEBM`, `AVI`, `M4V`, `3GP`, `TS`
* **Audio Codecs:** `AAC`, `MP3`, `FLAC`, `ALAC`, `Opus`, `Vorbis`, `AC-3`, `E-AC-3`, `DTS`, `TrueHD`, `PCM`
* **Video Codecs:** `H.264 (AVC)`, `H.265 (HEVC)`, `VP8`, `VP9`, `AV1`, `MPEG-4`

## 🔒 Privacy & Permissions

Gorilla Files is designed to work **100% offline** with no telemetry, analytics, or cloud uploads.

* **`MANAGE_EXTERNAL_STORAGE`:** Used for full local file management. Without it, the app gracefully runs in Limited Storage Mode (MediaStore + Storage Access Framework).
* **`INTERNET`:** Used strictly for optional GitHub release update checks and fetching online song lyrics when viewing lyrics.
* **`USE_BIOMETRIC`:** Used locally for App Lock and unlocking the encrypted Vault.
* **`PACKAGE_USAGE_STATS`:** Used by the Apps Manager to read app storage breakdowns (`StorageStatsManager`) and detect unused apps.
* **`REQUEST_INSTALL_PACKAGES`:** Used for the built-in APK/APKM/XAPK installer.
* **`POST_NOTIFICATIONS`:** Used for background file operation progress and audio playback media controls.

## 🛠 Tech Stack

* **UI:** Kotlin, Jetpack Compose, Material 3, OneUI-style motion & haptics
* **Architecture & DI:** Hilt, Coroutines & Flow, Room (FTS4 search index), DataStore Preferences
* **Media & Images:** Media3 / ExoPlayer, Jellyfin `media3-ffmpeg-decoder`, Coil 3
* **Security:** Google Tink (streaming encryption), AndroidX Biometric
* **Files & Archives:** Zip4j, Apache Commons Compress, Junrar, Apache POI, `libsu` (optional root)

## 📱 Requirements

* Android 8.0 or higher (`minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`)

## 📥 Installation

1. Go to the **Releases** tab.
2. Download the latest `.apk` file.
3. Enable **"Install from unknown sources"** in your device settings.
4. Install and enjoy!

## 🔨 Build from Source

```bash
# Compile debug APK
./gradlew :app:assembleDebug

# Run unit tests
./gradlew testDebugUnitTest

# Build R8-minified & resource-shrunk release APK
./gradlew :app:assembleRelease
```

To customize the package identifier, update `appPackageId` in `app/build.gradle.kts`. For release signing, set `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` in `local.properties` (gitignored).

## 👨‍💻 Developer

Made by **[RiderX9](https://github.com/RiderX9)**
