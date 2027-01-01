package app.skiresort3d.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.navigation.NavigationState
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.WebEngineView
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.navigation.NavigationHud
import app.skiresort3d.ui.navigation.SkiPlanDraftState
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import app.skiresort3d.ui.webview.PooledSkiResortWebView
import app.skiresort3d.ui.webview.WebSlot
import app.skiresort3d.ui.webview.WebViewPool

@Composable
fun Resort3dScreen(
    resortId: String,
    resortName: String,
    from: String?,
    localeCode: String,
    unitSystem: UnitSystem,
    strings: AppStrings,
    packRepository: PackRepository,
    webViewPool: WebViewPool,
    isLocating: Boolean,
    isWatchActive: Boolean = false,
    replaySession: ReplaySession? = null,
    skiPlanDraft: SkiPlanDraftState = SkiPlanDraftState(),
    resortRoutes: List<RouteEntity> = emptyList(),
    navigationState: NavigationState = NavigationState(),
    keepScreenOnNav: Boolean = true,
    routeUpdateVersion: Int? = null,
    onApplyRouteUpdate: () -> Unit = {},
    onDismissRouteUpdate: () -> Unit = {},
    onCloseReplay: (() -> Unit)? = null,
    onTogglePlan: () -> Unit = {},
    onTogglePlanCollapsed: (Boolean) -> Unit = {},
    onSetInteractionMode: (String) -> Unit = {},
    onToggleDrawMode: (Boolean) -> Unit = {},
    onUndoPlan: () -> Unit = {},
    onReversePlan: () -> Unit = {},
    onClearPlan: () -> Unit = {},
    onPlanTitleChange: (String) -> Unit = {},
    onOpenPlanFromWeb: () -> Unit = {},
    onPlanWaypointsFromWeb: (String) -> Unit = {},
    onPlanImportedFromWeb: (String, String) -> Unit = { _, _ -> },
    onUpdatePlanWaypoint: (Int, String, String) -> Unit = { _, _, _ -> },
    onDeletePlanWaypoint: (Int) -> Unit = {},
    onLoadSavedRoute: (RouteEntity) -> Unit = {},
    onDeleteSavedRoute: (String) -> Unit = {},
    onImportGpx: () -> Unit = {},
    onSavePlan: () -> Unit = {},
    onNavigatePlan: () -> Unit = {},
    onSharePlanGpx: () -> Unit = {},
    onClosePlan: () -> Unit = {},
    onSkipNavWaypoint: () -> Unit = {},
    onStopNav: () -> Unit = {},
    onRefreshLocation: () -> Unit,
    onOpenArPeaks: () -> Unit = {},
    onOpenWatch: () -> Unit = {},
    onOpenSos: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    DisposableEffect(replaySession) {
        if (replaySession != null && replaySession.useThreeJs) {
            if (replaySession.isMultiReplay) {
                webViewPool.setMultiReplay(WebSlot.RESORT, replaySession.replayJson)
            } else {
                webViewPool.setReplayTrack(WebSlot.RESORT, replaySession.replayJson)
            }
        }
        onDispose {
            if (replaySession != null) {
                if (replaySession.isMultiReplay) {
                    webViewPool.setMultiReplay(WebSlot.RESORT, null)
                } else {
                    webViewPool.setReplayTrack(WebSlot.RESORT, null)
                }
            }
        }
    }

    val url = remember(packRepository, resortId, from, localeCode) {
        packRepository.getWebAssetUri(
            view = WebEngineView.RESORT,
            resortId = resortId,
            from = from,
            localeCode = localeCode,
        )
    }
    val showPlanToolbar = skiPlanDraft.isOpen && skiPlanDraft.resortId == resortId && replaySession == null
    val showNavHud = navigationState.isActive && navigationState.route?.activityType == "ski" &&
        navigationState.route.resortId == resortId

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce)
            .navigationBarsPadding(),
    ) {
        Surface(
            color = Color.White,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = onBack,
                    color = AlpineBlue.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = if (from == "explore") strings.backToExplore else strings.backToList,
                        color = AlpineBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }

                Text(
                    text = resortName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF18334B),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (replaySession == null) {
                    Surface(
                        onClick = onTogglePlan,
                        color = if (showPlanToolbar) AlpineBlue else AlpineBlue.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Draw,
                                contentDescription = strings.planSkiBtn,
                                tint = if (showPlanToolbar) Color.White else AlpineBlue,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = strings.planSkiBtn,
                                color = if (showPlanToolbar) Color.White else AlpineBlue,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Surface(
                    color = OfflineGreenBg,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = strings.offlineReadyPill,
                        color = OfflineGreen,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }

                Surface(
                    onClick = onOpenArPeaks,
                    color = AlpineBlue.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Landscape,
                            contentDescription = "AR",
                            tint = AlpineBlue,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "AR",
                            color = AlpineBlue,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                        )
                    }
                }

                Surface(
                    onClick = onOpenWatch,
                    color = if (isWatchActive) OfflineGreen else AlpineBlue.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = if (isWatchActive) strings.watchActivePill else strings.watchBtnLabel,
                        color = if (isWatchActive) Color.White else AlpineBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    onClick = onOpenSos,
                    color = Color(0xFFDC2626),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = strings.sosBtnLabel,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                IconButton(
                    onClick = onRefreshLocation,
                    enabled = !isLocating,
                    modifier = Modifier.size(32.dp),
                ) {
                    if (isLocating) {
                        CircularProgressIndicator(
                            color = AlpineBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = strings.refreshLocationDesc,
                            tint = AlpineBlue,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            PooledSkiResortWebView(
                slot = WebSlot.RESORT,
                pool = webViewPool,
                url = url,
                localeCode = localeCode,
                modifier = Modifier.fillMaxSize(),
                onRequestOpenExplore = onBack,
                onRequestOpenPortal = onBack,
                onOpenSkiPlan = onOpenPlanFromWeb,
                onSkiPlanChanged = onPlanWaypointsFromWeb,
                onSkiPlanImported = onPlanImportedFromWeb,
                onCloseReplay = { onCloseReplay?.invoke() },
            )

            if (showNavHud) {
                Column(modifier = Modifier.align(Alignment.TopCenter)) {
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

            if (showPlanToolbar) {
                SkiPlanToolbar(
                    draft = skiPlanDraft,
                    unitSystem = unitSystem,
                    strings = strings,
                    resortRoutes = resortRoutes,
                    onToggleCollapsed = onTogglePlanCollapsed,
                    onSetInteractionMode = onSetInteractionMode,
                    onToggleDrawMode = onToggleDrawMode,
                    onUndo = onUndoPlan,
                    onReverse = onReversePlan,
                    onClear = onClearPlan,
                    onTitleChange = onPlanTitleChange,
                    onUpdateWaypoint = onUpdatePlanWaypoint,
                    onDeleteWaypoint = onDeletePlanWaypoint,
                    onLoadSavedRoute = onLoadSavedRoute,
                    onDeleteSavedRoute = onDeleteSavedRoute,
                    onImportGpx = onImportGpx,
                    onSave = onSavePlan,
                    onNavigate = onNavigatePlan,
                    onShareGpx = onSharePlanGpx,
                    onClose = onClosePlan,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
