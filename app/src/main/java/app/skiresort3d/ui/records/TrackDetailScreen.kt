package app.skiresort3d.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DownhillSkiing
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.db.TrackSegmentEntity
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineBorder
import app.skiresort3d.ui.theme.AlpineIce
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import app.skiresort3d.ui.theme.BcOrange
import app.skiresort3d.ui.theme.OfflineGreen
import app.skiresort3d.ui.theme.OfflineGreenBg
import app.skiresort3d.ui.theme.OnlineBlueBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DetailStarGold = Color(0xFFD97706)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackDetailScreen(
    detail: TrackDetailState,
    resorts: List<ResortItem>,
    localeCode: String,
    unitSystem: UnitSystem,
    strings: AppStrings,
    onBack: () -> Unit,
    onUpdateMeta: (RecordMetaEditResult) -> Unit,
    onToggleStar: () -> Unit,
    onSwitchMode: (String) -> Unit,
    onDelete: () -> Unit,
    onShareGpx: () -> Unit,
    onReplay3d: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val org = strings.recordsOrg
    val track = detail.track
    val isSki = track.activityType == "ski"
    val isResortCat = RecordOrganizer.effectiveCategory(track) == RecordCategory.RESORT_3D
    val resortMap = remember(resorts) { resorts.associateBy { it.id } }
    val (displayRegion, displayLocation) = remember(track, resortMap, localeCode) {
        RecordOrganizer.resolveDisplayLocation(
            track.resortId,
            track.regionName,
            track.locationLabel,
            resortMap,
            localeCode,
        )
    }
    val placeLabel = buildPlaceLabel(displayRegion, displayLocation) ?: org.unclassifiedLocation
    val dateStr = remember(track.startedAtMs) {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(track.startedAtMs))
    }

    var showMetaDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val elevationSeries = remember(detail.points) {
        detail.points.mapNotNull { (it.filteredEleM ?: it.rawEleM)?.takeIf { v -> v.isFinite() } }
    }
    val speedSeries = remember(detail.points) {
        detail.points.mapNotNull { it.speedMps?.takeIf { s -> s.isFinite() }?.let { s -> s * 3.6 } }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AlpineIce)
            .statusBarsPadding(),
    ) {
        TopAppBar(
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.White,
                titleContentColor = AlpineInk,
            ),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.backToList)
                }
            },
            title = {
                Text(
                    text = track.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            actions = {
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (track.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = org.starredOnly,
                        tint = if (track.isStarred) DetailStarGold else AlpineMuted,
                    )
                }
                IconButton(onClick = { showMetaDialog = true }) {
                    Icon(Icons.Rounded.Edit, contentDescription = org.editMetaBtn)
                }
                IconButton(onClick = onShareGpx) {
                    Icon(Icons.Rounded.Share, contentDescription = strings.exportGpxBtn, tint = AlpineBlue)
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = Color(0xFFDC2626))
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Classification, Location & Notes Summary Card
            item(key = "meta_card") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, AlpineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            CategoryBadge(isResort3d = isResortCat, strings = strings)
                            Text(dateStr, fontSize = 11.sp, color = AlpineMuted)
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = { showMetaDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(org.editMetaBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        LocationPill(placeLabel)
                        if (!track.notes.isNullOrBlank()) {
                            Surface(
                                color = AlpineIce,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = track.notes,
                                    fontSize = 12.sp,
                                    color = AlpineInk.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "controls") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = isSki,
                        onClick = { if (!isSki) onSwitchMode("ski") },
                        leadingIcon = { Icon(Icons.Rounded.DownhillSkiing, null, Modifier.size(16.dp)) },
                        label = { Text(strings.modeSki, fontWeight = FontWeight.Bold) },
                    )
                    FilterChip(
                        selected = !isSki,
                        onClick = { if (isSki) onSwitchMode("hike") },
                        leadingIcon = { Icon(Icons.Rounded.Hiking, null, Modifier.size(16.dp)) },
                        label = { Text(strings.modeHike, fontWeight = FontWeight.Bold) },
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = onReplay3d,
                        enabled = detail.points.size >= 2,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(strings.replay3dBtn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            item(key = "kpis") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, AlpineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            KpiCell(strings.metricDistance, formatDist(track.totalDistanceM, unitSystem), Modifier.weight(1f))
                            KpiCell(strings.metricTime, formatDuration(track.durationSec), Modifier.weight(1f))
                            KpiCell(strings.metricMovingTime, formatDuration(track.movingSec), Modifier.weight(1f))
                        }
                        if (isSki) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                KpiCell(strings.metricRuns, "${track.skiRunCount}", Modifier.weight(1f))
                                KpiCell(strings.metricVerticalDrop, formatEle(track.skiVerticalDropM, unitSystem), Modifier.weight(1f))
                                KpiCell(strings.metricMaxSpeed, formatSpeed(track.maxSpeedKmh, unitSystem), Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                KpiCell(strings.metricLiftAscent, formatEle(track.liftAscentM, unitSystem), Modifier.weight(1f))
                                KpiCell(strings.metricWalkAscent, formatEle(track.walkAscentM, unitSystem), Modifier.weight(1f))
                                KpiCell(strings.metricAvgSpeed, formatSpeed(track.avgSpeedKmh, unitSystem), Modifier.weight(1f))
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                KpiCell(strings.metricAscent, "+${formatEle(track.hikeAscentM, unitSystem)}", Modifier.weight(1f))
                                KpiCell(strings.metricDescent, "-${formatEle(track.hikeDescentM, unitSystem)}", Modifier.weight(1f))
                                KpiCell(strings.metricPace, formatPace(track.avgSpeedKmh, unitSystem), Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (elevationSeries.size >= 2) {
                item(key = "ele_chart") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, AlpineBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MetricLineChart(
                            title = strings.chartElevation + if (track.demCorrected) " (${strings.demCorrectedBadge})" else "",
                            values = elevationSeries,
                            lineColor = AlpineBlue,
                            minLabel = formatEle(elevationSeries.min(), unitSystem),
                            maxLabel = formatEle(elevationSeries.max(), unitSystem),
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            if (speedSeries.size >= 2) {
                item(key = "speed_chart") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, AlpineBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MetricLineChart(
                            title = strings.chartSpeed,
                            values = speedSeries,
                            lineColor = BcOrange,
                            minLabel = formatSpeed(speedSeries.min(), unitSystem),
                            maxLabel = formatSpeed(speedSeries.max(), unitSystem),
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            if (detail.segments.isNotEmpty()) {
                item(key = "seg_header") {
                    Text(
                        text = "${strings.segmentsTitle} (${detail.segments.size})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineInk,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(detail.segments, key = { it.segmentIndex }) { seg ->
                    SegmentRow(seg = seg, unitSystem = unitSystem, strings = strings)
                }
            }
        }
    }

    if (showMetaDialog) {
        RecordCategoryLocationDialog(
            dialogTitle = org.editMetaTitle,
            isBatchMode = false,
            initialTitle = track.title,
            initialCategory = RecordOrganizer.effectiveCategory(track),
            initialResortId = track.resortId,
            initialRegionName = track.regionName,
            initialLocationLabel = track.locationLabel,
            initialNotes = track.notes,
            resorts = resorts,
            localeCode = localeCode,
            strings = strings,
            onDismiss = { showMetaDialog = false },
            onConfirm = { result ->
                showMetaDialog = false
                onUpdateMeta(result)
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(strings.deleteTrackConfirmTitle, fontWeight = FontWeight.Bold) },
            text = { Text(strings.deleteTrackConfirmBody) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDelete()
                }) {
                    Text(strings.deleteBtn, color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }
}

@Composable
private fun KpiCell(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = AlpineIce, shape = RoundedCornerShape(10.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Text(label, fontSize = 10.sp, color = AlpineMuted, maxLines = 1)
            Spacer(modifier = Modifier.height(2.dp))
            Text(value, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = AlpineInk, maxLines = 1)
        }
    }
}

@Composable
private fun SegmentRow(seg: TrackSegmentEntity, unitSystem: UnitSystem, strings: AppStrings) {
    val label = when (seg.kind) {
        "run" -> strings.segRun
        "lift" -> strings.segLift
        "walk" -> strings.segWalk
        "idle" -> strings.segIdle
        "moving" -> strings.segMoving
        else -> strings.segRest
    }
    val chipBg = when (seg.kind) {
        "run" -> OnlineBlueBg
        "lift" -> Color(0xFFF3E8FF)
        "moving" -> OfflineGreenBg
        else -> Color(0xFFF1F5F9)
    }
    val chipFg = when (seg.kind) {
        "run" -> AlpineBlue
        "lift" -> Color(0xFF6F3CBE)
        "moving" -> OfflineGreen
        else -> AlpineMuted
    }
    val durSec = ((seg.endTimeMs - seg.startTimeMs) / 1000L).coerceAtLeast(0L)

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, AlpineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(color = chipBg, shape = RoundedCornerShape(6.dp)) {
                Text(
                    text = label,
                    color = chipFg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Text(formatDist(seg.distanceM, unitSystem), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AlpineInk)
            Text(formatDuration(durSec), fontSize = 12.sp, color = AlpineMuted)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (seg.kind == "lift" || seg.eleGainM > seg.eleLossM) "+${formatEle(seg.eleGainM, unitSystem)}" else "-${formatEle(seg.eleLossM, unitSystem)}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = AlpineMuted,
            )
        }
    }
}
