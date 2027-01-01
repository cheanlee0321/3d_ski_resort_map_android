package app.skiresort3d.ui.webview

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.webkit.WebViewAssetLoader
import app.skiresort3d.data.repository.PackRepository
import java.io.File
import java.io.IOException

object ExternalLinkLauncher {
    fun openInCustomTab(context: Context, url: String) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        val scheme = uri.scheme?.lowercase() ?: return
        if (scheme != "http" && scheme != "https") {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
            return
        }
        try {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabsIntent.launchUrl(context, uri)
        } catch (_: Exception) {
            runCatching {
                val fallback = Intent(Intent.ACTION_VIEW, uri)
                context.startActivity(fallback)
            }
        }
    }
}

/**
 * Custom PathHandler for assets/web/ with explicit MIME types for ES modules, Web Workers,
 * WebP terrain textures, offline fonts, and binary uint16 heightmaps.
 */
class WebAssetsPathHandler(
    private val context: Context,
) : WebViewAssetLoader.PathHandler {

    override fun handle(path: String): WebResourceResponse? {
        val normalized = path.trimStart('/').substringBefore('?').substringBefore('#')
        val candidatePath = when {
            normalized.isEmpty() || normalized == "explore" || normalized == "plan" -> "index.html"
            normalized.endsWith("/") -> "${normalized}index.html"
            else -> normalized
        }

        val mimeType = mimeTypeFor(candidatePath)
        val encoding = if (isTextMime(mimeType)) "UTF-8" else null
        val headers = buildMap<String, String> {
            put("Access-Control-Allow-Origin", "*")
            put(
                "Cache-Control",
                if (candidatePath.endsWith(".html") || candidatePath.startsWith("packs/")) "no-cache" else "public, max-age=86400",
            )
        }

        // Reject path traversal segments before resolving local files or APK assets.
        if (candidatePath.split('/').any { it == ".." }) {
            return null
        }

        // Prefer locally downloaded offline packs in filesDir/packs/ before falling back to APK assets.
        if (candidatePath.startsWith("packs/")) {
            val localFile = runCatching {
                val packsRoot = File(context.filesDir, "packs").canonicalFile
                val resolved = File(context.filesDir, candidatePath).canonicalFile
                val prefix = if (packsRoot.path.endsWith(File.separator)) packsRoot.path else "${packsRoot.path}${File.separator}"
                if (resolved.path.startsWith(prefix) && resolved.isFile) resolved else null
            }.getOrNull()
            if (localFile != null) {
                return runCatching {
                    WebResourceResponse(mimeType, encoding, 200, "OK", headers, localFile.inputStream())
                }.getOrNull()
            }
        }

        val assetPath = "web/$candidatePath"
        return try {
            val stream = context.assets.open(assetPath)
            WebResourceResponse(mimeType, encoding, 200, "OK", headers, stream)
        } catch (_: IOException) {
            // SPA fallback only for extensionless client routes
            if (!candidatePath.substringAfterLast('/').contains('.')) {
                runCatching {
                    val stream = context.assets.open("web/index.html")
                    WebResourceResponse("text/html", "UTF-8", 200, "OK", emptyMap(), stream)
                }.getOrNull()
            } else {
                null
            }
        }
    }

    private fun isTextMime(mime: String): Boolean =
        mime.startsWith("text/") ||
            mime == "application/json" ||
            mime == "image/svg+xml"

    companion object {
        fun mimeTypeFor(path: String): String {
            val ext = path.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "html", "htm" -> "text/html"
                "js", "mjs", "cjs" -> "text/javascript"
                "css" -> "text/css"
                "json", "geojson" -> "application/json"
                "webp" -> "image/webp"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "svg" -> "image/svg+xml"
                "ico" -> "image/x-icon"
                "woff2" -> "font/woff2"
                "woff" -> "font/woff"
                "ttf" -> "font/ttf"
                "wasm" -> "application/wasm"
                "bin" -> "application/octet-stream"
                "gpx", "xml" -> "application/xml"
                else -> "application/octet-stream"
            }
        }
    }
}

class ReliveMediaPathHandler(
    private val context: Context,
) : WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? {
        val encoded = path.trimStart('/').substringBefore('?').substringBefore('#')
        if (encoded.isEmpty()) return null
        val decodedUriStr = runCatching {
            String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val uri = runCatching { Uri.parse(decodedUriStr) }.getOrNull() ?: return null
        if (!uri.scheme.equals("content", ignoreCase = true)) return null
        return runCatching {
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            val headers = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Cache-Control" to "private, max-age=3600",
            )
            WebResourceResponse(mime, null, 200, "OK", headers, stream)
        }.getOrNull()
    }
}

class AssetWebViewClient(
    private val context: Context,
    private val onHistoryUrlChanged: ((Uri) -> Unit)? = null,
    private val onPageStartedCallback: ((String) -> Unit)? = null,
    private val onPageFinishedCallback: ((String) -> Unit)? = null,
) : WebViewClient() {

    private val assetLoader: WebViewAssetLoader = WebViewAssetLoader.Builder()
        .setDomain(PackRepository.ASSET_HOST)
        .addPathHandler("/relive-media/", ReliveMediaPathHandler(context))
        .addPathHandler("/", WebAssetsPathHandler(context))
        .build()

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse? {
        return assetLoader.shouldInterceptRequest(request.url)
    }

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        val uri = request.url
        val host = uri.host?.lowercase()
        val scheme = uri.scheme?.lowercase()
        if (host == PackRepository.ASSET_HOST && (scheme == "https" || scheme == "http")) {
            return false
        }
        ExternalLinkLauncher.openInCustomTab(context, uri.toString())
        return true
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        if (!url.isNullOrBlank()) {
            runCatching { Uri.parse(url) }.getOrNull()?.let { parsed ->
                if (parsed.host?.equals(PackRepository.ASSET_HOST, ignoreCase = true) == true) {
                    onHistoryUrlChanged?.invoke(parsed)
                }
            }
        }
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (!url.isNullOrBlank()) onPageStartedCallback?.invoke(url)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (!url.isNullOrBlank()) onPageFinishedCallback?.invoke(url)
    }
}
