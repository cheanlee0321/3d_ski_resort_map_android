# Firebase Spark (\$0 Free Tier) Setup Guide — Phase 5 Team Mode

`3D Ski Resort` ships with a **dual backend**:

1. **Offline Demo Mode (`LocalDemoTeamBackend`)** — works immediately out of the box with no `google-services.json`, including moving Niseko teammates (`Kenji`, `Yuki`, `Alex`), invite code `DEMO26`, live route version updates, and synchronized multi-user 3D replay.
2. **Firebase Live Mode (`FirebaseTeamBackend`)** — activates automatically as soon as `app/google-services.json` is added and the app is rebuilt.

---

## 1. Create a Firebase Project (Spark Free Plan)
1. Go to <https://console.firebase.google.com/> and create a new project (keep the free **Spark** plan — \$0/month).
2. Add an **Android app** with package name **`app.skiresort3d`**.
3. Register your debug/release signing **SHA-1** fingerprint:
   ```powershell
   .\gradlew.bat signingReport
   ```
4. Download `google-services.json` and place it at:
   ```
   app/google-services.json
   ```
   `app/build.gradle.kts` detects this file automatically and enables `com.google.gms.google-services`.
   > **Note:** `app/google-services.json` is listed in `.gitignore` so personal Firebase credentials are never committed to Git. See `app/google-services.json.example` for a sanitized schema reference.

## 2. Enable Required Services
- **Authentication → Sign-in method → Google**: Enable Google Sign-In. Download the updated `google-services.json` (which automatically generates `default_web_client_id` via the `google-services` Gradle plugin).
- **Cloud Firestore**: Create database (production mode, nearest region e.g. `asia-northeast1` Tokyo), then deploy `firebase/firestore.rules`.
- **Realtime Database**: Create database (e.g. `asia-southeast1`), then deploy `firebase/database.rules.json`.
  - Live locations overwrite a single node per member (`/teams/{teamId}/locations/{uid}`) every 5s with `onDisconnect().removeValue()` so history is never stored and costs stay zero.
- **Cloud Storage**: Enable default bucket and deploy `firebase/storage.rules` (high-frequency 1s GPX uploads for consented group recordings, capped at 15 MB per file).
- **Cloud Messaging (FCM)**: Automatically enabled for `team_route_updated` and `group_recording_invite` notifications.

## 3. Deploy Security Rules via Firebase CLI
```powershell
firebase deploy --only firestore:rules,database,storage
```

## 4. Rebuild APK
```powershell
.\gradlew.bat assembleDebug --no-daemon
```
The Team tab badge will automatically switch from **Offline Demo** to **Firebase Live**.
