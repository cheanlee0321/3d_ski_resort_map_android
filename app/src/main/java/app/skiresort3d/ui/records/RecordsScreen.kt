package app.skiresort3d.ui.records

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordCategoryFilter
import app.skiresort3d.data.model.RecordFilterState
import app.skiresort3d.data.model.RecordGroupBy
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.RecordSourceFilter
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.service.ActiveRecordingState
import app.skiresort3d.service.BatteryOptimizationHelper
import app.skiresort3d.service.RecordingStatus
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrange
import app.skiresort3d.ui.theme.BcOrangeBg
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import app.skiresort3d.ui.theme.OnlineBlueBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val StarGold = Color(0xFFD97706)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordsScreen(
    tracks: List<TrackEntity>,
    routes: List<RouteEntity>,
    resorts: List<ResortItem>,
    localeCode: String,
    activeRecording: ActiveRecordingState,
    unfinishedTrack: TrackEntity?,
    defaultActivityType: String,
    recordingIntervalSec: Int,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onStartRecording: (String) -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onResumeUnfinished: (TrackEntity) -> Unit,
    onFinalizeUnfinished: (TrackEntity) -> Unit,
    onImportClick: () -> Unit,
    onImportRouteClick: () -> Unit,
    onOpenTrack: (TrackEntity) -> Unit,
    onQuickReplayTrack: (TrackEntity) -> Unit,
    onToggleTrackStar: (TrackEntity) -> Unit,
    onBatchUpdateTracks: (Set<String>, String, String?, String?, String?) -> Unit,
    onBatchDeleteTracks: (Set<String>) -> Unit,
    onExportTracksZip: (Set<String>) -> Unit,
    onAutoClassifyTracks: () -> Unit,
    onNavigateRoute: (RouteEntity) -> Unit,
    onShareRoute: (RouteEntity) -> Unit,
    onDeleteRoute: (RouteEntity) -> Unit,
    onToggleRouteStar: (RouteEntity) -> Unit,
    onEditRouteMeta: (RouteEntity, RecordMetaEditResult) -> Unit,
    onBatchUpdateRoutes: (Set<String>, String, String?, String?, String?) -> Unit,
    onBatchDeleteRoutes: (Set<String>) -> Unit,
    onExportRoutesZip: (Set<String>) -> Unit,
    onAutoClassifyRoutes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val org = strings.recordsOrg
    var userOverrodeMode by rememberSaveable { mutableStateOf(false) }
    var selectedMode by rememberSaveable { mutableStateOf(defaultActivityType) }
    LaunchedEffect(defaultActivityType, userOverrodeMode) {
        if (!userOverrodeMode) {
            selectedMode = defaultActivityType
        }
    }

    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Tracks, 1 = Routes
    var trackFilter by remember { mutableStateOf(RecordFilterState()) }
    var routeFilter by remember { mutableStateOf(RecordFilterState()) }
    var collapsedGroupKeys by remember { mutableStateOf(setOf<String>()) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showBatchEditDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var editingRoute by remember { mutableStateOf<RouteEntity?>(null) }

    val activeFilter = if (subTab == 0) trackFilter else routeFilter
    val updateActiveFilter: ((RecordFilterState) -> RecordFilterState) -> Unit = { transform ->
        if (subTab == 0) trackFilter = transform(trackFilter) else routeFilter = transform(routeFilter)
    }

    // Clear selection when switching between Tracks and Routes
    LaunchedEffect(subTab) {
        selectedIds = emptySet()
    }

    val resortMap = remember(resorts) { resorts.associateBy { it.id } }

    // Counts per category for the active sub-tab
    val resort3dCount = remember(tracks, routes, subTab) {
        if (subTab == 0) {
            tracks.count { RecordOrganizer.effectiveCategory(it) == RecordCategory.RESORT_3D }
        } else {
            routes.count { RecordOrganizer.effectiveCategory(it) == RecordCategory.RESORT_3D }
        }
    }
    val exploreCount = remember(tracks, routes, subTab) {
        if (subTab == 0) {
            tracks.count { RecordOrganizer.effectiveCategory(it) == RecordCategory.EXPLORE }
        } else {
            routes.count { RecordOrganizer.effectiveCategory(it) == RecordCategory.EXPLORE }
        }
    }
    val totalActiveCount = if (subTab == 0) tracks.size else routes.size

    val availablePeriods = remember(tracks, routes, subTab, activeFilter.category) {
        if (subTab == 0) {
            RecordOrganizer.availableTrackPeriods(tracks, activeFilter.category)
        } else {
            RecordOrganizer.availableRoutePeriods(routes, activeFilter.category)
        }
    }
    LaunchedEffect(availablePeriods, activeFilter.periodFilter) {
        if (activeFilter.periodFilter != null && activeFilter.periodFilter !in availablePeriods) {
            updateActiveFilter { it.copy(periodFilter = null) }
        }
    }

    val filteredTracks = remember(tracks, trackFilter, resortMap, localeCode) {
        RecordOrganizer.filterTracks(tracks, trackFilter, resortMap, localeCode)
    }
    val trackGroups = remember(filteredTracks, trackFilter, resortMap, localeCode, org) {
        RecordOrganizer.groupTracks(
            tracks = filteredTracks,
            filter = trackFilter,
            resortMap = resortMap,
            localeCode = localeCode,
            unclassifiedLocationLabel = org.unclassifiedLocation,
            seasonLabelFormatter = org.seasonLabel,
            yearMonthLabelFormatter = org.yearMonthLabel,
        )
    }

    val filteredRoutes = remember(routes, routeFilter, resortMap, localeCode) {
        RecordOrganizer.filterRoutes(routes, routeFilter, resortMap, localeCode)
    }
    val routeGroups = remember(filteredRoutes, routeFilter, resortMap, localeCode, org) {
        RecordOrganizer.groupRoutes(
            routes = filteredRoutes,
            filter = routeFilter,
            resortMap = resortMap,
            localeCode = localeCode,
            unclassifiedLocationLabel = org.unclassifiedLocation,
            seasonLabelFormatter = org.seasonLabel,
            yearMonthLabelFormatter = org.yearMonthLabel,
        )
    }

    val visibleItemIds = remember(subTab, filteredTracks, filteredRoutes) {
        if (subTab == 0) filteredTracks.map { it.id }.toSet() else filteredRoutes.map { it.id }.toSet()
    }
    LaunchedEffect(visibleItemIds) {
        if (selectedIds.isNotEmpty()) {
            val pruned = selectedIds.intersect(visibleItemIds)
            if (pruned != selectedIds) selectedIds = pruned
        }
    }
    // Prune stale selected IDs if items were deleted or filtered out
    LaunchedEffect(visibleItemIds) {
        if (selectedIds.isNotEmpty()) {
            val pruned = selectedIds.intersect(visibleItemIds)
            if (pruned != selectedIds) selectedIds = pruned
        }
    }

    val visibleGroupKeys = remember(subTab, trackGroups, routeGroups) {
        if (subTab == 0) trackGroups.map { it.key }.toSet() else routeGroups.map { it.key }.toSet()
    }

    val isSelectionMode = selectedIds.isNotEmpty()
    val hasActiveFilters = activeFilter.query.isNotBlank() ||
        activeFilter.periodFilter != null ||
        activeFilter.starredOnly ||
        (subTab == 0 && activeFilter.sourceFilter != RecordSourceFilter.ALL) ||
        activeFilter.category != RecordCategoryFilter.ALL

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isIgnoringBatteryOpt by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    var batteryBannerDismissed by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val toggleSelect: (String) -> Unit = { id ->
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce),
    ) {
        if (isSelectionMode) {
            TopAppBar(
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AlpineBlue,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.cancelBtn)
                    }
                },
                title = {
                    Text(
                        text = org.batchSelectedCount(selectedIds.size),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == visibleItemIds.size) {
                                emptySet()
                            } else {
                                visibleItemIds
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = strings.teamSelectAllBtn)
                    }
                },
            )
        } else {
            TopAppBar(
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AlpineIce,
                    titleContentColor = AlpineInk,
                ),
                title = {
                    Text(
                        text = strings.recordsTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                    )
                },
                actions = {
                    OutlinedButton(
                        onClick = if (subTab == 0) onImportClick else onImportRouteClick,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = if (subTab == 0) strings.importTrackBtn else strings.importRouteGpxBtn,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(org.autoClassifyBtn) },
                                leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)) },
                                onClick = {
                                    showOverflowMenu = false
                                    if (subTab == 0) onAutoClassifyTracks() else onAutoClassifyRoutes()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(org.exportAllZipBtn) },
                                leadingIcon = { Icon(Icons.Rounded.FolderZip, null, Modifier.size(18.dp)) },
                                enabled = visibleItemIds.isNotEmpty(),
                                onClick = {
                                    showOverflowMenu = false
                                    if (subTab == 0) {
                                        onExportTracksZip(visibleItemIds)
                                    } else {
                                        onExportRoutesZip(visibleItemIds)
                                    }
                                },
                            )
                            if (visibleGroupKeys.size > 1) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(strings.expandAll) },
                                    onClick = {
                                        showOverflowMenu = false
                                        collapsedGroupKeys = collapsedGroupKeys - visibleGroupKeys
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.collapseAll) },
                                    onClick = {
                                        showOverflowMenu = false
                                        collapsedGroupKeys = collapsedGroupKeys + visibleGroupKeys
                                    },
                                )
                            }
                        }
                    }
                },
            )
        }

        // Sub-tab switcher: Tracks | Routes (Spec §15)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text("${strings.tracksSubTab} (${tracks.size})", fontWeight = FontWeight.Bold) },
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text("${strings.routesSubTab} (${routes.size})", fontWeight = FontWeight.Bold) },
            )
        }

        // Shared Organization Toolbar (Category tabs, Search, Group-by Date/Location, Period/Source/Star filters)
        OrganizationFilterBar(
            filter = activeFilter,
            isTracksTab = subTab == 0,
            totalCount = totalActiveCount,
            resort3dCount = resort3dCount,
            exploreCount = exploreCount,
            availablePeriods = availablePeriods,
            strings = strings,
            onFilterChange = { next -> updateActiveFilter { next } },
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (subTab == 0 && !isSelectionMode) {
                if (unfinishedTrack != null && activeRecording.status == RecordingStatus.IDLE) {
                    item(key = "unfinished_banner") {
                        Surface(
                            color = BcOrangeBg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BcOrange.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.Warning, null, tint = BcOrange, modifier = Modifier.size(18.dp))
                                    Text(strings.unfinishedTrackTitle, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AlpineInk)
                                }
                                Text(unfinishedTrack.title, fontSize = 12.sp, color = AlpineMuted)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { onResumeUnfinished(unfinishedTrack) }) {
                                        Text(strings.unfinishedTrackResume, fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(onClick = { onFinalizeUnfinished(unfinishedTrack) }) {
                                        Text(strings.unfinishedTrackFinish)
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isIgnoringBatteryOpt && !batteryBannerDismissed) {
                    item(key = "battery_opt_banner") {
                        Surface(
                            color = BcOrangeBg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BcOrange.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.BatteryChargingFull,
                                        contentDescription = null,
                                        tint = BcOrange,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        strings.batteryOptBannerTitle,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AlpineInk,
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    strings.batteryOptBannerBody,
                                    fontSize = 12.sp,
                                    color = AlpineMuted,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = {
                                            BatteryOptimizationHelper.requestIgnoreBatteryOptimizations(context)
                                        },
                                    ) {
                                        Text(strings.batteryOptActionBtn, fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(onClick = { batteryBannerDismissed = true }) {
                                        Text(strings.batteryOptDismissBtn)
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "recording_card") {
                    RecordingControlCard(
                        activeRecording = activeRecording,
                        selectedMode = selectedMode,
                        recordingIntervalSec = recordingIntervalSec,
                        unitSystem = unitSystem,
                        strings = strings,
                        onModeSelected = {
                            userOverrodeMode = true
                            selectedMode = it
                        },
                        onStart = { onStartRecording(selectedMode) },
                        onPause = onPauseRecording,
                        onResume = onResumeRecording,
                        onStop = onStopRecording,
                    )
                }
            }

            if (subTab == 0) {
                if (tracks.isEmpty()) {
                    item(key = "empty_tracks") {
                        EmptyStateCard(
                            title = strings.emptyTracksTitle,
                            body = strings.emptyTracksBody,
                        )
                    }
                } else if (trackGroups.isEmpty()) {
                    item(key = "no_matching_tracks") {
                        EmptyStateCard(
                            title = org.noMatchingRecordsTitle,
                            body = org.noMatchingRecordsBody,
                            actionLabel = if (hasActiveFilters) org.resetFiltersBtn else null,
                            onAction = { trackFilter = RecordFilterState(groupBy = trackFilter.groupBy) },
                        )
                    }
                } else {
                    if (!isSelectionMode) {
                        item(key = "tracks_hint") {
                            Text(
                                text = org.longPressHint,
                                fontSize = 11.sp,
                                color = AlpineMuted,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                    trackGroups.forEach { group ->
                        val isCollapsed = group.key in collapsedGroupKeys
                        item(key = "hdr_${group.key}") {
                            val summaryText = buildString {
                                append(org.itemCountLabel(group.items.size))
                                append(" · ")
                                append(formatDist(group.totalDistanceM, unitSystem))
                                if (group.totalRuns > 0 || group.totalVerticalDropM >= 10.0) {
                                    append(" · ${group.totalRuns} runs · -${formatEle(group.totalVerticalDropM, unitSystem)}")
                                } else if (group.totalAscentM >= 10.0) {
                                    append(" · +${formatEle(group.totalAscentM, unitSystem)}")
                                }
                            }
                            GroupHeaderRow(
                                title = group.title,
                                subtitle = group.subtitle,
                                summary = summaryText,
                                isCollapsed = isCollapsed,
                                onToggle = {
                                    collapsedGroupKeys = if (isCollapsed) {
                                        collapsedGroupKeys - group.key
                                    } else {
                                        collapsedGroupKeys + group.key
                                    }
                                },
                            )
                        }
                        if (!isCollapsed) {
                            items(group.items, key = { it.id }) { track ->
                                val (region, loc) = RecordOrganizer.resolveDisplayLocation(
                                    track.resortId,
                                    track.regionName,
                                    track.locationLabel,
                                    resortMap,
                                    localeCode,
                                )
                                TrackHistoryCard(
                                    track = track,
                                    displayRegion = region,
                                    displayLocation = loc,
                                    unitSystem = unitSystem,
                                    strings = strings,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = track.id in selectedIds,
                                    onClick = {
                                        if (isSelectionMode) toggleSelect(track.id) else onOpenTrack(track)
                                    },
                                    onLongClick = { toggleSelect(track.id) },
                                    onToggleStar = { onToggleTrackStar(track) },
                                    onQuickReplay = { onQuickReplayTrack(track) },
                                )
                            }
                        }
                    }
                }
            } else {
                if (routes.isEmpty()) {
                    item(key = "empty_routes") {
                        EmptyStateCard(
                            title = strings.emptyRoutesTitle,
                            body = strings.emptyRoutesBody,
                        )
                    }
                } else if (routeGroups.isEmpty()) {
                    item(key = "no_matching_routes") {
                        EmptyStateCard(
                            title = org.noMatchingRecordsTitle,
                            body = org.noMatchingRecordsBody,
                            actionLabel = if (hasActiveFilters) org.resetFiltersBtn else null,
                            onAction = { routeFilter = RecordFilterState(groupBy = routeFilter.groupBy) },
                        )
                    }
                } else {
                    if (!isSelectionMode) {
                        item(key = "routes_hint") {
                            Text(
                                text = org.longPressHint,
                                fontSize = 11.sp,
                                color = AlpineMuted,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                    routeGroups.forEach { group ->
                        val isCollapsed = group.key in collapsedGroupKeys
                        item(key = "rhdr_${group.key}") {
                            val summaryText = buildString {
                                append(org.itemCountLabel(group.items.size))
                                append(" · ")
                                append(formatDist(group.totalDistanceM, unitSystem))
                                if (group.totalAscentM >= 10.0) {
                                    append(" · +${formatEle(group.totalAscentM, unitSystem)}")
                                }
                            }
                            GroupHeaderRow(
                                title = group.title,
                                subtitle = group.subtitle,
                                summary = summaryText,
                                isCollapsed = isCollapsed,
                                onToggle = {
                                    collapsedGroupKeys = if (isCollapsed) {
                                        collapsedGroupKeys - group.key
                                    } else {
                                        collapsedGroupKeys + group.key
                                    }
                                },
                            )
                        }
                        if (!isCollapsed) {
                            items(group.items, key = { it.id }) { route ->
                                val (region, loc) = RecordOrganizer.resolveDisplayLocation(
                                    route.resortId,
                                    route.regionName,
                                    route.locationLabel,
                                    resortMap,
                                    localeCode,
                                )
                                SavedRouteCard(
                                    route = route,
                                    displayRegion = region,
                                    displayLocation = loc,
                                    unitSystem = unitSystem,
                                    strings = strings,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = route.id in selectedIds,
                                    onClick = {
                                        if (isSelectionMode) toggleSelect(route.id)
                                    },
                                    onLongClick = { toggleSelect(route.id) },
                                    onToggleStar = { onToggleRouteStar(route) },
                                    onEditMeta = { editingRoute = route },
                                    onNavigate = { onNavigateRoute(route) },
                                    onShare = { onShareRoute(route) },
                                    onDelete = { onDeleteRoute(route) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Batch Action Bar when items are selected via long-press
        if (isSelectionMode) {
            Surface(
                color = Color.White,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, AlpineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { showBatchEditDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(org.batchEditBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            val ids = selectedIds
                            selectedIds = emptySet()
                            if (subTab == 0) onExportTracksZip(ids) else onExportRoutesZip(ids)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.FolderZip, null, Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(org.batchExportZipBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showBatchDeleteConfirm = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = org.batchDeleteBtn, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    // Batch Edit Category & Location Dialog
    if (showBatchEditDialog && selectedIds.isNotEmpty()) {
        val sampleCategory = if (subTab == 0) {
            tracks.firstOrNull { it.id in selectedIds }?.let { RecordOrganizer.effectiveCategory(it) }
                ?: RecordCategory.RESORT_3D
        } else {
            routes.firstOrNull { it.id in selectedIds }?.let { RecordOrganizer.effectiveCategory(it) }
                ?: RecordCategory.RESORT_3D
        }
        val sampleResortId = if (subTab == 0) {
            tracks.firstOrNull { it.id in selectedIds }?.resortId
        } else {
            routes.firstOrNull { it.id in selectedIds }?.resortId
        }
        val sampleRegion = if (subTab == 0) {
            tracks.firstOrNull { it.id in selectedIds }?.regionName
        } else {
            routes.firstOrNull { it.id in selectedIds }?.regionName
        }
        val sampleLocation = if (subTab == 0) {
            tracks.firstOrNull { it.id in selectedIds }?.locationLabel
        } else {
            routes.firstOrNull { it.id in selectedIds }?.locationLabel
        }
        RecordCategoryLocationDialog(
            dialogTitle = org.batchEditTitle(selectedIds.size),
            isBatchMode = true,
            initialTitle = "",
            initialCategory = sampleCategory,
            initialResortId = sampleResortId,
            initialRegionName = sampleRegion,
            initialLocationLabel = sampleLocation,
            initialNotes = null,
            resorts = resorts,
            localeCode = localeCode,
            strings = strings,
            onDismiss = { showBatchEditDialog = false },
            onConfirm = { result ->
                val ids = selectedIds
                showBatchEditDialog = false
                selectedIds = emptySet()
                if (subTab == 0) {
                    onBatchUpdateTracks(ids, result.category, result.resortId, result.regionName, result.locationLabel)
                } else {
                    onBatchUpdateRoutes(ids, result.category, result.resortId, result.regionName, result.locationLabel)
                }
            },
        )
    }

    // Batch Delete Confirm Dialog
    if (showBatchDeleteConfirm && selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text(org.batchDeleteConfirmTitle(selectedIds.size), fontWeight = FontWeight.Bold) },
            text = { Text(org.batchDeleteConfirmBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ids = selectedIds
                        showBatchDeleteConfirm = false
                        selectedIds = emptySet()
                        if (subTab == 0) onBatchDeleteTracks(ids) else onBatchDeleteRoutes(ids)
                    },
                ) {
                    Text(org.batchDeleteBtn, color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    // Single Route Metadata Edit Dialog
    editingRoute?.let { route ->
        RecordCategoryLocationDialog(
            dialogTitle = org.editMetaTitle,
            isBatchMode = false,
            initialTitle = route.title,
            initialCategory = RecordOrganizer.effectiveCategory(route),
            initialResortId = route.resortId,
            initialRegionName = route.regionName,
            initialLocationLabel = route.locationLabel,
            initialNotes = route.notes,
            resorts = resorts,
            localeCode = localeCode,
            strings = strings,
            onDismiss = { editingRoute = null },
            onConfirm = { result ->
                editingRoute = null
                onEditRouteMeta(route, result)
            },
        )
    }
}

@Composable
private fun OrganizationFilterBar(
    filter: RecordFilterState,
    isTracksTab: Boolean,
    totalCount: Int,
    resort3dCount: Int,
    exploreCount: Int,
    availablePeriods: List<String>,
    strings: AppStrings,
    onFilterChange: (RecordFilterState) -> Unit,
) {
    val org = strings.recordsOrg
    var showPeriodMenu by remember { mutableStateOf(false) }
    var showSourceMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Row 1: Category Segmented Filter (All | 3D 雪場 | 探索登山規劃)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = filter.category == RecordCategoryFilter.ALL,
                onClick = { onFilterChange(filter.copy(category = RecordCategoryFilter.ALL, periodFilter = null)) },
                label = { Text("${org.categoryAll} ($totalCount)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
            )
            FilterChip(
                selected = filter.category == RecordCategoryFilter.RESORT_3D,
                onClick = { onFilterChange(filter.copy(category = RecordCategoryFilter.RESORT_3D, periodFilter = null)) },
                leadingIcon = { Icon(Icons.Rounded.DownhillSkiing, null, Modifier.size(15.dp)) },
                label = { Text("${org.categoryResort3d} ($resort3dCount)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
            )
            FilterChip(
                selected = filter.category == RecordCategoryFilter.EXPLORE,
                onClick = { onFilterChange(filter.copy(category = RecordCategoryFilter.EXPLORE, periodFilter = null)) },
                leadingIcon = { Icon(Icons.Rounded.Hiking, null, Modifier.size(15.dp)) },
                label = { Text("${org.categoryExploreShort} ($exploreCount)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
            )
        }

        // Row 2: Search Box
        OutlinedTextField(
            value = filter.query,
            onValueChange = { onFilterChange(filter.copy(query = it)) },
            placeholder = { Text(org.searchRecordsPlaceholder, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) {
                    IconButton(onClick = { onFilterChange(filter.copy(query = "")) }) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.clearSearch, modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        // Row 3: Group By (Date / Location) + Period + Starred + Source
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = filter.groupBy == RecordGroupBy.DATE,
                onClick = { onFilterChange(filter.copy(groupBy = RecordGroupBy.DATE)) },
                leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(14.dp)) },
                label = { Text(org.groupByDate, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
            )
            FilterChip(
                selected = filter.groupBy == RecordGroupBy.LOCATION,
                onClick = { onFilterChange(filter.copy(groupBy = RecordGroupBy.LOCATION)) },
                leadingIcon = { Icon(Icons.Rounded.LocationOn, null, Modifier.size(14.dp)) },
                label = { Text(org.groupByLocation, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
            )

            if (availablePeriods.isNotEmpty()) {
                Box {
                    val periodLabel = filter.periodFilter?.let { p ->
                        if (filter.category == RecordCategoryFilter.RESORT_3D) org.seasonLabel(p) else p
                    } ?: org.periodAll
                    FilterChip(
                        selected = filter.periodFilter != null,
                        onClick = { showPeriodMenu = true },
                        label = { Text(periodLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                        trailingIcon = { Icon(Icons.Rounded.ExpandMore, null, Modifier.size(15.dp)) },
                    )
                    DropdownMenu(
                        expanded = showPeriodMenu,
                        onDismissRequest = { showPeriodMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(org.periodAll) },
                            onClick = {
                                showPeriodMenu = false
                                onFilterChange(filter.copy(periodFilter = null))
                            },
                        )
                        availablePeriods.forEach { period ->
                            val itemLabel = if (filter.category == RecordCategoryFilter.RESORT_3D) {
                                org.seasonLabel(period)
                            } else {
                                period
                            }
                            DropdownMenuItem(
                                text = { Text(itemLabel) },
                                onClick = {
                                    showPeriodMenu = false
                                    onFilterChange(filter.copy(periodFilter = period))
                                },
                            )
                        }
                    }
                }
            }

            FilterChip(
                selected = filter.starredOnly,
                onClick = { onFilterChange(filter.copy(starredOnly = !filter.starredOnly)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (filter.starredOnly) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        tint = if (filter.starredOnly) StarGold else AlpineMuted,
                        modifier = Modifier.size(15.dp),
                    )
                },
                label = { Text(org.starredOnly, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
            )

            if (isTracksTab) {
                Box {
                    val srcLabel = when (filter.sourceFilter) {
                        RecordSourceFilter.ALL -> org.sourceAll
                        RecordSourceFilter.RECORDED -> org.sourceRecorded
                        RecordSourceFilter.IMPORTED -> org.sourceImported
                    }
                    FilterChip(
                        selected = filter.sourceFilter != RecordSourceFilter.ALL,
                        onClick = { showSourceMenu = true },
                        label = { Text(srcLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                        trailingIcon = { Icon(Icons.Rounded.ExpandMore, null, Modifier.size(15.dp)) },
                    )
                    DropdownMenu(
                        expanded = showSourceMenu,
                        onDismissRequest = { showSourceMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(org.sourceAll) },
                            onClick = {
                                showSourceMenu = false
                                onFilterChange(filter.copy(sourceFilter = RecordSourceFilter.ALL))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(org.sourceRecorded) },
                            onClick = {
                                showSourceMenu = false
                                onFilterChange(filter.copy(sourceFilter = RecordSourceFilter.RECORDED))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(org.sourceImported) },
                            onClick = {
                                showSourceMenu = false
                                onFilterChange(filter.copy(sourceFilter = RecordSourceFilter.IMPORTED))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeaderRow(
    title: String,
    subtitle: String?,
    summary: String,
    isCollapsed: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        color = Color(0xFFEFF4FA),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, AlpineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!subtitle.isNullOrBlank()) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = subtitle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AlpineBlue,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    fontSize = 11.sp,
                    color = AlpineMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (isCollapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                contentDescription = null,
                tint = AlpineMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, AlpineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AlpineInk)
            Spacer(modifier = Modifier.height(6.dp))
            Text(body, fontSize = 12.sp, color = AlpineMuted)
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(onClick = onAction, shape = RoundedCornerShape(999.dp)) {
                    Text(actionLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedRouteCard(
    route: RouteEntity,
    displayRegion: String?,
    displayLocation: String?,
    unitSystem: UnitSystem,
    strings: AppStrings,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleStar: () -> Unit,
    onEditMeta: () -> Unit,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val org = strings.recordsOrg
    val isResortCat = RecordOrganizer.effectiveCategory(route) == RecordCategory.RESORT_3D
    val dateStr = remember(route.updatedAtMs) {
        SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date(route.updatedAtMs))
    }
    val placeLabel = buildPlaceLabel(displayRegion, displayLocation)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) OnlineBlueBg else Color.White,
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) AlpineBlue else AlpineBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (isSelected) AlpineBlue else AlpineMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                CategoryBadge(isResort3d = isResortCat, strings = strings)
                Surface(color = AlpineIce, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = if (route.activityType == "ski") strings.modeSki else strings.modeHike,
                        color = AlpineMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(dateStr, fontSize = 11.sp, color = AlpineMuted)
                if (!isSelectionMode) {
                    IconButton(onClick = onToggleStar, modifier = Modifier.size(26.dp)) {
                        Icon(
                            imageVector = if (route.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = org.starredOnly,
                            tint = if (route.isStarred) StarGold else AlpineMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Text(
                text = route.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (placeLabel != null) {
                LocationPill(placeLabel)
            }

            if (!route.notes.isNullOrBlank()) {
                Text(
                    text = route.notes,
                    fontSize = 11.sp,
                    color = AlpineMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(formatDist(route.totalDistanceM, unitSystem), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AlpineInk)
                Text("+${formatEle(route.totalAscentM, unitSystem)} / -${formatEle(route.totalDescentM, unitSystem)}", fontSize = 12.sp, color = AlpineMuted)
                Text("~${formatDuration(route.estimatedDurationSec)}", fontSize = 12.sp, color = AlpineMuted)
            }

            if (!isSelectionMode) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onNavigate,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    ) {
                        Icon(Icons.Rounded.Navigation, null, Modifier.size(14.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(strings.navStartBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = onEditMeta, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = org.editMetaBtn, tint = AlpineMuted, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onShare, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Share, contentDescription = strings.exportGpxBtn, tint = AlpineBlue, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = Color(0xFFDC2626), modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingControlCard(
    activeRecording: ActiveRecordingState,
    selectedMode: String,
    recordingIntervalSec: Int,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onModeSelected: (String) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(
            width = if (activeRecording.status == RecordingStatus.RECORDING) 2.dp else 1.dp,
            color = if (activeRecording.status == RecordingStatus.RECORDING) Color(0xFFDC2626) else AlpineBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (activeRecording.status == RecordingStatus.IDLE) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = selectedMode == "ski",
                        onClick = { onModeSelected("ski") },
                        leadingIcon = { Icon(Icons.Rounded.DownhillSkiing, null, Modifier.size(16.dp)) },
                        label = { Text(strings.modeSki, fontWeight = FontWeight.Bold) },
                    )
                    FilterChip(
                        selected = selectedMode == "hike",
                        onClick = { onModeSelected("hike") },
                        leadingIcon = { Icon(Icons.Rounded.Hiking, null, Modifier.size(16.dp)) },
                        label = { Text(strings.modeHike, fontWeight = FontWeight.Bold) },
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Surface(color = AlpineIce, shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = "${recordingIntervalSec}s",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = AlpineMuted,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                ) {
                    Icon(Icons.Rounded.RadioButtonChecked, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(strings.startRecordingBtn, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                val isPaused = activeRecording.status == RecordingStatus.PAUSED
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RadioButtonChecked,
                        contentDescription = null,
                        tint = if (isPaused) BcOrange else Color(0xFFDC2626),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = (if (activeRecording.activityType == "ski") strings.modeSki else strings.modeHike) +
                            " · ${activeRecording.pointCount} pts",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlpineInk,
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiveMetricBox(
                        label = if (activeRecording.activityType == "hike") strings.metricPace else strings.metricSpeed,
                        value = if (activeRecording.activityType == "hike") {
                            formatPace(activeRecording.currentSpeedKmh, unitSystem)
                        } else {
                            formatSpeed(activeRecording.currentSpeedKmh, unitSystem)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LiveMetricBox(
                        label = strings.metricAltitude,
                        value = activeRecording.currentElevationM?.let { formatEle(it, unitSystem) } ?: "—",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiveMetricBox(
                        label = strings.metricDistance,
                        value = formatDist(activeRecording.distanceM, unitSystem),
                        modifier = Modifier.weight(1f),
                    )
                    LiveMetricBox(
                        label = strings.metricTime,
                        value = formatDuration(activeRecording.elapsedSec),
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = if (isPaused) onResume else onPause,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null)
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(if (isPaused) strings.resumeBtn else strings.pauseBtn, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onStop,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    ) {
                        Icon(Icons.Rounded.Stop, null)
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(strings.stopSaveBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveMetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = AlpineIce, shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, fontSize = 11.sp, color = AlpineMuted)
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = AlpineInk)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackHistoryCard(
    track: TrackEntity,
    displayRegion: String?,
    displayLocation: String?,
    unitSystem: UnitSystem,
    strings: AppStrings,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleStar: () -> Unit,
    onQuickReplay: () -> Unit,
) {
    val org = strings.recordsOrg
    val dateStr = remember(track.startedAtMs) {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(track.startedAtMs))
    }
    val isSki = track.activityType == "ski"
    val isResortCat = RecordOrganizer.effectiveCategory(track) == RecordCategory.RESORT_3D
    val placeLabel = buildPlaceLabel(displayRegion, displayLocation)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) OnlineBlueBg else Color.White,
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) AlpineBlue else AlpineBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        contentDescription = null,
                        tint = if (isSelected) AlpineBlue else AlpineMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                CategoryBadge(isResort3d = isResortCat, strings = strings)
                Surface(color = AlpineIce, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = if (isSki) strings.modeSki else strings.modeHike,
                        color = AlpineMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (track.source == "imported") {
                    Surface(color = BcOrangeBg, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = strings.importedBadge,
                            color = Color(0xFF8A4B00),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(dateStr, fontSize = 11.sp, color = AlpineMuted)
                if (!isSelectionMode) {
                    IconButton(onClick = onToggleStar, modifier = Modifier.size(26.dp)) {
                        Icon(
                            imageVector = if (track.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = org.starredOnly,
                            tint = if (track.isStarred) StarGold else AlpineMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Text(
                text = track.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (placeLabel != null) {
                LocationPill(placeLabel)
            }

            if (!track.notes.isNullOrBlank()) {
                Text(
                    text = track.notes,
                    fontSize = 11.sp,
                    color = AlpineMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(formatDist(track.totalDistanceM, unitSystem), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AlpineInk)
                if (isSki) {
                    Text("${track.skiRunCount} runs · -${formatEle(track.skiVerticalDropM, unitSystem)}", fontSize = 12.sp, color = AlpineMuted)
                } else {
                    Text("+${formatEle(track.hikeAscentM, unitSystem)} / -${formatEle(track.hikeDescentM, unitSystem)}", fontSize = 12.sp, color = AlpineMuted)
                }
                Text(formatDuration(track.durationSec), fontSize = 12.sp, color = AlpineMuted)
                Spacer(modifier = Modifier.weight(1f))
                if (!isSelectionMode && track.pointCount >= 2) {
                    Surface(
                        color = OnlineBlueBg,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable(onClick = onQuickReplay),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = AlpineBlue, modifier = Modifier.size(14.dp))
                            Text(
                                text = strings.replay3dBtn,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AlpineBlue,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CategoryBadge(
    isResort3d: Boolean,
    strings: AppStrings,
) {
    val org = strings.recordsOrg
    Surface(
        color = if (isResort3d) OnlineBlueBg else OfflineGreenBg,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = if (isResort3d) org.categoryResort3d else org.categoryExploreShort,
            color = if (isResort3d) AlpineBlue else OfflineGreen,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun LocationPill(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.LocationOn,
            contentDescription = null,
            tint = AlpineBlue,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = AlpineInk.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun buildPlaceLabel(region: String?, location: String?): String? = when {
    !region.isNullOrBlank() && !location.isNullOrBlank() && region != location -> "$region · $location"
    !location.isNullOrBlank() -> location
    !region.isNullOrBlank() -> region
    else -> null
}

internal fun formatDist(meters: Double, unitSystem: UnitSystem): String {
    if (!meters.isFinite()) return "—"
    return if (unitSystem == UnitSystem.IMPERIAL) {
        String.format(Locale.US, "%.2f mi", meters / 1609.344)
    } else {
        String.format(Locale.US, "%.2f km", meters / 1000.0)
    }
}

internal fun formatEle(meters: Double, unitSystem: UnitSystem): String {
    if (!meters.isFinite()) return "—"
    return if (unitSystem == UnitSystem.IMPERIAL) {
        "${(meters * 3.28084).roundToInt()} ft"
    } else {
        "${meters.roundToInt()} m"
    }
}

internal fun formatSpeed(kmh: Double, unitSystem: UnitSystem): String {
    if (!kmh.isFinite()) return "—"
    return if (unitSystem == UnitSystem.IMPERIAL) {
        String.format(Locale.US, "%.1f mph", kmh * 0.621371)
    } else {
        String.format(Locale.US, "%.1f km/h", kmh)
    }
}

internal fun formatPace(kmh: Double, unitSystem: UnitSystem): String {
    if (!kmh.isFinite() || kmh < 0.5) return "—:—"
    val spd = if (unitSystem == UnitSystem.IMPERIAL) kmh * 0.621371 else kmh
    val unit = if (unitSystem == UnitSystem.IMPERIAL) "/mi" else "/km"
    val minPerUnit = 60.0 / spd
    val mins = minPerUnit.toInt()
    val secs = ((minPerUnit - mins) * 60.0).roundToInt().coerceIn(0, 59)
    return String.format(Locale.US, "%d:%02d%s", mins, secs, unit)
}

internal fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
