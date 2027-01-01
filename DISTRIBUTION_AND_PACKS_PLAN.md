# Android APK 與離線雪場圖資分發實作紀錄（方案 A：GitHub Releases）

本文件記錄實際落地的 App 發佈架構、離線圖資（Packs）分發與下載機制、簽章備份注意事項，以及未來擴容備案（方案 B：Cloudflare R2）。

**目前採用方案**：**方案 A（GitHub Releases）** 搭配 **Vercel `/download` 網頁與 QR Code**。

---

## 1. 發佈倉庫與線上資源位址

* **公開發佈用 Repo**：`https://github.com/cheanlee0321/3d_ski_resort_map_android-releases`
  * （主程式碼仍維持私有，此 Repo 僅存放 Release Assets）
* **瘦身版簽章 APK (`v1.0.0`, Latest)**：**53.79 MB**
  * Release 頁面：https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/tag/v1.0.0
  * 固定最新版直連載點（QR Code 與網頁按鈕使用）：
    `https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/latest/download/app-release.apk`
  * 固定最新版版本中繼檔（App 內自動更新檢查使用，無 GitHub API 限流）：
    `https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/latest/download/app_version.json`
* **離線雪場圖資 (`maps-v1`)**：81 個雪場與 BC 區域 `.zip`（原始解壓總量 **573.35 MiB**，單場 **5.65 ~ 9.10 MiB**）+ `packs_manifest.json`
  * Release 頁面：https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/tag/maps-v1
* **固定 Manifest 入口 (`maps-manifest`)**（`--latest=false`，不影響 `v1.0.0` 的 `latest` APK 連結）：
  * Release 頁面：https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/tag/maps-manifest
  * 固定 Manifest 位址：
    `https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/download/maps-manifest/packs_manifest.json`
  * Fallback Manifest 位址：`https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/download/maps-v1/packs_manifest.json`

---

## 2. 檔案大小盤點（實測數據）

* **純 App 本體（不含地圖資料）**：約 5 ~ 10 MB（`java` 0.55 MB、`res` 0.24 MB、前端程式與 UI 約 3.53 MB）。
* **瘦身版 Release APK (`--mode thin`)**：**53.79 MB**（保留目錄與基礎圖層 `resorts/`、`pistes/`，不內建 `packs/`）。
* **完整圖資 (`3d_ski_resort_map_web/public/packs`)**：81 個雪場與 BC 區域，共 **573.35 MiB**（單場皆 ≤ 10 MiB）。

---

## 3. 已實作的架構與修改檔案清單

### A. 圖資打包與發佈腳本（`3d_ski_resort_map_android`）
1. **`scripts/package_release_packs.py`**
   * 掃描 `3d_ski_resort_map_web/public/packs/`，將每個雪場壓縮為 `<resort-id>.zip`。
   * 計算 `sizeBytes` 與 `sha256`，生成 `packs_manifest.json` 至 `build/release_packs/`。
   * 執行指令：
     ```powershell
     python scripts/package_release_packs.py --tag maps-v1
     ```
2. **`scripts/sync_web_assets.py` & `app/build.gradle.kts`**
   * 新增 `--mode thin`（與 `-PpackBundle=thin`），同步前端資產時僅保留各雪場 `manifest.json`，不包入完整 `packs/`。
   * 更新預設雪場數量檢查（支援目前 81 個雪場與 BC 區域）。

### B. Android App 本地優先讀取 + 按需下載（`3d_ski_resort_map_android`）
1. **`app/src/main/java/app/skiresort3d/data/repository/PackDownloadManager.kt`**
   * 抓取並快取遠端固定網址 `maps-manifest/packs_manifest.json`（失敗時自動 fallback 至 `maps-v1/packs_manifest.json`；含自動處理 GitHub Releases 302 重導向）。
   * 依使用者選擇的 `resortId` 下載對應 `.zip`，回報即時下載進度、驗證 `sha256`、安全解壓縮至 `filesDir/packs/<resortId>/`，並在完成後寫入 `.sha256` 標記檔。
   * 提供 `getLocalPackSha256()` 與 `hasUpdateAvailable()`，以本地 `.sha256` 與遠端 manifest 比對是否出現新版圖資；同時支援刪除本地圖資釋放空間。
2. **`app/src/main/java/app/skiresort3d/data/repository/PackRepository.kt`**
   * `isPackBundled()` / `isPackDownloaded()` 與 `openPackAsset()` 優先檢查 `filesDir/packs/<resortId>/`，找不到才 fallback 至 APK `assets/web/packs/`。
   * `loadCatalog()` 會動態合併本地已下載狀態，讓所有畫面（探索、導航、紀錄、團隊）自動識別已下載的雪場。
3. **`app/src/main/java/app/skiresort3d/ui/webview/AssetWebViewClient.kt`**
   * `WebAssetsPathHandler.handle()` 攔截 `packs/...` 請求時，優先回傳 `filesDir/packs/...` 本地檔案流，前端 3D WebView 引擎無需任何改動即可無縫使用離線圖資。
4. **下載 / 更新 UI 與狀態管理**
   * `MainViewModel.kt`：管理 `packs_manifest.json` 預抓、下載進度狀態、可更新雪場清單（`updatablePackIds`）、刪除與目錄刷新。
   * `ResortsListScreen.kt` & `PackDownloadDialog.kt` & `SkiResortApp.kt`：雪場卡片顯示下載大小（如 `可下載 (7.9 MB)`）與「刪除」按鈕；偵測到已下載雪場有新版時顯示可點擊的 `可更新 (X.X MB)` 徽章（點擊彈出更新視窗，不阻擋離線使用者直接開啟舊版圖資）；點擊未下載雪場跳出下載確認與進度條視窗，下載完成自動開啟 3D 地圖。
5. **App 本體自動偵測與 App 內下載安裝（方案 B：`app_version.json`）**
   * **`app/src/main/java/app/skiresort3d/data/repository/AppUpdateManager.kt`**
     * 抓取 `releases/latest/download/app_version.json`（短逾時、離線靜默失敗），以整數 `versionCode` 與 `BuildConfig.VERSION_CODE` 比對。
     * `app_version.json` 欄位 schema：`schemaVersion`、`tag`、`versionCode`、`versionName`、`apkUrl`、`sizeBytes`、`sha256`、`releaseNotes`。
     * 下載前驗證 `apkUrl` 僅允許指向本專案 GitHub Releases 前綴；串流下載至 `cacheDir/updates/app-update-<versionCode>.apk` 並驗證 SHA-256（若已存在相同 SHA-256 之快取 APK 則直接跳過重下），升級後啟動時自動清理舊版 APK 與 `.part` 暫存檔。
     * 透過 `FileProvider`（`file_paths.xml` 新增 `<cache-path name="updates" path="updates/" />`）與 `REQUEST_INSTALL_PACKAGES` 權限直接喚起系統安裝器。
   * **`app/src/main/java/app/skiresort3d/ui/update/AppUpdateDialog.kt`、`SettingsSheet.kt`、`MainViewModel.kt`**
     * 啟動時自動檢查冷卻時間為 **24 小時**，支援「立即更新 / 稍後再說 / 略過此版本」（儲存於 DataStore `skipped_update_version_code` / `last_update_check_at_ms`）；設定頁顯示目前版本號與「檢查更新」按鈕。
     * 首次更新若尚未允許「安裝未知應用程式」，引導前往系統設定開啟並在返回（`ON_RESUME`）時自動繼續啟動安裝器。

### C. Vercel 網頁下載頁與 QR Code（`3d_ski_resort_map_web`）
1. **`src/ui/DownloadAppPage.tsx`**：使用 `qrcode` 套件動態產生 `/download` 頁面 QR Code，提供最新版 APK 下載按鈕，並附帶「LINE 內建瀏覽器切換 Chrome」及「Android 未知來源 / Play Protect 安裝說明」（支援繁中 / 日 / 英）。
2. **`src/main.tsx`**：支援 `/download` 與 `?view=download` 路由，並在頂部導覽列新增 `App` 分頁。
3. **`vercel.json`**：設定 SPA rewrite，確保直接訪問 `/download`、`/explore`、`/plan` 不會出現 404。

---

## 4. 簽章 Keystore 與未來發版流程

### Keystore 備份（極重要）
* 檔案位置：`app/release-keystore.jks` 與 `keystore.properties`（皆已寫入 `.gitignore`，**不會**隨 `git push` 上傳至 GitHub）。
* **為何必須另外備份**：
  1. 若電腦損壞或重灌，這兩個檔案無法從 GitHub 找回。
  2. Android 系統強制檢查新版 APK 的簽章是否與手機上舊版一致；若遺失 Keystore 而重簽一把新的，舊用戶將遇到「簽章衝突」無法直接覆蓋升級，必須先解除安裝舊版（會連帶清除已下載的離線圖資與滑行紀錄）。
* 請務必將這兩個檔案另存至私人加密雲端或密碼管理器。

### 未來更新發版指令
1. **更新 APK**：
   ```powershell
   # 在 3d_ski_resort_map_android 目錄下：
   # 1) 記得先調高 app/build.gradle.kts 的 versionCode 與 versionName
   python scripts/sync_web_assets.py --mode thin
   .\gradlew.bat assembleRelease -PpackBundle=thin
   # 2) 產生 app_version.json（建議直接使用 publish_apk.py 自動計算 sha256 與上傳）後一併發佈：
   gh release create v1.0.1 "app\build\outputs\apk\release\app-release.apk" "app\build\outputs\apk\release\app_version.json" --repo cheanlee0321/3d_ski_resort_map_android-releases --title "SkiResort3D Android v1.0.1" --latest
   ```
   *(網址 `/releases/latest/download/app-release.apk` 與 `/releases/latest/download/app_version.json` 會自動指向最新版，QR Code、Vercel 網頁與 App 內更新偵測皆免修改。)*

2. **更新雪場圖資（無需重發 APK）**：
   ```powershell
   python scripts/package_release_packs.py --tag maps-v2
   gh release create maps-v2 "build\release_packs\*" --repo cheanlee0321/3d_ski_resort_map_android-releases --title "Offline Map Packs v2" --latest=false
   gh release upload maps-manifest "build\release_packs\packs_manifest.json" --clobber --repo cheanlee0321/3d_ski_resort_map_android-releases
   ```
   *(更新 `maps-manifest` 的 `packs_manifest.json` 後，舊版 APK 啟動時會自動抓到新 manifest，並比對本地 `.sha256` 標記出「可更新」的雪場；`--latest=false` 確保 `/releases/latest/download/app-release.apk` 仍指向最新版 APK。)*

---

## 5. Vercel 承載評估與未來擴容備案（方案 B：Cloudflare R2）

* **Vercel Hobby（免費版）上限**：每月 **100 GB 流量**、**100 萬次 Edge Requests**。
* **瓶頸預估**：單一雪場約有 145 個小檔案，瀏覽 1 個雪場約發出 150 ~ 180 次請求（8 ~ 13 MB）；以每人平均看 2 個雪場估算，每月約 **3,300 人次** 會先觸及 100 萬次請求數上限。
* **何時遷移至方案 B（Cloudflare R2）**：
  * 當 Vercel 每月請求數或流量接近上限、需要台灣/日本更快的邊緣下載速度、或希望網頁版（`3d_ski_resort_map_web`）也能透過 CORS 直接共用外部圖資時，將 `packs/` 移至 Cloudflare R2（免費額度：10 GB 儲存/月、1,000 萬次讀取/月、免流量費）。
