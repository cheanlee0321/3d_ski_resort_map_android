package app.skiresort3d.ui.explore

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.navigation.NavigationState
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.WebEngineView
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.navigation.NavigationHud
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.webview.PooledSkiResortWebView
import app.skiresort3d.ui.webview.WebSlot
import app.skiresort3d.ui.webview.WebViewPool

@Composable
fun ExploreScreen(
    localeCode: String,
    unitSystem: UnitSystem,
    strings: AppStrings,
    packRepository: PackRepository,
    webViewPool: WebViewPool,
    navigationState: NavigationState = NavigationState(),
    keepScreenOnNav: Boolean = true,
    routeUpdateVersion: Int? = null,
    onApplyRouteUpdate: () -> Unit = {},
    onDismissRouteUpdate: () -> Unit = {},
    onCloseReplay: () -> Unit = {},
    onSkipNavWaypoint: () -> Unit = {},
    onStopNav: () -> Unit = {},
    onOpenSos: () -> Unit = {},
    onOpenWatch: () -> Unit = {},
    isWatchActive: Boolean = false,
    onOpenResortFromExplore: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val url = remember(localeCode) {
        packRepository.getWebAssetUri(
            view = WebEngineView.EXPLORE,
            localeCode = localeCode,
        )
    }
    val activeNavRoute = navigationState.route
    val handledByThreeJs = activeNavRoute?.activityType == "ski" &&
        !activeNavRoute.resortId.isNullOrBlank() &&
        packRepository.isPackBundled(activeNavRoute.resortId)
    val showNavHud = navigationState.isActive && !handledByThreeJs

    LaunchedEffect(isWatchActive, webViewPool) {
        webViewPool.setWatchActive(isWatchActive)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce),
    ) {
        PooledSkiResortWebView(
            slot = WebSlot.EXPLORE,
            pool = webViewPool,
            url = url,
            localeCode = localeCode,
            modifier = Modifier.fillMaxSize(),
            onHistoryUrlChanged = { uri: Uri ->
                val resortId = uri.getQueryParameter("resort")
                if (!resortId.isNullOrBlank()) {
                    onOpenResortFromExplore(resortId)
                    webViewPool.resetExploreTo(url)
                }
            },
            onRequestOpenResort = { id, _ -> onOpenResortFromExplore(id) },
            onCloseReplay = onCloseReplay,
            onOpenWatch = onOpenWatch,
            onOpenSos = onOpenSos,
        )

        if (showNavHud) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                NavigationHud(
                    state = navigationState,
                    unitSystem = unitSystem,
                    keepScreenOn = keepScreenOnNav,
                    strings = strings,
                    onSkipNext = onSkipNavWaypoint,
                    onStop = onStopNav,
                )
                if (routeUpdateVersion != null) {
                    Surface(
                        color = Color(0xFFFEF3C7),
                        shadowElevation = 4.dp,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = strings.teamRouteUpdatedBanner(routeUpdateVersion),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF92400E),
                                modifier = Modifier.weight(1f),
                            )
                            androidx.compose.material3.TextButton(onClick = onDismissRouteUpdate) {
                                Text(strings.cancelBtn, fontSize = 11.sp, color = Color(0xFF92400E))
                            }
                            androidx.compose.material3.Button(
                                onClick = onApplyRouteUpdate,
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(strings.teamApplyUpdateBtn, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
