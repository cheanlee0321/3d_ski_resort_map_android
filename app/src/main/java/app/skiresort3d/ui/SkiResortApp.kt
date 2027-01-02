package app.skiresort3d.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.skiresort3d.BuildConfig
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.ui.ar.ArPeakFinderScreen
import app.skiresort3d.ui.explore.ExploreScreen
import app.skiresort3d.ui.i18n.appStringsFor
import app.skiresort3d.ui.navigation.NavigationViewModel
import app.skiresort3d.ui.navigation.RoutesToastEvent
import app.skiresort3d.ui.records.RecordsScreen
import app.skiresort3d.ui.records.RecordsToastEvent
import app.skiresort3d.ui.records.RecordsViewModel
import app.skiresort3d.ui.records.TrackDetailScreen
import app.skiresort3d.ui.resorts.ResortsListScreen
import app.skiresort3d.data.safety.WatchLastLocation
import app.skiresort3d.data.safety.WatchSessionRepository
import app.skiresort3d.service.TeamLocationBridge
import app.skiresort3d.service.TeamLocationService
import app.skiresort3d.ui.safety.SosSheet
import app.skiresort3d.ui.safety.WatchSessionSheet
import app.skiresort3d.ui.safety.readDeviceBatteryPct
import kotlinx.coroutines.launch
import app.skiresort3d.ui.settings.SettingsSheet
import app.skiresort3d.ui.team.TeamScreen
import app.skiresort3d.ui.team.TeamViewModel
import app.skiresort3d.ui.tutorials.TutorialsScreen
import app.skiresort3d.data.team.TeamQrHelper
import app.skiresort3d.service.BleSafetyRopeBridge
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrangeBg
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import app.skiresort3d.ui.theme.OnlineBlueBg
import app.skiresort3d.ui.update.AppUpdateDialog
import app.skiresort3d.ui.viewer.ReplaySession
import app.skiresort3d.ui.viewer.Resort3dScreen
import app.skiresort3d.ui.webview.WebSlot
import app.skiresort3d.ui.webview.WebViewPool

enum class AppTab(val icon: ImageVector) {
    RESORTS(Icons.Rounded.Landscape),
    EXPLORE(Icons.Rounded.Map),
    RECORDS(Icons.Rounded.Timeline),
    TEAM(Icons.Rounded.Groups),
    TUTORIALS(Icons.AutoMirrored.Rounded.MenuBook),
}

private data class ActiveResortOverlay(
    val resortId: String,
    val resortName: String,
    val from: String,
    val replaySession: ReplaySession? = null,
)

private data class PendingResortOpen(
    val resort: ResortItem,
    val from: String = "portal",
    val replaySession: ReplaySession? = null,
)

@Composable
fun SkiResortApp(
    viewModel: MainViewModel,
    recordsViewModel: RecordsViewModel,
    navigationViewModel: NavigationViewModel,
    teamViewModel: TeamViewModel,
    webViewPool: WebViewPool,
    pendingImportUri: Uri?,
    onImportUriHandled: () -> Unit,
    pendingTeamInviteCode: String? = null,
    onTeamInviteHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val locationEvent by viewModel.locationEvent.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val appUpdateToast by viewModel.appUpdateToast.collectAsStateWithLifecycle()
    val tracks by recordsViewModel.tracks.collectAsStateWithLifecycle()
    val activeRecording by recordsViewModel.activeRecording.collectAsStateWithLifecycle()
    val unfinishedTrack by recordsViewModel.unfinishedTrack.collectAsStateWithLifecycle()
    val selectedDetail by recordsViewModel.selectedDetail.collectAsStateWithLifecycle()
    val recordsToast by recordsViewModel.toastEvent.collectAsStateWithLifecycle()

    val savedRoutes by navigationViewModel.routes.collectAsStateWithLifecycle()
    val navState by navigationViewModel.navigationState.collectAsStateWithLifecycle()
    val skiPlanDraft by navigationViewModel.skiPlanDraft.collectAsStateWithLifecycle()
    val routesToast by navigationViewModel.toastEvent.collectAsStateWithLifecycle()

    val teamUiState by teamViewModel.uiState.collectAsStateWithLifecycle()
    val teammatesJson by teamViewModel.teammatesJson.collectAsStateWithLifecycle()
    val pendingRouteUpdate by teamViewModel.pendingRouteUpdate.collectAsStateWithLifecycle()
    val teamToast by teamViewModel.toastMessage.collectAsStateWithLifecycle()
    val watchRepo = remember(context) { WatchSessionRepository.getInstance(context) }
    val activeWatchSession by watchRepo.activeSession.collectAsStateWithLifecycle()
    val appScope = rememberCoroutineScope()

    val localeCode = state.settings.resolvedLocaleCode()
    val strings = remember(localeCode) { appStringsFor(localeCode) }
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableStateOf(AppTab.RESORTS) }
    var activeResort by remember { mutableStateOf<ActiveResortOverlay?>(null) }
    var exploreReplaySession by remember { mutableStateOf<ReplaySession?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showSosConfirm by remember { mutableStateOf(false) }
    var showSosSheet by remember { mutableStateOf(false) }
    var showArPeakFinder by remember { mutableStateOf(false) }
    val arDemSampler = remember(viewModel.packRepository) { DemElevationSampler(viewModel.packRepository) }
    var showWatchSheet by remember { mutableStateOf(false) }
    var watchBusy by remember { mutableStateOf(false) }
    var watchError by remember { mutableStateOf<String?>(null) }
    var missingPackOpen by remember { mutableStateOf<PendingResortOpen?>(null) }
    var showLocationDisclosure by remember { mutableStateOf(false) }
    var pendingActionAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    // Keep off-route threshold synced with Settings
    LaunchedEffect(state.settings.offRouteThresholdM) {
        navigationViewModel.setOffRouteThresholdM(state.settings.offRouteThresholdM)
    }

    // Push live user location into all pooled WebViews AND into NavigationEngine
    val liveLoc = activeRecording.lastLocation ?: state.userLocation
    LaunchedEffect(liveLoc) {
        BleSafetyRopeBridge.locationProvider = { liveLoc }
        webViewPool.setUserLocation(liveLoc)
        if (liveLoc != null) {
            navigationViewModel.onLocationUpdate(liveLoc)
            if (activeWatchSession?.isActive == true) {
                watchRepo.updateLocation(
                    WatchLastLocation(
                        lat = liveLoc.lat,
                        lon = liveLoc.lon,
                        ele = liveLoc.ele,
                        headingDeg = liveLoc.heading,
                        batteryPct = readDeviceBatteryPct(context),
                        updatedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    // Push live teammates into BOTH pooled WebViews (Spec §6 cross-engine rendering)
    LaunchedEffect(teammatesJson) {
        webViewPool.setTeammates(teammatesJson)
    }

    // Handle skiresort3d://join/<CODE> deep link (Spec §6)
    LaunchedEffect(pendingTeamInviteCode) {
        if (!pendingTeamInviteCode.isNullOrBlank()) {
            navigationViewModel.closeSkiPlan()
            webViewPool.setDrawMode(false)
            webViewPool.clearSkiPlan()
            activeResort = null
            recordsViewModel.closeTrackDetail()
            activeTab = AppTab.TEAM
            teamViewModel.joinTeam(pendingTeamInviteCode)
            onTeamInviteHandled()
        }
    }

    LaunchedEffect(teamToast) {
        teamToast?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            teamViewModel.consumeToast()
        }
    }

    LaunchedEffect(appUpdateToast) {
        when (appUpdateToast) {
            AppUpdateToastEvent.AlreadyUpToDate -> {
                snackbarHostState.showSnackbar(strings.updateAlreadyLatestToast)
                viewModel.consumeAppUpdateToast()
            }
            AppUpdateToastEvent.CheckFailed -> {
                snackbarHostState.showSnackbar(strings.updateCheckFailedToast)
                viewModel.consumeAppUpdateToast()
            }
            AppUpdateToastEvent.InstallLaunchFailed -> {
                snackbarHostState.showSnackbar(strings.updateInstallLaunchFailedToast)
                viewModel.consumeAppUpdateToast()
            }
            null -> Unit
        }
    }

    // Sync active Navigation route overlay to the correct WebView engine (Spec §8)
    LaunchedEffect(navState.isActive, navState.route?.id, navState.route?.updatedAtMs, navState.waypoints, navState.targetIndex) {
        val route = navState.route
        if (!navState.isActive || route == null) {
            webViewPool.setNavigationRoute(null, null)
        } else {
            val navJson = navigationViewModel.buildNavOverlayJson(navState)
            val useThreeJs = RecordOrganizer.effectiveCategory(route) == RecordCategory.RESORT_3D &&
                navigationViewModel.isBundledResort(route.resortId)
            webViewPool.setNavigationRoute(if (useThreeJs) WebSlot.RESORT else WebSlot.EXPLORE, navJson)
        }
    }

    val gpxPlanImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            navigationViewModel.importGpxIntoDraft(context, uri) { encodedJson ->
                webViewPool.setSkiPlanWaypoints(encodedJson)
            }
        }
    }

    // Sync ski plan interaction mode (browse / tap / draw) with Three.js
    LaunchedEffect(skiPlanDraft.isOpen, skiPlanDraft.interactionMode, skiPlanDraft.drawMode) {
        val mode = if (skiPlanDraft.isOpen) skiPlanDraft.interactionMode else "browse"
        webViewPool.setPlanInteractionMode(mode)
        if (!skiPlanDraft.isOpen) {
            webViewPool.clearSkiPlan()
        }
    }

    // Handle external "Open with" GPX/FIT/TCX intent
    LaunchedEffect(pendingImportUri) {
        if (pendingImportUri != null) {
            navigationViewModel.closeSkiPlan()
            webViewPool.setDrawMode(false)
            webViewPool.clearSkiPlan()
            activeResort = null
            activeTab = AppTab.RECORDS
            recordsViewModel.importFromUri(pendingImportUri, openAfterImport = true)
            onImportUriHandled()
        }
    }

    LaunchedEffect(recordsToast) {
        when (val evt = recordsToast) {
            is RecordsToastEvent.ImportSuccess -> {
                snackbarHostState.showSnackbar(strings.importSuccessToast(evt.title, evt.pointCount))
                recordsViewModel.consumeToast()
            }
            RecordsToastEvent.ImportFailed -> {
                snackbarHostState.showSnackbar(strings.importFailedToast)
                recordsViewModel.consumeToast()
            }
            is RecordsToastEvent.BatchUpdated -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.batchUpdatedToast(evt.count))
                recordsViewModel.consumeToast()
            }
            is RecordsToastEvent.BatchDeleted -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.batchDeletedToast(evt.count))
                recordsViewModel.consumeToast()
            }
            is RecordsToastEvent.ZipExported -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.zipExportedToast(evt.count))
                recordsViewModel.consumeToast()
            }
            RecordsToastEvent.ZipExportFailed -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.zipExportFailedToast)
                recordsViewModel.consumeToast()
            }
            is RecordsToastEvent.AutoClassified -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.autoClassifiedToast(evt.count))
                recordsViewModel.consumeToast()
            }
            null -> Unit
        }
    }

    LaunchedEffect(routesToast) {
        when (val evt = routesToast) {
            is RoutesToastEvent.Saved -> {
                snackbarHostState.showSnackbar(strings.routeSavedToast(evt.title))
                navigationViewModel.consumeToast()
            }
            RoutesToastEvent.NoRouteToSave -> {
                snackbarHostState.showSnackbar(strings.noExploreRouteToast)
                navigationViewModel.consumeToast()
            }
            RoutesToastEvent.ImportFailed -> {
                snackbarHostState.showSnackbar(strings.importFailedToast)
                navigationViewModel.consumeToast()
            }
            RoutesToastEvent.ExportFailed -> {
                snackbarHostState.showSnackbar(strings.openInBrowserError)
                navigationViewModel.consumeToast()
            }
            RoutesToastEvent.OutOfResortBounds -> {
                snackbarHostState.showSnackbar(strings.navOutOfResortBoundsToast)
                navigationViewModel.consumeToast()
            }
            is RoutesToastEvent.BatchUpdated -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.batchUpdatedToast(evt.count))
                navigationViewModel.consumeToast()
            }
            is RoutesToastEvent.BatchDeleted -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.batchDeletedToast(evt.count))
                navigationViewModel.consumeToast()
            }
            is RoutesToastEvent.ZipExported -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.zipExportedToast(evt.count))
                navigationViewModel.consumeToast()
            }
            is RoutesToastEvent.AutoClassified -> {
                snackbarHostState.showSnackbar(strings.recordsOrg.autoClassifiedToast(evt.count))
                navigationViewModel.consumeToast()
            }
            null -> Unit
        }
    }

    DisposableEffect(exploreReplaySession) {
        val session = exploreReplaySession
        if (session != null) {
            if (session.isMultiReplay) {
                webViewPool.setMultiReplay(WebSlot.EXPLORE, session.replayJson)
            } else {
                webViewPool.setReplayTrack(WebSlot.EXPLORE, session.replayJson)
            }
        }
        onDispose {
            if (session != null) {
                if (session.isMultiReplay) {
                    webViewPool.setMultiReplay(WebSlot.EXPLORE, null)
                } else {
                    webViewPool.setReplayTrack(WebSlot.EXPLORE, null)
                }
            }
        }
    }

    val openResort: (String, String, ReplaySession?) -> Unit = { resortId, from, replay ->
        if (replay != null) {
            exploreReplaySession = null
        }
        if (skiPlanDraft.isOpen && skiPlanDraft.resortId != resortId) {
            navigationViewModel.closeSkiPlan()
            webViewPool.setDrawMode(false)
            webViewPool.clearSkiPlan()
        }
        val resort = state.catalog?.resorts?.firstOrNull { it.id == resortId }
        if (resort != null && !resort.packBundled && !viewModel.packRepository.isPackBundled(resortId)) {
            missingPackOpen = PendingResortOpen(resort = resort, from = from, replaySession = replay)
        } else {
            val name = resort?.displayName(localeCode) ?: resortId
            activeResort = ActiveResortOverlay(
                resortId = resortId,
                resortName = name,
                from = from,
                replaySession = replay,
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val pending = pendingActionAfterPermission
        pendingActionAfterPermission = null
        if (granted) pending?.invoke() else viewModel.reportPermissionDenied()
    }

    val importTrackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) recordsViewModel.importFromUri(uri, openAfterImport = true) }

    val importRouteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) navigationViewModel.importGpxRoute(uri) }

    val runWithLocationPermission: (() -> Unit) -> Unit = { action ->
        if (viewModel.hasLocationPermission()) action()
        else {
            pendingActionAfterPermission = action
            showLocationDisclosure = true
        }
    }

    val requestLocationFlow: (Boolean, String?) -> Unit = { autoOpenIfClose, activeResortId ->
        runWithLocationPermission {
            viewModel.locateNearestResort(autoOpenIfClose = autoOpenIfClose, activeResortId = activeResortId)
        }
    }

    val launchNavigationForRoute: (RouteEntity) -> Unit = { route ->
        runWithLocationPermission {
            navigationViewModel.startNavigationAsync(route, state.settings.offRouteThresholdM) { started ->
                if (started) {
                    if (RecordOrganizer.effectiveCategory(route) == RecordCategory.RESORT_3D &&
                        navigationViewModel.isBundledResort(route.resortId)
                    ) {
                        openResort(route.resortId!!, "portal", null)
                    } else {
                        activeResort = null
                        activeTab = AppTab.EXPLORE
                    }
                }
            }
        }
    }

    LaunchedEffect(locationEvent) {
        val evt = locationEvent
        if (evt is NearestLocationUiEvent.AutoOpenResort) {
            viewModel.consumeLocationEvent()
            val resort = evt.candidate.resort
            val dStr = GeoUtils.formatDistance(evt.candidate.distanceKm, state.settings.unitSystem)
            val name = resort.displayName(localeCode)
            if (resort.packBundled || viewModel.packRepository.isPackBundled(resort.id)) {
                openResort(resort.id, "portal", null)
                snackbarHostState.showSnackbar(strings.autoOpenedResortToast(name, dStr))
            } else {
                missingPackOpen = PendingResortOpen(resort = resort, from = "portal", replaySession = null)
            }
        }
    }

    val matchedResortForDefaultMode = remember(liveLoc, state.catalog) {
        val resorts = state.catalog?.resorts.orEmpty()
        if (liveLoc != null && resorts.isNotEmpty()) {
            DemElevationSampler.findContainingResort(liveLoc.lat, liveLoc.lon, resorts)
        } else null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                NavigationBar(containerColor = Color.White) {
                    AppTab.entries.forEach { tab ->
                        val label = when (tab) {
                            AppTab.RESORTS -> strings.tabResorts
                            AppTab.EXPLORE -> strings.tabExplore
                            AppTab.RECORDS -> strings.tabRecords
                            AppTab.TEAM -> strings.tabTeam
                            AppTab.TUTORIALS -> strings.tabTutorials
                        }
                        NavigationBarItem(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = { Icon(tab.icon, contentDescription = label) },
                            label = {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (activeTab == tab) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AlpineBlue,
                                selectedTextColor = AlpineBlue,
                                unselectedIconColor = AlpineMuted,
                                unselectedTextColor = AlpineMuted,
                                indicatorColor = AlpineBlue.copy(alpha = 0.12f),
                            ),
                        )
                    }
                }
            },
        ) { innerPadding ->
            val contentMod = Modifier
                .fillMaxSize()
                .padding(innerPadding)

            when (activeTab) {
                AppTab.RESORTS -> ResortsListScreen(
                    state = state,
                    strings = strings,
                    localeCode = localeCode,
                    onSearchChange = viewModel::updateSearchQuery,
                    onTogglePrefecture = viewModel::togglePrefecture,
                    onToggleExpandAll = viewModel::toggleExpandCollapseAll,
                    onOpenResort = { resort -> openResort(resort.id, "portal", null) },
                    onDownloadPack = { resortId, onDone ->
                        viewModel.downloadResortPack(resortId) {
                            webViewPool.invalidateResort(resortId)
                            onDone()
                        }
                    },
                    onDeletePack = { resortId ->
                        viewModel.deleteDownloadedPack(resortId) {
                            webViewPool.invalidateResort(resortId)
                        }
                    },
                    onRequestNearestResort = { requestLocationFlow(true, null) },
                    onOpenSettings = { showSettings = true },
                    modifier = contentMod,
                )

                AppTab.EXPLORE -> Box(modifier = contentMod) {
                    ExploreScreen(
                        localeCode = localeCode,
                        unitSystem = state.settings.unitSystem,
                        strings = strings,
                        packRepository = viewModel.packRepository,
                        webViewPool = webViewPool,
                        navigationState = navState,
                        keepScreenOnNav = state.settings.keepScreenOnNav,
                        routeUpdateVersion = pendingRouteUpdate?.version,
                        onApplyRouteUpdate = {
                            teamViewModel.acceptPendingRouteUpdate()?.let { updated ->
                                launchNavigationForRoute(teamViewModel.toRouteEntity(updated))
                            }
                        },
                        onDismissRouteUpdate = teamViewModel::dismissPendingRouteUpdate,
                        onCloseReplay = {
                            exploreReplaySession?.let { sess ->
                                if (sess.isMultiReplay) {
                                    webViewPool.setMultiReplay(WebSlot.EXPLORE, null)
                                } else {
                                    webViewPool.setReplayTrack(WebSlot.EXPLORE, null)
                                }
                            }
                            exploreReplaySession = null
                        },
                        onSkipNavWaypoint = navigationViewModel::skipNextWaypoint,
                        onStopNav = {
                            teamViewModel.onStopNavigatingTeamRoute()
                            navigationViewModel.stopNavigation()
                        },
                        onOpenResortFromExplore = { resortId -> openResort(resortId, "explore", null) },
                        onOpenSos = { showSosConfirm = true },
                        onOpenWatch = {
                            watchError = null
                            showWatchSheet = true
                        },
                        isWatchActive = activeWatchSession?.isActive == true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                AppTab.RECORDS -> RecordsScreen(
                    tracks = tracks,
                    routes = savedRoutes,
                    resorts = state.catalog?.resorts.orEmpty(),
                    localeCode = localeCode,
                    activeRecording = activeRecording,
                    unfinishedTrack = unfinishedTrack,
                    defaultActivityType = if (matchedResortForDefaultMode != null) "ski" else "hike",
                    recordingIntervalSec = state.settings.recordingIntervalSec,
                    unitSystem = state.settings.unitSystem,
                    strings = strings,
                    onStartRecording = { mode ->
                        runWithLocationPermission {
                            recordsViewModel.startRecording(
                                context = context,
                                activityType = mode,
                                intervalSec = state.settings.recordingIntervalSec,
                                matchedResort = matchedResortForDefaultMode,
                            )
                        }
                    },
                    onPauseRecording = { recordsViewModel.pauseRecording(context) },
                    onResumeRecording = { recordsViewModel.resumeRecording(context) },
                    onStopRecording = { recordsViewModel.stopRecording(context) },
                    onResumeUnfinished = { t ->
                        runWithLocationPermission {
                            recordsViewModel.startRecording(
                                context = context,
                                activityType = t.activityType,
                                intervalSec = state.settings.recordingIntervalSec,
                                matchedResort = t.resortId?.let { id -> state.catalog?.resorts?.firstOrNull { it.id == id } },
                                resumeTrackId = t.id,
                            )
                        }
                    },
                    onFinalizeUnfinished = { t -> recordsViewModel.finalizeUnfinishedTrack(t.id) },
                    onImportClick = { importTrackLauncher.launch(arrayOf("*/*")) },
                    onImportRouteClick = { importRouteLauncher.launch(arrayOf("*/*")) },
                    onOpenTrack = { t -> recordsViewModel.openTrackDetail(t.id) },
                    onQuickReplayTrack = { t ->
                        recordsViewModel.buildReplaySessionForTrack(t.id) { session ->
                            if (session != null) {
                                if (session.useThreeJs && session.resortId != null) {
                                    openResort(session.resortId, "portal", session)
                                } else {
                                    exploreReplaySession = session
                                    activeTab = AppTab.EXPLORE
                                }
                            }
                        }
                    },
                    onToggleTrackStar = { t -> recordsViewModel.toggleTrackStar(t.id, t.isStarred) },
                    onBatchUpdateTracks = { ids, cat, rid, reg, loc ->
                        recordsViewModel.batchUpdateTracks(ids, cat, rid, reg, loc)
                    },
                    onBatchDeleteTracks = { ids -> recordsViewModel.batchDeleteTracks(ids) },
                    onExportTracksZip = { ids -> recordsViewModel.exportTracksZip(context, ids) },
                    onAutoClassifyTracks = { recordsViewModel.autoClassifyAllTracks() },
                    onNavigateRoute = { r ->
                        teamViewModel.onStopNavigatingTeamRoute()
                        launchNavigationForRoute(r)
                    },
                    onShareRoute = { r -> navigationViewModel.shareRouteGpx(context, r) },
                    onDeleteRoute = { r -> navigationViewModel.deleteRoute(r.id) },
                    onEditRouteMeta = { r, meta ->
                        navigationViewModel.updateRouteMeta(
                            routeId = r.id,
                            title = meta.title,
                            category = meta.category,
                            resortId = meta.resortId,
                            regionName = meta.regionName,
                            locationLabel = meta.locationLabel,
                            notes = meta.notes,
                        )
                    },
                    onToggleRouteStar = { r -> navigationViewModel.toggleRouteStar(r.id, r.isStarred) },
                    onBatchUpdateRoutes = { ids, cat, rid, reg, loc ->
                        navigationViewModel.batchUpdateRoutes(ids, cat, rid, reg, loc)
                    },
                    onBatchDeleteRoutes = { ids -> navigationViewModel.batchDeleteRoutes(ids) },
                    onExportRoutesZip = { ids -> navigationViewModel.exportRoutesZip(context, ids) },
                    onAutoClassifyRoutes = { navigationViewModel.autoClassifyAllRoutes() },
                    modifier = contentMod,
                )

                AppTab.TEAM -> TeamScreen(
                    uiState = teamUiState,
                    userLocation = liveLoc,
                    savedRoutes = savedRoutes,
                    unitSystem = state.settings.unitSystem,
                    strings = strings,
                    onSignInDemo = { name -> teamViewModel.signIn(displayName = name) },
                    onSignInGoogle = { teamViewModel.signInWithGoogle(context) },
                    onSignOut = { teamViewModel.signOut(context) },
                    onCreateTeam = teamViewModel::createTeam,
                    onJoinTeam = teamViewModel::joinTeam,
                    onSelectTeam = teamViewModel::selectTeam,
                    onScanQrToJoin = {
                        TeamQrHelper.scanInviteQrCode(
                            context = context,
                            onCodeScanned = { code -> teamViewModel.joinTeam(code) },
                            onError = { msg -> teamViewModel.showMessage(msg) },
                        )
                    },
                    onLeaveTeam = { teamViewModel.leaveTeam(context) },
                    onDisbandTeam = { teamViewModel.disbandTeam(context) },
                    onShareInvite = { teamUiState.team?.let { teamViewModel.shareInviteLink(context, it) } },
                    onToggleSharing = { enable, interval, autoStop ->
                        if (enable) {
                            runWithLocationPermission {
                                teamViewModel.toggleLocationSharing(context, true, interval, autoStop)
                            }
                        } else {
                            teamViewModel.toggleLocationSharing(context, false, interval, autoStop)
                        }
                    },
                    onTransferCaptain = teamViewModel::transferCaptain,
                    onKickMember = teamViewModel::kickMember,
                    onOpenNiseko3d = {
                        val activeRouteResortId = teamUiState.team?.activeRouteId
                            ?.let { id -> teamUiState.teamRoutes.firstOrNull { it.id == id }?.resortId }
                            ?.takeIf { it.isNotBlank() }
                        if (activeRouteResortId != null) {
                            openResort(activeRouteResortId, "portal", null)
                        } else {
                            activeTab = AppTab.RESORTS
                        }
                    },
                    onOpenExploreMap = { activeTab = AppTab.EXPLORE },
                    onPublishRoute = { r -> teamViewModel.publishRoute(r, setActive = true) },
                    onNavigateTeamRoute = { shared ->
                        teamViewModel.onStartNavigatingTeamRoute(shared)
                        launchNavigationForRoute(teamViewModel.toRouteEntity(shared))
                    },
                    onSaveTeamRouteCopy = teamViewModel::saveCopyToMyRoutes,
                    onBumpTeamRoute = teamViewModel::bumpRouteVersion,
                    onSetActiveTeamRoute = teamViewModel::setActiveTeamRoute,
                    onDeleteTeamRoute = teamViewModel::deleteTeamRoute,
                    onStartGroupSession = { title, mode ->
                        val resortId = matchedResortForDefaultMode?.id
                            ?: teamUiState.team?.activeRouteId
                                ?.let { id -> teamUiState.teamRoutes.firstOrNull { it.id == id }?.resortId }
                                ?.takeIf { it.isNotBlank() }
                        teamViewModel.startGroupSession(title, mode, resortId)
                    },
                    onToggleGroupConsent = teamViewModel::setGroupConsent,
                    onStopAndMergeSession = { teamViewModel.stopAndMergeGroupSession(activeRecording.trackId) },
                    onOpenMultiReplay = { sess, selectedUids ->
                        val rs = teamViewModel.buildMultiReplaySession(sess, selectedUids)
                        if (rs != null) {
                            if (rs.useThreeJs && rs.resortId != null) {
                                openResort(rs.resortId, "portal", rs)
                            } else {
                                exploreReplaySession = rs
                                activeTab = AppTab.EXPLORE
                            }
                        } else {
                            teamViewModel.showMessage("Replay data unavailable or still loading")
                        }
                    },
                    onShareMergedGpx = { sess -> teamViewModel.shareMergedGpx(context, sess) },
                    onShareMemberGpx = { sess, summary -> teamViewModel.shareMemberGpx(context, sess, summary) },
                    onDeleteSession = teamViewModel::deleteCompletedSession,
                    onRopeToast = { msg -> teamViewModel.showMessage(msg) },
                    modifier = contentMod,
                )

                AppTab.TUTORIALS -> TutorialsScreen(
                    localeCode = localeCode,
                    packRepository = viewModel.packRepository,
                    webViewPool = webViewPool,
                    onOpenResort = { resortId -> openResort(resortId, "portal", null) },
                    onOpenExplore = { activeTab = AppTab.EXPLORE },
                    onOpenPortal = { activeTab = AppTab.RESORTS },
                    modifier = contentMod,
                )
            }
        }

        selectedDetail?.let { detail ->
            TrackDetailScreen(
                detail = detail,
                resorts = state.catalog?.resorts.orEmpty(),
                localeCode = localeCode,
                unitSystem = state.settings.unitSystem,
                strings = strings,
                onBack = { recordsViewModel.closeTrackDetail() },
                onUpdateMeta = { meta ->
                    recordsViewModel.updateTrackMeta(
                        trackId = detail.track.id,
                        title = meta.title,
                        category = meta.category,
                        resortId = meta.resortId,
                        regionName = meta.regionName,
                        locationLabel = meta.locationLabel,
                        notes = meta.notes,
                    )
                },
                onToggleStar = { recordsViewModel.toggleTrackStar(detail.track.id, detail.track.isStarred) },
                onSwitchMode = { mode -> recordsViewModel.switchActivityType(detail.track.id, mode) },
                onDelete = { recordsViewModel.deleteTrack(detail.track.id) },
                onShareGpx = { recordsViewModel.exportTrackGpx(context, detail.track.id) },
                onReplay3d = {
                    val session = recordsViewModel.buildReplaySession(detail)
                    if (session != null) {
                        recordsViewModel.closeTrackDetail()
                        if (session.useThreeJs && session.resortId != null) {
                            openResort(session.resortId, "portal", session)
                        } else {
                            exploreReplaySession = session
                            activeTab = AppTab.EXPLORE
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        activeResort?.let { overlay ->
            Resort3dScreen(
                resortId = overlay.resortId,
                resortName = overlay.resortName,
                from = overlay.from,
                localeCode = localeCode,
                unitSystem = state.settings.unitSystem,
                strings = strings,
                packRepository = viewModel.packRepository,
                webViewPool = webViewPool,
                isLocating = state.isLocating,
                isWatchActive = activeWatchSession?.isActive == true,
                replaySession = overlay.replaySession,
                skiPlanDraft = skiPlanDraft,
                resortRoutes = remember(savedRoutes, overlay.resortId) {
                    savedRoutes.filter { it.activityType == "ski" && (it.resortId == null || it.resortId == overlay.resortId) }
                },
                navigationState = navState,
                keepScreenOnNav = state.settings.keepScreenOnNav,
                routeUpdateVersion = pendingRouteUpdate?.version,
                onApplyRouteUpdate = {
                    teamViewModel.acceptPendingRouteUpdate()?.let { updated ->
                        launchNavigationForRoute(teamViewModel.toRouteEntity(updated))
                    }
                },
                onDismissRouteUpdate = teamViewModel::dismissPendingRouteUpdate,
                onCloseReplay = {
                    if (overlay.replaySession != null) {
                        activeResort = null
                    }
                },
                onTogglePlan = {
                    if (skiPlanDraft.isOpen && skiPlanDraft.resortId == overlay.resortId) {
                        navigationViewModel.setPlanCollapsed(!skiPlanDraft.isCollapsed)
                    } else {
                        navigationViewModel.openSkiPlan(overlay.resortId, overlay.resortName)
                        webViewPool.setSkiPlanWaypoints("[]")
                    }
                },
                onTogglePlanCollapsed = navigationViewModel::setPlanCollapsed,
                onSetInteractionMode = { mode ->
                    navigationViewModel.setInteractionMode(mode)
                    webViewPool.setPlanInteractionMode(mode)
                },
                onToggleDrawMode = { enabled -> navigationViewModel.setDrawMode(enabled) },
                onUndoPlan = { webViewPool.undoSkiPlan() },
                onReversePlan = {
                    val encoded = navigationViewModel.reverseDraftWaypoints()
                    webViewPool.setSkiPlanWaypoints(encoded)
                },
                onClearPlan = { webViewPool.clearSkiPlan() },
                onPlanTitleChange = navigationViewModel::updateDraftTitle,
                onOpenPlanFromWeb = {
                    if (skiPlanDraft.isOpen && skiPlanDraft.resortId == overlay.resortId) {
                        navigationViewModel.setPlanCollapsed(false)
                    } else {
                        navigationViewModel.openSkiPlan(overlay.resortId, overlay.resortName)
                        webViewPool.setSkiPlanWaypoints("[]")
                    }
                },
                onPlanWaypointsFromWeb = navigationViewModel::onWebWaypointsChanged,
                onPlanImportedFromWeb = { importedTitle, rawJson ->
                    navigationViewModel.importAutoRouteIntoDraft(
                        resortId = overlay.resortId,
                        resortName = overlay.resortName,
                        title = importedTitle,
                        rawJson = rawJson,
                    )?.let { encoded ->
                        webViewPool.setSkiPlanWaypoints(encoded)
                    }
                },
                onUpdatePlanWaypoint = { idx, name, note ->
                    navigationViewModel.updateWaypointMeta(idx, name, note)
                    webViewPool.setSkiPlanWaypoints(navigationViewModel.encodeDraftWaypointsJson())
                },
                onDeletePlanWaypoint = { idx ->
                    navigationViewModel.deleteDraftWaypoint(idx)
                    webViewPool.setSkiPlanWaypoints(navigationViewModel.encodeDraftWaypointsJson())
                },
                onLoadSavedRoute = { route ->
                    val encoded = navigationViewModel.loadSavedRouteIntoDraft(route)
                    webViewPool.setSkiPlanWaypoints(encoded)
                },
                onDeleteSavedRoute = navigationViewModel::deleteRoute,
                onImportGpx = {
                    gpxPlanImportLauncher.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "*/*"))
                },
                onSavePlan = { navigationViewModel.saveCurrentSkiPlan(startNavAfter = false) },
                onNavigatePlan = {
                    runWithLocationPermission {
                        teamViewModel.onStopNavigatingTeamRoute()
                        navigationViewModel.saveCurrentSkiPlan(startNavAfter = true)
                    }
                },
                onSharePlanGpx = { navigationViewModel.shareDraftAsGpx(context) },
                onClosePlan = {
                    navigationViewModel.closeSkiPlan()
                    webViewPool.setDrawMode(false)
                    webViewPool.clearSkiPlan()
                },
                onSkipNavWaypoint = navigationViewModel::skipNextWaypoint,
                onStopNav = {
                    teamViewModel.onStopNavigatingTeamRoute()
                    navigationViewModel.stopNavigation()
                },
                onRefreshLocation = { requestLocationFlow(false, overlay.resortId) },
                onOpenArPeaks = { showArPeakFinder = true },
                onOpenWatch = {
                    watchError = null
                    showWatchSheet = true
                },
                onOpenSos = { showSosConfirm = true },
                onBack = {
                    navigationViewModel.closeSkiPlan()
                    webViewPool.setDrawMode(false)
                    webViewPool.clearSkiPlan()
                    activeResort = null
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (showLocationDisclosure) {
        AlertDialog(
            onDismissRequest = {
                showLocationDisclosure = false
                pendingActionAfterPermission = null
            },
            title = { Text(strings.locationDisclosureTitle, fontWeight = FontWeight.Bold) },
            text = { Text(strings.locationDisclosureBody, fontSize = 14.sp, lineHeight = 20.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLocationDisclosure = false
                        val perms = buildList {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }.toTypedArray()
                        permissionLauncher.launch(perms)
                    },
                ) {
                    Text(strings.locationDisclosureAgree, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showLocationDisclosure = false
                        pendingActionAfterPermission = null
                    },
                ) {
                    Text(strings.locationDisclosureCancel)
                }
            },
        )
    }

    when (val evt = locationEvent) {
        is NearestLocationUiEvent.ShowNearestCandidates -> {
            val radiusText = GeoUtils.formatRadiusLabel(state.settings.nearestRadiusKm, state.settings.unitSystem)
            AlertDialog(
                onDismissRequest = { viewModel.consumeLocationEvent() },
                title = { Text(strings.nearestCandidatesTitle, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (evt.isOutsideJapan) {
                            Surface(color = BcOrangeBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = strings.outsideJapanNotice,
                                    color = Color(0xFF8A4B00),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        } else {
                            Text(strings.nearestCandidatesSubtitle(radiusText), fontSize = 13.sp, color = AlpineMuted)
                        }
                        evt.candidates.forEach { cand ->
                            val resort = cand.resort
                            val dStr = GeoUtils.formatDistance(cand.distanceKm, state.settings.unitSystem)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, AlpineBorder),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    viewModel.consumeLocationEvent()
                                    openResort(resort.id, "portal", null)
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(resort.displayName(localeCode), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AlpineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = if (resort.packBundled) strings.packReadyBadge else strings.devPackNotBundledBadge,
                                            fontSize = 10.sp,
                                            color = if (resort.packBundled) OfflineGreen else AlpineMuted,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Surface(color = if (resort.packBundled) OfflineGreenBg else OnlineBlueBg, shape = RoundedCornerShape(999.dp)) {
                                        Text(
                                            text = dStr,
                                            color = if (resort.packBundled) OfflineGreen else AlpineBlue,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.consumeLocationEvent() }) { Text(strings.cancelBtn) }
                },
            )
        }

        NearestLocationUiEvent.PermissionDenied -> {
            AlertDialog(
                onDismissRequest = { viewModel.consumeLocationEvent() },
                title = { Text(strings.locationPermissionDeniedTitle, fontWeight = FontWeight.Bold) },
                text = { Text(strings.locationPermissionDeniedBody, fontSize = 14.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.consumeLocationEvent()
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            })
                        }
                    }) { Text(strings.openAppSettingsBtn, fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { viewModel.consumeLocationEvent() }) { Text(strings.cancelBtn) } },
            )
        }

        NearestLocationUiEvent.GpsDisabled -> {
            AlertDialog(
                onDismissRequest = { viewModel.consumeLocationEvent() },
                title = { Text(strings.gpsDisabledTitle, fontWeight = FontWeight.Bold) },
                text = { Text(strings.gpsDisabledBody, fontSize = 14.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.consumeLocationEvent()
                        runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                    }) { Text(strings.openLocationSettingsBtn, fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { viewModel.consumeLocationEvent() }) { Text(strings.cancelBtn) } },
            )
        }

        NearestLocationUiEvent.Timeout -> {
            AlertDialog(
                onDismissRequest = { viewModel.consumeLocationEvent() },
                title = { Text(strings.locationTimeoutTitle, fontWeight = FontWeight.Bold) },
                text = { Text(strings.locationTimeoutBody, fontSize = 14.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.consumeLocationEvent()
                        requestLocationFlow(activeResort == null, activeResort?.resortId)
                    }) { Text(strings.retryBtn, fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { viewModel.consumeLocationEvent() }) { Text(strings.cancelBtn) } },
            )
        }

        is NearestLocationUiEvent.Error -> {
            AlertDialog(
                onDismissRequest = { viewModel.consumeLocationEvent() },
                title = { Text(strings.locationTimeoutTitle, fontWeight = FontWeight.Bold) },
                text = { Text(evt.message, fontSize = 14.sp) },
                confirmButton = { TextButton(onClick = { viewModel.consumeLocationEvent() }) { Text(strings.cancelBtn, fontWeight = FontWeight.Bold) } },
            )
        }

        is NearestLocationUiEvent.OutOfResortRange -> {
            val resortName = state.catalog?.resorts
                ?.firstOrNull { it.id == evt.resortId }
                ?.displayName(localeCode)
                ?: activeResort?.resortName
                ?: evt.resortId
            val distText = GeoUtils.formatDistance(evt.distanceKm, state.settings.unitSystem)
            val limitText = GeoUtils.formatRadiusLabel(evt.limitKm, state.settings.unitSystem)
            AlertDialog(
                onDismissRequest = { viewModel.consumeLocationEvent() },
                title = { Text(strings.outOfResortRangeTitle, fontWeight = FontWeight.Bold) },
                text = { Text(strings.outOfResortRangeBody(resortName, distText, limitText), fontSize = 14.sp) },
                confirmButton = {
                    TextButton(onClick = { viewModel.consumeLocationEvent() }) {
                        Text(strings.cancelBtn, fontWeight = FontWeight.Bold)
                    }
                },
            )
        }

        is NearestLocationUiEvent.AutoOpenResort, null -> Unit
    }

    if (showSosConfirm) {
        AlertDialog(
            onDismissRequest = { showSosConfirm = false },
            title = { Text(strings.sosConfirmTitle, fontWeight = FontWeight.ExtraBold, color = Color(0xFFDC2626)) },
            text = { Text(strings.sosConfirmBody, fontSize = 14.sp, lineHeight = 20.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSosConfirm = false
                        showSosSheet = true
                    },
                ) {
                    Text(strings.sosConfirmOpenBtn, fontWeight = FontWeight.ExtraBold, color = Color(0xFFDC2626))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSosConfirm = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    if (showArPeakFinder) {
        val arResortId = activeResort?.resortId ?: matchedResortForDefaultMode?.id
        val arResortItem = state.catalog?.resorts?.firstOrNull { it.id == arResortId }
        val arResortName = activeResort?.resortName ?: arResortItem?.displayName(localeCode)
        val obsLat = liveLoc?.lat ?: arResortItem?.lat ?: 36.700
        val obsLon = liveLoc?.lon ?: arResortItem?.lon ?: 137.818
        val obsEle = liveLoc?.ele?.takeIf { it > 1.0 } ?: arResortItem?.midEle ?: 1200.0
        ArPeakFinderScreen(
            resortId = arResortId,
            resortName = arResortName,
            observerLat = obsLat,
            observerLon = obsLon,
            observerEleM = obsEle,
            localeCode = localeCode,
            packRepository = viewModel.packRepository,
            demSampler = arDemSampler,
            onClose = { showArPeakFinder = false },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (showSosSheet) {
        val sosResortId = activeResort?.resortId ?: matchedResortForDefaultMode?.id
        val sosResortName = activeResort?.resortName ?: matchedResortForDefaultMode?.displayName(localeCode)
        SosSheet(
            resortId = sosResortId,
            resortName = sosResortName,
            location = liveLoc,
            localeCode = localeCode,
            strings = strings,
            activeWatchShareUrl = activeWatchSession?.takeIf { it.isActive }?.let { watchRepo.buildShareUrl(it) },
            isWatchSosMarked = activeWatchSession?.status == app.skiresort3d.data.safety.WatchSession.STATUS_SOS,
            onMarkWatchSos = activeWatchSession?.takeIf { it.isActive }?.let {
                {
                    appScope.launch {
                        val res = watchRepo.markSos()
                        res.onFailure { err ->
                            snackbarHostState.showSnackbar(err.message ?: "Failed to flag Watch SOS")
                        }
                    }
                }
            },
            onDismiss = { showSosSheet = false },
        )
    }

    if (showWatchSheet) {
        val targetResortId = activeResort?.resortId
        val targetResortName = activeResort?.resortName ?: ""
        WatchSessionSheet(
            activeSession = activeWatchSession,
            shareUrl = activeWatchSession?.let { watchRepo.buildShareUrl(it) },
            defaultSkierName = teamUiState.user?.displayName ?: "Skier",
            resortName = targetResortName.ifBlank { null },
            isBusy = watchBusy,
            errorText = watchError,
            strings = strings,
            onStartSession = { skierName, expectedReturnAtMs, bufferMinutes, note ->
                runWithLocationPermission {
                    watchBusy = true
                    watchError = null
                    appScope.launch {
                        val initLoc = liveLoc?.let {
                            WatchLastLocation(
                                lat = it.lat,
                                lon = it.lon,
                                ele = it.ele,
                                headingDeg = it.heading,
                                batteryPct = readDeviceBatteryPct(context),
                                updatedAtMs = System.currentTimeMillis(),
                            )
                        }
                        val res = watchRepo.startSession(
                            skierName = skierName,
                            resortId = targetResortId,
                            resortName = targetResortName,
                            expectedReturnAtMs = expectedReturnAtMs,
                            bufferMinutes = bufferMinutes,
                            note = note,
                            initialLocation = initLoc,
                        )
                        watchBusy = false
                        res.onSuccess {
                            if (!TeamLocationBridge.state.value.isSharing) {
                                TeamLocationService.start(
                                    context = context,
                                    teamName = strings.watchActivePill,
                                    intervalSec = 15,
                                    autoStopMinutes = 0,
                                )
                            }
                            snackbarHostState.showSnackbar(strings.watchStartedToast)
                        }.onFailure { err ->
                            watchError = err.message ?: "Failed to create watch session"
                        }
                    }
                }
            },
            onExtendReturn = { addMinutes ->
                watchBusy = true
                watchError = null
                appScope.launch {
                    val res = watchRepo.extendExpectedReturn(addMinutes)
                    watchBusy = false
                    res.onSuccess { updated ->
                        val t = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(updated.expectedReturnAtMs))
                        snackbarHostState.showSnackbar(strings.watchExtendedToast(t))
                    }.onFailure { err ->
                        watchError = err.message ?: "Failed to extend watch return time"
                    }
                }
            },
            onMarkSafeReturned = {
                watchBusy = true
                watchError = null
                appScope.launch {
                    val res = watchRepo.markSafeReturned()
                    watchBusy = false
                    res.onSuccess {
                        val sharingState = TeamLocationBridge.state.value
                        if (sharingState.isSharing && sharingState.teamId.isNullOrBlank()) {
                            TeamLocationService.stop(context)
                        }
                        showWatchSheet = false
                        snackbarHostState.showSnackbar(strings.watchSafeReturnedToast)
                    }.onFailure { err ->
                        watchError = err.message ?: "Failed to mark safe return"
                    }
                }
            },
            onDeleteSession = {
                watchBusy = true
                watchError = null
                appScope.launch {
                    watchRepo.stopAndDeleteSession()
                    watchBusy = false
                    val sharingState = TeamLocationBridge.state.value
                    if (sharingState.isSharing && sharingState.teamId.isNullOrBlank()) {
                        TeamLocationService.stop(context)
                    }
                    showWatchSheet = false
                }
            },
            onDismiss = { showWatchSheet = false },
        )
    }

    if (showSettings) {
        SettingsSheet(
            settings = state.settings,
            strings = strings,
            packMode = state.catalog?.packBundleMode ?: BuildConfig.PACK_BUNDLE_MODE,
            bundledPacks = state.catalog?.bundledPacks ?: 0,
            totalResorts = state.catalog?.totalResorts ?: 0,
            onLocaleSelected = viewModel::setLocale,
            onUnitSelected = viewModel::setUnitSystem,
            onNearestRadiusSelected = viewModel::setNearestRadiusKm,
            onRecordingIntervalSelected = viewModel::setRecordingIntervalSec,
            onOffRouteThresholdSelected = viewModel::setOffRouteThresholdM,
            onKeepScreenOnChanged = viewModel::setKeepScreenOnNav,
            isCheckingUpdate = appUpdateState.isChecking,
            onCheckForUpdate = { viewModel.checkForAppUpdateManually() },
            onDismiss = { showSettings = false },
        )
    }

    appUpdateState.availableUpdate?.let { remote ->
        AppUpdateDialog(
            remote = remote,
            currentVersionName = BuildConfig.VERSION_NAME,
            downloadStatus = appUpdateState.downloadStatus,
            strings = strings,
            canInstallPackages = { viewModel.appUpdateManager.canRequestPackageInstalls() },
            onOpenInstallPermissionSettings = {
                runCatching {
                    context.startActivity(viewModel.appUpdateManager.buildUnknownSourcesSettingsIntent())
                }.onFailure {
                    viewModel.reportInstallLaunchFailed()
                }
            },
            onStartDownload = viewModel::startAppUpdateDownload,
            onCancelDownload = viewModel::cancelAppUpdateDownload,
            onLaunchInstall = { apkFile ->
                runCatching {
                    context.startActivity(viewModel.appUpdateManager.buildInstallApkIntent(apkFile))
                }.onFailure {
                    viewModel.reportInstallLaunchFailed()
                }
            },
            onSkipVersion = viewModel::skipAvailableUpdate,
            onDismiss = viewModel::dismissAppUpdateDialog,
        )
    }

    missingPackOpen?.let { pending ->
        val resort = pending.resort
        val status = state.packDownloadStatuses[resort.id]
            ?: app.skiresort3d.data.repository.PackDownloadStatus.Idle
        app.skiresort3d.ui.resorts.PackDownloadDialog(
            resort = resort,
            localeCode = localeCode,
            downloadStatus = status,
            sizeBytes = state.packSizesBytes[resort.id],
            onStartDownload = {
                viewModel.downloadResortPack(resort.id) {
                    webViewPool.invalidateResort(resort.id)
                    missingPackOpen = null
                    openResort(resort.id, pending.from, pending.replaySession)
                }
            },
            onDismiss = { missingPackOpen = null },
        )
    }
}
