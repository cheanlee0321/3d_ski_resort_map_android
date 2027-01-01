package app.skiresort3d.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import app.skiresort3d.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

@Serializable
data class RemoteAppVersion(
    val schemaVersion: Int = 1,
    val tag: String = "",
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String = "",
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val releaseNotes: String = "",
)

sealed interface AppUpdateDownloadStatus {
    data object Idle : AppUpdateDownloadStatus
    data class Downloading(val progress: Float, val downloadedBytes: Long, val totalBytes: Long) : AppUpdateDownloadStatus
    data object Verifying : AppUpdateDownloadStatus
    data class ReadyToInstall(val apkFile: File) : AppUpdateDownloadStatus
    data class Error(val message: String) : AppUpdateDownloadStatus
}

class AppUpdateManager(
    private val context: Context,
) {
    fun updatesDir(): File = File(context.cacheDir, "updates")

    suspend fun fetchLatestVersion(
        connectTimeoutMs: Int = 5_000,
        readTimeoutMs: Int = 8_000,
    ): Result<RemoteAppVersion> = withContext(Dispatchers.IO) {
        try {
            val conn = openConnectionFollowingRedirects(
                startUrl = VERSION_JSON_URL,
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs,
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("HTTP $code fetching app_version.json")
                }
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                Result.success(parseVersionJson(text))
            } finally {
                conn.disconnect()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadApk(
        remote: RemoteAppVersion,
        onStatus: (AppUpdateDownloadStatus) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = updatesDir().apply { mkdirs() }
        val targetFile = File(dir, "app-update-${remote.versionCode}.apk")
        val partFile = File(dir, "app-update-${remote.versionCode}.apk.part")
        try {
            val downloadUrl = resolveApkUrl(remote)

            if (targetFile.isFile && remote.sha256.isNotBlank()) {
                onStatus(AppUpdateDownloadStatus.Verifying)
                val existingSha = computeFileSha256(targetFile)
                if (verifySha256(existingSha, remote.sha256)) {
                    onStatus(AppUpdateDownloadStatus.ReadyToInstall(targetFile))
                    return@withContext Result.success(targetFile)
                } else {
                    targetFile.delete()
                }
            }

            if (partFile.exists()) partFile.delete()
            onStatus(AppUpdateDownloadStatus.Downloading(0f, 0L, remote.sizeBytes))

            val conn = openConnectionFollowingRedirects(
                startUrl = downloadUrl,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 60_000,
            )
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("HTTP $code downloading APK")
                }
                val totalBytes = conn.contentLengthLong.takeIf { it > 0 } ?: remote.sizeBytes
                var downloaded = 0L
                val buffer = ByteArray(64 * 1024)
                var lastEmitNs = 0L
                var lastEmitProgress = -1f

                BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                    BufferedOutputStream(FileOutputStream(partFile), 64 * 1024).use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val progress = if (totalBytes > 0) {
                                (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            val nowNs = System.nanoTime()
                            if (nowNs - lastEmitNs >= 80_000_000L ||
                                progress - lastEmitProgress >= 0.01f ||
                                (totalBytes > 0 && downloaded >= totalBytes)
                            ) {
                                lastEmitNs = nowNs
                                lastEmitProgress = progress
                                onStatus(AppUpdateDownloadStatus.Downloading(progress, downloaded, totalBytes))
                            }
                        }
                    }
                }
                val finalProgress = if (totalBytes > 0) {
                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    1f
                }
                onStatus(AppUpdateDownloadStatus.Downloading(finalProgress, downloaded, totalBytes))
            } finally {
                conn.disconnect()
            }

            onStatus(AppUpdateDownloadStatus.Verifying)
            val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
            if (!verifySha256(actualHex, remote.sha256)) {
                partFile.delete()
                error("APK SHA-256 checksum mismatch")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name != targetFile.name && file.name.endsWith(".apk")) {
                    file.delete()
                }
            }

            onStatus(AppUpdateDownloadStatus.ReadyToInstall(targetFile))
            Result.success(targetFile)
        } catch (ce: CancellationException) {
            if (partFile.exists()) partFile.delete()
            onStatus(AppUpdateDownloadStatus.Idle)
            throw ce
        } catch (err: Exception) {
            if (partFile.exists()) partFile.delete()
            onStatus(AppUpdateDownloadStatus.Error(err.message ?: "Download failed"))
            Result.failure(err)
        }
    }

    fun cleanupStaleUpdateApks(currentVersionCode: Int = BuildConfig.VERSION_CODE) {
        val dir = updatesDir()
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            if (name.endsWith(".part")) {
                file.delete()
                return@forEach
            }
            val match = UPDATE_APK_REGEX.matchEntire(name)
            if (match != null) {
                val cachedCode = match.groupValues[1].toIntOrNull() ?: return@forEach
                if (cachedCode <= currentVersionCode) {
                    file.delete()
                }
            }
        }
    }

    fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun buildUnknownSourcesSettingsIntent(): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    )

    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        BufferedInputStream(file.inputStream()).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun openConnectionFollowingRedirects(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        maxRedirects: Int = 8,
    ): HttpURLConnection {
        var currentUrl = startUrl
        repeat(maxRedirects) {
            val parsedUrl = URL(currentUrl)
            if (!parsedUrl.protocol.equals("https", ignoreCase = true)) {
                error("Refusing non-HTTPS URL during update check/download: $currentUrl")
            }
            val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "SkiResort3D-Android")
            }
            val code = try {
                conn.responseCode
            } catch (t: Throwable) {
                conn.disconnect()
                throw t
            }
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    error("Redirect without Location header from $currentUrl")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        error("Too many redirects from $startUrl")
    }

    companion object {
        const val RELEASE_REPO_PREFIX =
            "https://github.com/cheanlee0321/3d_ski_resort_map_android-releases/releases/"
        const val VERSION_JSON_URL = "${RELEASE_REPO_PREFIX}latest/download/app_version.json"
        const val LATEST_APK_URL = "${RELEASE_REPO_PREFIX}latest/download/app-release.apk"
        const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

        private val UPDATE_APK_REGEX = Regex("^app-update-(\\d+)\\.apk$")
        private val json = Json { ignoreUnknownKeys = true }

        fun parseVersionJson(raw: String): RemoteAppVersion =
            json.decodeFromString<RemoteAppVersion>(raw)

        fun isUpdateAvailable(remote: RemoteAppVersion, currentVersionCode: Int): Boolean =
            remote.versionCode > currentVersionCode

        fun isTrustedApkUrl(url: String): Boolean =
            url.startsWith(RELEASE_REPO_PREFIX)

        fun resolveApkUrl(remote: RemoteAppVersion): String {
            val candidate = remote.apkUrl.trim().ifBlank { LATEST_APK_URL }
            if (!isTrustedApkUrl(candidate)) {
                throw IllegalArgumentException("Untrusted APK URL: $candidate")
            }
            return candidate
        }

        fun verifySha256(actualHex: String, expectedHex: String): Boolean {
            val trimmed = expectedHex.trim()
            if (trimmed.isBlank()) return true
            return actualHex.equals(trimmed, ignoreCase = true)
        }
    }
}
