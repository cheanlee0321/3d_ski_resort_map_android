package app.skiresort3d.ui.records

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordsScreen(
    tracks: List<TrackEntity>,
    routes: List<RouteEntity>,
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
    onNavigateRoute: (RouteEntity) -> Unit,
    onShareRoute: (RouteEntity) -> Unit,
    onDeleteRoute: (RouteEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var userOverrodeMode by rememberSaveable { mutableStateOf(false) }
    var selectedMode by rememberSaveable { mutableStateOf(defaultActivityType) }
    LaunchedEffect(defaultActivityType, userOverrodeMode) {
        if (!userOverrodeMode) {
            selectedMode = defaultActivityType
        }
    }
    var subTab by remember { mutableIntStateOf(0) } // 0 = Tracks, 1 = Routes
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce),
    ) {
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
                    modifier = Modifier.padding(end = 10.dp),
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
            },
        )

        // Sub-tab switcher: Tracks | Routes (Spec §15)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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

        if (subTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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

                if (tracks.isEmpty()) {
                    item(key = "empty_tracks") {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, AlpineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(strings.emptyTracksTitle, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AlpineInk)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(strings.emptyTracksBody, fontSize = 12.sp, color = AlpineMuted)
                            }
                        }
                    }
                } else {
                    items(tracks, key = { it.id }) { track ->
                        TrackHistoryCard(
                            track = track,
                            unitSystem = unitSystem,
                            strings = strings,
                            onClick = { onOpenTrack(track) },
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (routes.isEmpty()) {
                    item(key = "empty_routes") {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            border = BorderStroke(1.dp, AlpineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(strings.emptyRoutesTitle, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AlpineInk)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(strings.emptyRoutesBody, fontSize = 12.sp, color = AlpineMuted)
                            }
                        }
                    }
                } else {
                    items(routes, key = { it.id }) { route ->
                        SavedRouteCard(
                            route = route,
                            unitSystem = unitSystem,
                            strings = strings,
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

@Composable
private fun SavedRouteCard(
    route: RouteEntity,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onNavigate: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val isSki = route.activityType == "ski"
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, AlpineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    color = if (isSki) OnlineBlueBg else OfflineGreenBg,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = if (isSki) strings.modeSki else strings.modeHike,
                        color = if (isSki) AlpineBlue else OfflineGreen,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = route.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlpineInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(formatDist(route.totalDistanceM, unitSystem), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AlpineInk)
                Text("+${formatEle(route.totalAscentM, unitSystem)} / -${formatEle(route.totalDescentM, unitSystem)}", fontSize = 12.sp, color = AlpineMuted)
                Text("~${formatDuration(route.estimatedDurationSec)}", fontSize = 12.sp, color = AlpineMuted)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onNavigate,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                ) {
                    Icon(Icons.Rounded.Navigation, null, Modifier.size(15.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(strings.navStartBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Share, contentDescription = strings.exportGpxBtn, tint = AlpineBlue, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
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
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(
            width = if (activeRecording.status == RecordingStatus.RECORDING) 2.dp else 1.dp,
            color = if (activeRecording.status == RecordingStatus.RECORDING) Color(0xFFDC2626) else AlpineBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                ) {
                    Icon(Icons.Rounded.RadioButtonChecked, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(strings.startRecordingBtn, fontSize = 15.sp, fontWeight = FontWeight.Bold)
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
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null)
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(if (isPaused) strings.resumeBtn else strings.pauseBtn, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onStop,
                        modifier = Modifier.weight(1f).height(46.dp),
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

@Composable
private fun TrackHistoryCard(
    track: TrackEntity,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onClick: () -> Unit,
) {
    val dateStr = remember(track.startedAtMs) {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(track.startedAtMs))
    }
    val isSki = track.activityType == "ski"

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, AlpineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    color = if (isSki) OnlineBlueBg else OfflineGreenBg,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = if (isSki) strings.modeSki else strings.modeHike,
                        color = if (isSki) AlpineBlue else OfflineGreen,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (track.demCorrected) {
                    Surface(color = AlpineIce, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = strings.demCorrectedBadge,
                            color = AlpineMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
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
            }

            Text(
                text = track.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AlpineInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(formatDist(track.totalDistanceM, unitSystem), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AlpineInk)
                if (isSki) {
                    Text("${track.skiRunCount} runs · -${formatEle(track.skiVerticalDropM, unitSystem)}", fontSize = 12.sp, color = AlpineMuted)
                } else {
                    Text("+${formatEle(track.hikeAscentM, unitSystem)} / -${formatEle(track.hikeDescentM, unitSystem)}", fontSize = 12.sp, color = AlpineMuted)
                }
                Text(formatDuration(track.durationSec), fontSize = 12.sp, color = AlpineMuted)
            }
        }
    }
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
