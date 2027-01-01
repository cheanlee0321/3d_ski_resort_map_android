package app.skiresort3d.ui.webview

import android.net.Uri
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

class AndroidHostBridge(
    private val onRequestOpenResort: (String, String?) -> Unit,
    private val onRequestOpenExplore: () -> Unit,
    private val onRequestOpenPortal: () -> Unit,
    private val onOpenSkiPlan: () -> Unit = {},
    private val onSkiPlanChanged: (String) -> Unit = {},
    private val onSkiPlanImported: (String, String) -> Unit = { _, _ -> },
    private val onPickReliveMedia: () -> Unit = {},
    private val onSaveReliveProject: (String) -> Unit = {},
    private val onLoadReliveProjects: () -> String = { "[]" },
    private val onDeleteReliveProject: (String) -> Unit = {},
    private val onReliveExportStart: (String) -> Unit = {},
    private val onReliveExportChunk: (String) -> Unit = {},
    private val onReliveExportFinish: () -> Unit = {},
    private val onCloseReplay: () -> Unit = {},
    private val onOpenWatch: () -> Unit = {},
    private val onOpenSos: () -> Unit = {},
) {
    @JavascriptInterface
    fun openView(view: String, resortId: String?) {
        when (view) {
            "resort" -> if (!resortId.isNullOrBlank()) onRequestOpenResort(resortId, "explore")
            "explore" -> onRequestOpenExplore()
            "portal" -> onRequestOpenPortal()
        }
    }

    @JavascriptInterface
    fun onOpenSkiPlan() {
        onOpenSkiPlan.invoke()
    }

    @JavascriptInterface
    fun onSkiPlanChanged(json: String) {
        onSkiPlanChanged.invoke(json)
    }

    @JavascriptInterface
    fun onSkiPlanImported(title: String, json: String) {
        onSkiPlanImported.invoke(title, json)
    }

    @JavascriptInterface
    fun onPickReliveMedia() {
        onPickReliveMedia.invoke()
    }

    @JavascriptInterface
    fun onSaveReliveProject(projectJson: String) {
        onSaveReliveProject.invoke(projectJson)
    }

    @JavascriptInterface
    fun onLoadReliveProjects(): String {
        return onLoadReliveProjects.invoke()
    }

    @JavascriptInterface
    fun onDeleteReliveProject(id: String) {
        onDeleteReliveProject.invoke(id)
    }

    @JavascriptInterface
    fun onReliveExportStart(metaJson: String) {
        onReliveExportStart.invoke(metaJson)
    }

    @JavascriptInterface
    fun onReliveExportChunk(base64Chunk: String) {
        onReliveExportChunk.invoke(base64Chunk)
    }

    @JavascriptInterface
    fun onReliveExportFinish() {
        onReliveExportFinish.invoke()
    }

    @JavascriptInterface
    fun onCloseReplay() {
        onCloseReplay.invoke()
    }

    @JavascriptInterface
    fun onOpenWatch() {
        onOpenWatch.invoke()
    }

    @JavascriptInterface
    fun onOpenSos() {
        onOpenSos.invoke()
    }
}

/**
 * Lightweight Compose host attaching a persistent WebView from [WebViewPool] without destroying it on dispose.
 */
@Composable
fun PooledSkiResortWebView(
    slot: WebSlot,
    pool: WebViewPool,
    url: String,
    localeCode: String,
    modifier: Modifier = Modifier,
    onHistoryUrlChanged: ((Uri) -> Unit)? = null,
    onRequestOpenResort: (String, String?) -> Unit = { _, _ -> },
    onRequestOpenExplore: () -> Unit = {},
    onRequestOpenPortal: () -> Unit = {},
    onOpenSkiPlan: () -> Unit = {},
    onSkiPlanChanged: (String) -> Unit = {},
    onSkiPlanImported: (String, String) -> Unit = { _, _ -> },
    onCloseReplay: () -> Unit = {},
    onOpenWatch: () -> Unit = {},
    onOpenSos: () -> Unit = {},
) {
    val currentHistoryCallback by rememberUpdatedState(onHistoryUrlChanged)
    val currentOpenResort by rememberUpdatedState(onRequestOpenResort)
    val currentOpenExplore by rememberUpdatedState(onRequestOpenExplore)
    val currentOpenPortal by rememberUpdatedState(onRequestOpenPortal)
    val currentOpenSkiPlan by rememberUpdatedState(onOpenSkiPlan)
    val currentPlanChanged by rememberUpdatedState(onSkiPlanChanged)
    val currentPlanImported by rememberUpdatedState(onSkiPlanImported)
    val currentCloseReplay by rememberUpdatedState(onCloseReplay)
    val currentOpenWatch by rememberUpdatedState(onOpenWatch)
    val currentOpenSos by rememberUpdatedState(onOpenSos)

    val callbacks = remember {
        PoolCallbacks(
            onHistoryUrlChanged = { uri -> currentHistoryCallback?.invoke(uri) },
            onRequestOpenResort = { id, from -> currentOpenResort(id, from) },
            onRequestOpenExplore = { currentOpenExplore() },
            onRequestOpenPortal = { currentOpenPortal() },
            onOpenSkiPlan = { currentOpenSkiPlan() },
            onSkiPlanChanged = { json -> currentPlanChanged(json) },
            onSkiPlanImported = { title, json -> currentPlanImported(title, json) },
            onCloseReplay = { currentCloseReplay() },
            onOpenWatch = { currentOpenWatch() },
            onOpenSos = { currentOpenSos() },
        )
    }

    val webView = remember(slot, pool) {
        when (slot) {
            WebSlot.EXPLORE -> pool.acquireExploreWebView(url, localeCode, callbacks)
            WebSlot.RESORT -> pool.acquireResortWebView(url, localeCode, callbacks)
            WebSlot.TUTORIALS -> pool.acquireTutorialsWebView(url, localeCode, callbacks)
        }
    }

    LaunchedEffect(slot, pool, url, localeCode) {
        when (slot) {
            WebSlot.EXPLORE -> pool.syncExploreWebView(url, localeCode, callbacks)
            WebSlot.RESORT -> pool.syncResortWebView(url, localeCode, callbacks)
            WebSlot.TUTORIALS -> pool.syncTutorialsWebView(url, localeCode, callbacks)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { webView.onPause() }
                Lifecycle.Event.ON_RESUME -> runCatching { webView.onResume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(slot, pool, webView) {
        onDispose {
            (webView.parent as? ViewGroup)?.removeView(webView)
            when (slot) {
                WebSlot.EXPLORE -> pool.releaseExploreWebView()
                WebSlot.RESORT -> pool.releaseResortWebView()
                WebSlot.TUTORIALS -> pool.releaseTutorialsWebView()
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                (webView.parent as? ViewGroup)?.removeView(webView)
                addView(
                    webView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        },
        update = { container ->
            if (webView.parent !== container) {
                (webView.parent as? ViewGroup)?.removeView(webView)
                container.removeAllViews()
                container.addView(
                    webView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        },
        modifier = modifier,
    )
}
