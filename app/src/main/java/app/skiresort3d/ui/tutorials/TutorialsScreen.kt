package app.skiresort3d.ui.tutorials

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.WebEngineView
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.webview.PooledSkiResortWebView
import app.skiresort3d.ui.webview.WebSlot
import app.skiresort3d.ui.webview.WebViewPool

@Composable
fun TutorialsScreen(
    localeCode: String,
    packRepository: PackRepository,
    webViewPool: WebViewPool,
    onOpenResort: (String) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenPortal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val url = remember(localeCode) {
        packRepository.getWebAssetUri(
            view = WebEngineView.TUTORIALS,
            localeCode = localeCode,
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce),
    ) {
        PooledSkiResortWebView(
            slot = WebSlot.TUTORIALS,
            pool = webViewPool,
            url = url,
            localeCode = localeCode,
            modifier = Modifier.fillMaxSize(),
            onRequestOpenResort = { id, _ -> onOpenResort(id) },
            onRequestOpenExplore = onOpenExplore,
            onRequestOpenPortal = onOpenPortal,
        )
    }
}
