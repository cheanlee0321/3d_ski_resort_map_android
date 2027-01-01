# 3D Ski Resort (Android)

<p>
  <img src="https://img.shields.io/badge/Platform-Android%208%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android 8+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Jetpack Compose" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-22C55E" alt="GNU GPL v3.0 License" /></a>
</p>

Native **Kotlin + Jetpack Compose** Android companion app (`app.skiresort3d`) for **3D Ski Resort Map**, combining native GPS recording, dual-mode ski/hike navigation, offline AR peak finding, BLE safety rope, and optional Firebase team sharing with a **dual-engine WebView (`WebViewAssetLoader`)** that 100% reuses the [3D Ski Resort Map Web](../3d_ski_resort_map_web) **Three.js offline 3D ski resort packs** and **MapLibre GL JS Japan-wide hiking planner**.

> Designed for zero-cost distribution (offline-first, optional Firebase Spark free tier). See [DISTRIBUTION_AND_PACKS_PLAN.md](DISTRIBUTION_AND_PACKS_PLAN.md) and [FIREBASE_SETUP.md](FIREBASE_SETUP.md) for release and backend setup details.

---

## Download APK

<div align="center">
  <img src="docs/qr/android-apk-qr.png" alt="Android APK Download QR Code" width="180" />
  <p>
    <a href="https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/latest/download/app-release.apk"><strong>Download latest <code>app-release.apk</code></strong></a>
    ·
    <a href="https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/latest">GitHub Releases</a>
  </p>
  <p><sub>Android 8.0+ · Lightweight signed APK — download only the offline 3D resort packs you need (~7–10 MB each) inside the app.</sub></p>
</div>

---

## Key Features

- **4 Context-Driven Bottom Tabs**:
  - **Resorts 3D**: Prefecture-grouped list of **81 Japanese ski resorts & BC backcountry zones** (16 prefectures, North to South), one-tap nearest-resort GPS shortcut, and on-demand offline 3D pack download / SHA-256 update / delete management (`PackDownloadManager`, `maps-v1`), plus WebView 3D features: GPU terrain analysis (slope / avalanche 30°+ / aspect / flat-warning / ray-marched solar shadow / `0°C` freezing level), **Last-Lift** return countdown, and **Season Heatmap** / run bagging.
  - **Explore / Plan**: Shared **MapLibre GL JS** Japan-wide terrain map with real-time `contour://` lines, BRouter/ORS trail routing, multi-day itineraries, ECMWF route weather, and explicit **`Enter Offline 3D Resort ▸`** switching.
  - **Records & 3D Replay**: Unified manager for saved ski plans, hiking routes, and recorded/imported GPS tracks (`GPX` / `FIT` / `TCX`) with Room/SQLite persistence, interactive elevation/speed charts (`TrackCharts`), and **3D Replay** fly-through with photo/video clips & `WebCodecs` MP4 + GPX export streamed via `WebMessagePort`.
  - **Team**: Supports **multi-team / multi-squad grouping** (creating or joining multiple teams and switching between active squads) with a dual backend — public APKs ship in **Offline Demo Mode (`LocalDemoTeamBackend`)** when `app/google-services.json` is omitted (zero personal Firebase credentials embedded), and automatically switch to **Firebase Live Mode (`FirebaseTeamBackend`)** when you place your own `app/google-services.json` (see [FIREBASE_SETUP.md](FIREBASE_SETUP.md)) for live 5-second location sharing, 6-character invite codes / deep links (`skiresort3d://join/<CODE>`) / QR Code scanner, leader route publishing, and multi-user group recording merged via Firebase Storage.
- **Dual-Mode GPS Recording & Analytics (`ski` / `hike`)**:
  - Foreground location service (`1 s` standard / `3–5 s` battery-saver) with per-point Room writes.
  - Native Kotlin stats: automatic **ski run / lift / walk / idle** segmentation with pack DEM + barometer elevation fusion, or **hike moving / rest** segmentation with 3 m hysteresis ascent/descent.
- **Dual-Mode Offline Navigation & Collapsible HUD**:
  - Native `NavigationEngine` + FusedLocation + compass driving both Three.js offline resort routes (`SkiPlanPanel` with `browse`/`tap`/`draw`, auto-route import) and MapLibre hiking routes.
  - Collapsible top `NavigationHud` capsule, 20 m arrival auto-advance, and > 50 m off-route vibration & alert banner.
- **Mountain Safety & Offline Tools**:
  - **Offline AR Peak Finder (`ArPeakFinderScreen`)**: Native Camera2 + `TYPE_ROTATION_VECTOR` sensors with Earth curvature/refraction correction, offline DEM horizon occlusion, and 45+ Japanese Hyakumeizan + pack `landmarks.json` labels.
  - **BLE Safety Rope (`BleSafetyRopeService`)**: Short-range Bluetooth LE teammate proximity & separation alerts that work with zero cell signal.
  - **One-Tap SOS & Live Watch Mode (`SosSheet`, `WatchSessionSheet`)**: Offline SOS SMS composer backed by a resort emergency directory, plus optional live web watch links when configured with your own Firebase RTDB.
- **Trilingual, Metric/Imperial UI & In-App Update Checker**: Traditional Chinese (`zh-TW`), Japanese (`ja`), and English (`en`), following system locale by default, with automatic `app_version.json` update checks.

---

## Build & Distribution Modes

The Gradle build supports `-PpackBundle=<mode>` (`dev` default, `thin` for release downloads, `full` to bundle all offline packs):

```powershell
# 1. Sync web dist assets in thin mode (on-demand pack downloads from GitHub Releases)
python scripts/sync_web_assets.py --mode thin

# 2. Build thin signed release APK (builds in Offline/Demo Team mode if app/google-services.json is absent)
.\gradlew.bat assembleRelease -PpackBundle=thin

# 3. Package offline 3D packs + packs_manifest.json for GitHub Releases
python scripts/package_release_packs.py --tag maps-v1
```

### Versioning Convention
- Semantic versioning `vMAJOR.MINOR.PATCH` (`versionName`), paired with a monotonically increasing integer `versionCode` in [app/build.gradle.kts](app/build.gradle.kts).

---

## Tech Stack

- **UI & Architecture**: Kotlin, Jetpack Compose (Material 3), Navigation Compose, DataStore, Room + KSP
- **Map Bridge & Export**: AndroidX WebKit (`WebViewAssetLoader`, `WebMessagePort`), `window.SkiResortBridge` / `AndroidHost`, `WebCodecs` MP4 + GPX export bridge
- **Location, Sensors & Safety**: Google Play Services Location (`FusedLocationProviderClient`), Foreground Service, Barometer & Compass sensors, **Camera2** (`TYPE_ROTATION_VECTOR` AR peak finder), **Bluetooth LE** (Safety Rope)
- **Team Backend (Optional)**: Firebase Spark (Auth, Firestore, Realtime Database, Storage, Messaging), Credential Manager, ZXing & Google Code Scanner

---

## Feature Inspiration & References

The feature design of this app draws inspiration from leading outdoor, ski, and mountain apps—including **Strava**, **FATMAP**, **YAMAP**, **Tabide**, **SnowCompass**, **Relive**, and **PEAKSTW**—covering 3D terrain & slope analysis, trail and multi-day itinerary planning, 3D fly-through replay, activity analytics & heatmaps, ski resort navigation, AR peak finding, and group safety. All code and offline 3D pipelines in this repository are independently implemented.

---

## License

Original code in this project is licensed under the [GNU General Public License v3.0 (GPL-3.0)](LICENSE).
© 2026 Che-An Lee
