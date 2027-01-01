package app.skiresort3d.data.repository

import android.content.Context
import app.skiresort3d.data.model.AndroidResortCatalog
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.net.URLEncoder

enum class WebEngineView {
    EXPLORE,
    RESORT,
    TUTORIALS,
}

/**
 * Spec §0 abstraction for reading bundled or locally downloaded offline 3D resort packs and catalog metadata.
 */
class PackRepository(
    private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun downloadedPackDir(resortId: String): File =
        File(context.filesDir, "packs/$resortId")

    fun isPackDownloaded(resortId: String): Boolean {
        if (!PackDownloadManager.isValidResortId(resortId)) return false
        return File(downloadedPackDir(resortId), "near.bin").isFile
    }

    private fun loadBaseCatalog(): AndroidResortCatalog {
        sharedBaseCatalog?.let { return it }
        synchronized(catalogLock) {
            sharedBaseCatalog?.let { return it }
            val raw = context.assets.open(CATALOG_ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            val parsed = json.decodeFromString<AndroidResortCatalog>(raw)
            sharedBaseCatalog = parsed
            return parsed
        }
    }

    fun loadCatalog(forceRefresh: Boolean = false): AndroidResortCatalog {
        if (!forceRefresh) {
            sharedCatalog?.let { return it }
        }
        synchronized(catalogLock) {
            if (!forceRefresh) {
                sharedCatalog?.let { return it }
            }
            val baseParsed = loadBaseCatalog()
            val updatedResorts = baseParsed.resorts.map { resort ->
                if (resort.packBundled || isPackDownloaded(resort.id)) {
                    resort.copy(packBundled = true)
                } else {
                    resort
                }
            }
            val parsed = baseParsed.copy(
                bundledPacks = updatedResorts.count { it.packBundled },
                resorts = updatedResorts,
            )
            sharedCatalog = parsed
            return parsed
        }
    }

    fun isPackBundled(resortId: String): Boolean {
        if (isPackDownloaded(resortId)) return true
        val apkBundled = loadBaseCatalog().resorts.firstOrNull { it.id == resortId }?.packBundled
        if (apkBundled == true) return true
        return try {
            context.assets.list("web/packs/$resortId")?.contains("near.bin") == true
        } catch (_: Exception) {
            false
        }
    }

    fun openPackAsset(resortId: String, relativePath: String): InputStream? {
        if (!PackDownloadManager.isValidResortId(resortId)) return null
        val cleanRel = relativePath.trimStart('/')
        if (cleanRel.isEmpty() || cleanRel.split('/').any { it == ".." }) return null
        val packDir = downloadedPackDir(resortId)
        val localFile = runCatching {
            val rootCanonical = packDir.canonicalPath
            val prefix = if (rootCanonical.endsWith(File.separator)) rootCanonical else "$rootCanonical${File.separator}"
            val resolved = File(packDir, cleanRel).canonicalFile
            if (resolved.path.startsWith(prefix) && resolved.isFile) resolved else null
        }.getOrNull()
        if (localFile != null) {
            return runCatching { localFile.inputStream() }.getOrNull()
        }
        return try {
            context.assets.open("web/packs/$resortId/$cleanRel")
        } catch (_: Exception) {
            null
        }
    }

    fun getWebAssetUri(
        view: WebEngineView,
        resortId: String? = null,
        from: String? = null,
        localeCode: String = "zh-TW",
    ): String = buildWebAssetUri(
        view = view,
        resortId = resortId,
        from = from,
        localeCode = localeCode,
    )

    companion object {
        const val ASSET_HOST = "appassets.androidplatform.net"
        const val CATALOG_ASSET_PATH = "catalog/android_resorts_catalog.json"

        private val catalogLock = Any()

        @Volatile
        private var sharedBaseCatalog: AndroidResortCatalog? = null

        @Volatile
        private var sharedCatalog: AndroidResortCatalog? = null

        fun invalidateCatalogCache() {
            synchronized(catalogLock) {
                sharedCatalog = null
            }
        }

        fun buildWebAssetUri(
            view: WebEngineView,
            resortId: String? = null,
            from: String? = null,
            localeCode: String = "zh-TW",
        ): String {
            val params = mutableListOf("embed=android")
            when (view) {
                WebEngineView.EXPLORE -> params += "view=explore"
                WebEngineView.TUTORIALS -> params += "view=tutorials"
                WebEngineView.RESORT -> {
                    if (!resortId.isNullOrBlank()) {
                        params += "resort=${URLEncoder.encode(resortId, "UTF-8")}"
                    }
                    if (!from.isNullOrBlank()) {
                        params += "from=${URLEncoder.encode(from, "UTF-8")}"
                    }
                }
            }
            if (localeCode.isNotBlank()) {
                params += "lang=${URLEncoder.encode(localeCode, "UTF-8")}"
            }
            return "https://$ASSET_HOST/index.html?${params.joinToString("&")}"
        }
    }
}
