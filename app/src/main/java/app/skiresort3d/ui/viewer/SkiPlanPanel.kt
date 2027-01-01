package app.skiresort3d.ui.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.navigation.NavigationEngine
import app.skiresort3d.ui.i18n.AppStrings
import app.skiresort3d.ui.navigation.SkiPlanDraftState
import app.skiresort3d.ui.records.formatDist
import app.skiresort3d.ui.records.formatDuration
import app.skiresort3d.ui.records.formatEle
import app.skiresort3d.ui.theme.AlpineBlue
import app.skiresort3d.ui.theme.AlpineInk
import app.skiresort3d.ui.theme.AlpineMuted
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkiPlanToolbar(
    draft: SkiPlanDraftState,
    unitSystem: UnitSystem,
    strings: AppStrings,
    resortRoutes: List<RouteEntity> = emptyList(),
    onToggleCollapsed: (Boolean) -> Unit = {},
    onSetInteractionMode: (String) -> Unit = {},
    onToggleDrawMode: (Boolean) -> Unit = {},
    onUndo: () -> Unit,
    onReverse: () -> Unit = {},
    onClear: () -> Unit,
    onTitleChange: (String) -> Unit,
    onUpdateWaypoint: (Int, String, String) -> Unit,
    onDeleteWaypoint: (Int) -> Unit,
    onLoadSavedRoute: (RouteEntity) -> Unit = {},
    onDeleteSavedRoute: (String) -> Unit = {},
    onImportGpx: () -> Unit = {},
    onSave: () -> Unit,
    onNavigate: () -> Unit,
    onShareGpx: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEditSheet by remember { mutableStateOf(false) }
    var showRoutesSheet by remember { mutableStateOf(false) }
    var showElevation by rememberSaveable { mutableStateOf(false) }

    val metrics = remember(draft.waypoints) {
        NavigationEngine.estimateRouteMetrics(draft.waypoints, "ski")
    }
    val ascentM = remember(draft.waypoints) {
        var gain = 0.0
        for (i in 1 until draft.waypoints.size) {
            val d = draft.waypoints[i].ele - draft.waypoints[i - 1].ele
            if (d > 0) gain += d
        }
        gain
    }

    val activeMode = draft.interactionMode.ifBlank { if (draft.drawMode) "draw" else "browse" }

    // Collapsed pill state — preserves draft waypoints & gives maximum 3D map viewport
    if (draft.isCollapsed) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                onClick = { onToggleCollapsed(false) },
                color = Color.White.copy(alpha = 0.96f),
                shadowElevation = 6.dp,
                shape = RoundedCornerShape(999.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Icon(
                        imageVector = when (activeMode) {
                            "tap" -> Icons.Rounded.AddLocationAlt
                            "draw" -> Icons.Rounded.Draw
                            else -> Icons.Rounded.PanTool
                        },
                        contentDescription = null,
                        tint = AlpineBlue,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${draft.waypoints.size} pts",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AlpineBlue,
                    )
                    if (draft.waypoints.size >= 2) {
                        Text(
                            text = "· ${formatDist(metrics.totalDistance3dM, unitSystem)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AlpineInk,
                        )
                    }
                    Surface(
                        onClick = {
                            val next = when (activeMode) {
                                "browse" -> "tap"
                                "tap" -> "draw"
                                else -> "browse"
                            }
                            onSetInteractionMode(next)
                        },
                        color = AlpineBlue.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = when (activeMode) {
                                "tap" -> strings.planTapMode
                                "draw" -> strings.planDrawMode
                                else -> strings.planBrowseMode
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = AlpineBlue,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = strings.planExpand,
                        tint = AlpineBlue,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        return
    }

    Surface(
        color = Color.White.copy(alpha = 0.97f),
        shadowElevation = 6.dp,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Mode chips + collapse/close controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = activeMode == "browse",
                    onClick = { onSetInteractionMode("browse") },
                    leadingIcon = { Icon(Icons.Rounded.PanTool, null, Modifier.size(14.dp)) },
                    label = { Text(strings.planBrowseMode, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                )
                FilterChip(
                    selected = activeMode == "tap",
                    onClick = { onSetInteractionMode("tap") },
                    leadingIcon = { Icon(Icons.Rounded.AddLocationAlt, null, Modifier.size(14.dp)) },
                    label = { Text(strings.planTapMode, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                )
                FilterChip(
                    selected = activeMode == "draw",
                    onClick = { onSetInteractionMode("draw") },
                    leadingIcon = { Icon(Icons.Rounded.Draw, null, Modifier.size(14.dp)) },
                    label = { Text(strings.planDrawMode, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                )
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = { onToggleCollapsed(true) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = strings.planCollapse)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = strings.cancelBtn)
                }
            }

            // Live metrics + utility actions (undo / reverse / edit / elevation toggle)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${draft.waypoints.size} pts",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlpineBlue,
                )
                Text(formatDist(metrics.totalDistance3dM, unitSystem), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AlpineInk)
                Text("+${formatEle(ascentM, unitSystem)}", fontSize = 11.sp, color = Color(0xFF047857))
                Text("-${formatEle(metrics.verticalDropM, unitSystem)}", fontSize = 11.sp, color = Color(0xFFBE123C))
                Text("~${formatDuration(metrics.estimatedDurationSec)}", fontSize = 11.sp, color = AlpineMuted)
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onUndo, enabled = draft.waypoints.isNotEmpty(), modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = strings.planUndo, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onReverse, enabled = draft.waypoints.size >= 2, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = strings.planReverse, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { showEditSheet = true }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Edit, contentDescription = strings.planEditPoints, modifier = Modifier.size(17.dp))
                }
            }

            // Collapsible mini elevation profile chart
            if (draft.waypoints.size >= 2) {
                Surface(
                    onClick = { showElevation = !showElevation },
                    color = Color(0xFFF1F6FB),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = strings.planElevationTitle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AlpineInk,
                            )
                            Icon(
                                imageVector = if (showElevation) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                                contentDescription = null,
                                tint = AlpineBlue,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (showElevation) {
                            Spacer(modifier = Modifier.height(4.dp))
                            MiniElevationProfile(waypoints = draft.waypoints, unitSystem = unitSystem)
                        }
                    }
                }
            }

            // Primary action row
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onSave,
                    enabled = draft.waypoints.size >= 2,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Save, null, Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(strings.saveBtn, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Button(
                    onClick = onNavigate,
                    enabled = draft.waypoints.size >= 2,
                    colors = ButtonDefaults.buttonColors(containerColor = AlpineBlue),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1.1f),
                ) {
                    Icon(Icons.Rounded.Navigation, null, Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(strings.navStartBtn, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showRoutesSheet = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = strings.planSavedRoutes, modifier = Modifier.size(16.dp))
                }
                OutlinedButton(
                    onClick = onShareGpx,
                    enabled = draft.waypoints.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                }
            }
        }
    }

    if (showEditSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEditSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(strings.planEditPoints, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = AlpineInk)
                    if (draft.waypoints.isNotEmpty()) {
                        OutlinedButton(onClick = onClear) {
                            Text(strings.clearSearch, fontSize = 12.sp)
                        }
                    }
                }
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = onTitleChange,
                    singleLine = true,
                    label = { Text(strings.planRouteTitleLabel) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(draft.waypoints, key = { idx, wp -> "${wp.id}_$idx" }) { idx, wp ->
                        Surface(
                            color = Color(0xFFF4F8FC),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("${idx + 1}", fontWeight = FontWeight.Bold, color = AlpineBlue)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OutlinedTextField(
                                        value = wp.name,
                                        onValueChange = { onUpdateWaypoint(idx, it, wp.note) },
                                        singleLine = true,
                                        label = { Text("Name", fontSize = 10.sp) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = wp.note,
                                        onValueChange = { onUpdateWaypoint(idx, wp.name, it) },
                                        singleLine = true,
                                        label = { Text("Note", fontSize = 10.sp) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                IconButton(onClick = { onDeleteWaypoint(idx) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = Color(0xFFDC2626))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRoutesSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showRoutesSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(strings.planSavedRoutes, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = AlpineInk)
                    OutlinedButton(
                        onClick = {
                            showRoutesSheet = false
                            onImportGpx()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.FileUpload, null, Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.planImportGpx, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()
                if (resortRoutes.isEmpty()) {
                    Text(
                        text = strings.planNoSavedRoutes,
                        color = AlpineMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(resortRoutes, key = { it.id }) { route ->
                            Surface(
                                color = Color(0xFFF4F8FC),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showRoutesSheet = false
                                        onLoadSavedRoute(route)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = route.title,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AlpineInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = route.locationLabel ?: "",
                                            fontSize = 11.sp,
                                            color = AlpineMuted,
                                            maxLines = 1,
                                        )
                                    }
                                    IconButton(onClick = { onDeleteSavedRoute(route.id) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.Delete, contentDescription = strings.deleteBtn, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniElevationProfile(
    waypoints: List<RouteWaypoint>,
    unitSystem: UnitSystem,
) {
    val validWaypoints = remember(waypoints) {
        waypoints.filter { it.lat.isFinite() && it.lon.isFinite() && it.ele.isFinite() }
    }
    if (validWaypoints.size < 2) return

    val profileData = remember(validWaypoints) {
        val cumDists = DoubleArray(validWaypoints.size)
        var acc = 0.0
        var minE = Double.POSITIVE_INFINITY
        var maxE = Double.NEGATIVE_INFINITY
        for (i in validWaypoints.indices) {
            if (i > 0) {
                val a = validWaypoints[i - 1]
                val b = validWaypoints[i]
                val step = GeoUtils.haversineDistanceKm(a.lat, a.lon, b.lat, b.lon) * 1000.0
                if (step.isFinite()) acc += step
            }
            cumDists[i] = acc
            val e = validWaypoints[i].ele
            if (e < minE) minE = e
            if (e > maxE) maxE = e
        }
        Triple(cumDists, minE, maxE)
    }

    val (cumDists, minEle, maxEle) = profileData
    if (!minEle.isFinite() || !maxEle.isFinite()) return
    val totalDist = cumDists.lastOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val eleSpan = abs(maxEle - minEle).coerceAtLeast(10.0)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatEle(minEle, unitSystem), fontSize = 9.sp, color = AlpineMuted)
            Text(formatEle(maxEle, unitSystem), fontSize = 9.sp, color = AlpineInk, fontWeight = FontWeight.Bold)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(Color.White, RoundedCornerShape(6.dp))
                .padding(horizontal = 4.dp, vertical = 6.dp),
        ) {
            val w = size.width
            val h = size.height
            val linePath = Path()
            val areaPath = Path()
            for (i in validWaypoints.indices) {
                val x = ((cumDists[i] / totalDist) * w).toFloat().coerceIn(0f, w)
                val y = (h - ((validWaypoints[i].ele - minEle) / eleSpan) * h).toFloat().coerceIn(0f, h)
                if (i == 0) {
                    linePath.moveTo(x, y)
                    areaPath.moveTo(x, h)
                    areaPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    areaPath.lineTo(x, y)
                }
            }
            areaPath.lineTo(w, h)
            areaPath.close()

            drawPath(
                path = areaPath,
                brush = Brush.verticalGradient(
                    colors = listOf(AlpineBlue.copy(alpha = 0.28f), AlpineBlue.copy(alpha = 0.03f)),
                ),
            )
            drawPath(
                path = linePath,
                color = AlpineBlue,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            for (i in validWaypoints.indices) {
                val x = ((cumDists[i] / totalDist) * w).toFloat().coerceIn(0f, w)
                val y = (h - ((validWaypoints[i].ele - minEle) / eleSpan) * h).toFloat().coerceIn(0f, h)
                val dotColor = when (i) {
                    0 -> Color(0xFF16A34A)
                    validWaypoints.lastIndex -> Color(0xFFDC2626)
                    else -> AlpineBlue
                }
                drawCircle(color = dotColor, radius = 3.dp.toPx(), center = Offset(x, y))
            }
        }
    }
}
