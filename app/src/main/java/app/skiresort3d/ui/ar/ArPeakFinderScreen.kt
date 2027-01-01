package app.skiresort3d.ui.ar

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.skiresort3d.data.ar.ArPeak
import app.skiresort3d.data.ar.ArPeakMath
import app.skiresort3d.data.ar.ArPeakRepository
import app.skiresort3d.data.ar.ObserverPose
import app.skiresort3d.data.ar.ProjectedPeak
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.geo.ResortDemGrid
import app.skiresort3d.data.repository.PackRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

data class ArPeakStrings(
    val title: String,
    val cameraEnableBtn: String,
    val skyModeHint: String,
    val dragCalibrateHint: String,
    val showOccludedLabel: String,
    val occludedBadge: String,
    val distanceKm: (String) -> String,
    val elevationM: (Int) -> String,
    val bearingLabel: (Int, String) -> String,
    val resetOffsetBtn: String,
)

fun arPeakStringsFor(localeCode: String): ArPeakStrings = when {
    localeCode.startsWith("ja") -> ArPeakStrings(
        title = "オフライン AR 山座同定",
        cameraEnableBtn = "カメラ起動",
        skyModeHint = "カメラ未許可・オフライン地形シルエット表示中",
        dragCalibrateHint = "左右ドラッグで方位微調整",
        showOccludedLabel = "遮蔽峰を表示",
        occludedBadge = "稜線の裏側",
        distanceKm = { "${it} km" },
        elevationM = { "${it} m" },
        bearingLabel = { deg, dir -> "${deg}° $dir" },
        resetOffsetBtn = "補正リセット",
    )
    localeCode.startsWith("en") -> ArPeakStrings(
        title = "Offline AR Peak Finder",
        cameraEnableBtn = "Enable Camera",
        skyModeHint = "Offline Sky & Ridge Silhouette Mode",
        dragCalibrateHint = "Drag horizontally to calibrate compass",
        showOccludedLabel = "Show occluded",
        occludedBadge = "Behind ridge",
        distanceKm = { "${it} km" },
        elevationM = { "${it} m" },
        bearingLabel = { deg, dir -> "${deg}° $dir" },
        resetOffsetBtn = "Reset offset",
    )
    else -> ArPeakStrings(
        title = "離線 AR 山峰辨識",
        cameraEnableBtn = "開啟相機",
        skyModeHint = "離線天空與山脊剪影模式",
        dragCalibrateHint = "左右滑動可微調羅盤偏角",
        showOccludedLabel = "顯示遮蔽山峰",
        occludedBadge = "位於山脊後方",
        distanceKm = { "${it} km" },
        elevationM = { "${it} m" },
        bearingLabel = { deg, dir -> "${deg}° $dir" },
        resetOffsetBtn = "重設偏角",
    )
}

@Composable
fun ArPeakFinderScreen(
    resortId: String?,
    resortName: String?,
    observerLat: Double,
    observerLon: Double,
    observerEleM: Double,
    localeCode: String,
    packRepository: PackRepository,
    demSampler: DemElevationSampler,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val arStrings = remember(localeCode) { arPeakStringsFor(localeCode) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    // Load offline peaks (pack landmarks + Japan 100 peaks) & offline DEM grid on IO thread
    var peaks by remember { mutableStateOf<List<ArPeak>>(ArPeakRepository.JAPAN_PEAKS_OFFLINE) }
    var demGrid by remember { mutableStateOf<ResortDemGrid?>(null) }

    LaunchedEffect(resortId) {
        val (loadedPeaks, loadedDem) = withContext(Dispatchers.IO) {
            val repo = ArPeakRepository(packRepository)
            val pkList = repo.loadPeaksForResort(resortId)
            val grid = resortId?.let { runCatching { demSampler.loadGrid(it) }.getOrNull() }
            pkList to grid
        }
        peaks = loadedPeaks
        demGrid = loadedDem
    }

    // Refine observer elevation with offline DEM if available (+ 2 m standing eye height)
    val effectiveEleM = remember(demGrid, observerLat, observerLon, observerEleM) {
        val demH = demGrid?.sampleElevationMeters(observerLat, observerLon)
        (demH ?: observerEleM) + 2.0
    }

    // Device orientation via TYPE_ROTATION_VECTOR with low-pass smoothing + manual drag offset
    var sensorAzimuthDeg by remember { mutableDoubleStateOf(270.0) } // Default West toward Alps
    var sensorPitchDeg by remember { mutableDoubleStateOf(6.0) }
    var hasLiveSensor by remember { mutableStateOf(false) }
    var manualAzOffsetDeg by remember { mutableDoubleStateOf(0.0) }
    var manualPitchOffsetDeg by remember { mutableDoubleStateOf(0.0) }

    var maxDistanceKm by remember { mutableDoubleStateOf(80.0) }
    var includeOccluded by remember { mutableStateOf(true) }
    var selectedPeak by remember { mutableStateOf<ProjectedPeak?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize(1080, 1920)) }
    var cameraOpticalFov by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    // True-North magnetic declination at observer's location (Japan is ~ -7.5° to -10° W)
    val magneticDeclinationDeg = remember(observerLat, observerLon, effectiveEleM) {
        runCatching {
            GeomagneticField(
                observerLat.toFloat(),
                observerLon.toFloat(),
                effectiveEleM.toFloat(),
                System.currentTimeMillis(),
            ).declination.toDouble()
        }.getOrDefault(0.0)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(context, lifecycleOwner, magneticDeclinationDeg) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val rotSensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sm == null || rotSensor == null) {
            onDispose { }
        } else {
            val rotMat = FloatArray(9)
            val remapped = FloatArray(9)
            val orient = FloatArray(3)
            var smoothAz = sensorAzimuthDeg
            var smoothPitch = sensorPitchDeg
            var initialized = false

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(rotMat, event.values)
                    val displayRot = currentDisplayRotation(context)
                    val (axisX, axisY) = when (displayRot) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Z to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Z
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Z to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Z
                    }
                    SensorManager.remapCoordinateSystem(rotMat, axisX, axisY, remapped)
                    SensorManager.getOrientation(remapped, orient)
                    val rawMagAz = Math.toDegrees(orient[0].toDouble())
                    val rawTrueAz = ArPeakMath.normalizeAzimuth(rawMagAz + magneticDeclinationDeg)
                    val rawPitch = -Math.toDegrees(orient[1].toDouble()).coerceIn(-75.0, 75.0)
                    if (!initialized) {
                        smoothAz = rawTrueAz
                        smoothPitch = rawPitch
                        initialized = true
                    } else {
                        val deltaAz = ArPeakMath.signedAngleDeltaDeg(rawTrueAz, smoothAz)
                        smoothAz = ArPeakMath.normalizeAzimuth(smoothAz + deltaAz * 0.22)
                        smoothPitch += (rawPitch - smoothPitch) * 0.22
                    }
                    hasLiveSensor = true
                    sensorAzimuthDeg = smoothAz
                    sensorPitchDeg = smoothPitch
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sm.registerListener(listener, rotSensor, SensorManager.SENSOR_DELAY_UI)
            val lifecycleObserver = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> sm.unregisterListener(listener)
                    Lifecycle.Event.ON_RESUME -> sm.registerListener(listener, rotSensor, SensorManager.SENSOR_DELAY_UI)
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
                sm.unregisterListener(listener)
            }
        }
    }

    val effectiveAzimuth = ArPeakMath.normalizeAzimuth(sensorAzimuthDeg + manualAzOffsetDeg)
    val effectivePitch = (sensorPitchDeg + manualPitchOffsetDeg).coerceIn(-65.0, 65.0)

    val (activeHfov, activeVfov) = remember(hasCameraPermission, cameraOpticalFov, viewportSize) {
        if (hasCameraPermission && cameraOpticalFov != null) {
            cameraOpticalFov!!
        } else {
            ArPeakMath.fallbackFovForViewport(viewportSize.width, viewportSize.height)
        }
    }

    val pose = remember(
        observerLat,
        observerLon,
        effectiveEleM,
        effectiveAzimuth,
        effectivePitch,
        activeHfov,
        activeVfov,
    ) {
        ObserverPose(
            lat = observerLat,
            lon = observerLon,
            elevationM = effectiveEleM,
            azimuthDeg = effectiveAzimuth,
            pitchDeg = effectivePitch,
            hfovDeg = activeHfov,
            vfovDeg = activeVfov,
        )
    }

    val projectedPeaks = remember(peaks, pose, maxDistanceKm, demGrid, includeOccluded) {
        ArPeakMath.projectPeaks(
            peaks = peaks,
            pose = pose,
            maxDistanceKm = maxDistanceKm,
            demGrid = demGrid,
            includeOccluded = includeOccluded,
        )
    }

    val horizonProfile = remember(pose, demGrid) {
        ArPeakMath.computeHorizonProfile(pose = pose, demGrid = demGrid, sampleCount = 44)
    }

    val density = LocalDensity.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A192B))
            .onSizeChanged { viewportSize = it }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    // Dragging finger right pans camera view left (decreases azimuth)
                    manualAzOffsetDeg -= dragAmount.x * 0.14
                    if (!hasLiveSensor) {
                        manualPitchOffsetDeg = (manualPitchOffsetDeg + dragAmount.y * 0.08)
                            .coerceIn(-35.0, 45.0)
                    }
                }
            },
    ) {
        // 1. Live Camera2 preview OR offline alpine sky gradient fallback
        if (hasCameraPermission) {
            Camera2PreviewSurface(
                onOpticalFovReady = { hfov, vfov -> cameraOpticalFov = hfov to vfov },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF0B2545),
                                Color(0xFF1D4E7A),
                                Color(0xFF6FA1CC),
                                Color(0xFF1E3246),
                            ),
                        ),
                    ),
            )
        }

        // 2. DEM Horizon Ridge Silhouette + Peak Leader Lines + Center Crosshair
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Draw offline DEM horizon ridge line
            if (horizonProfile.size >= 2) {
                val ridgePath = Path()
                horizonProfile.forEachIndexed { idx, pt ->
                    val x = pt.screenX * w
                    val y = pt.screenY * h
                    if (idx == 0) ridgePath.moveTo(x, y) else ridgePath.lineTo(x, y)
                }
                if (!hasCameraPermission) {
                    val fillPath = Path().apply {
                        addPath(ridgePath)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        color = Color(0xCC13263B),
                    )
                }
                drawPath(
                    path = ridgePath,
                    color = Color(0xCC38BDF8),
                    style = Stroke(width = 3f),
                )
            }

            // Draw vertical leader stems from summit dot to AR label
            val dashed = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            for (proj in projectedPeaks) {
                val px = proj.screenX * w
                val py = proj.screenY * h
                val ly = proj.labelY * h
                val lineColor = if (proj.occluded) Color(0x88CBD5E1) else Color(0xEEFFFFFF)
                drawLine(
                    color = lineColor,
                    start = Offset(px, ly + 14f),
                    end = Offset(px, py),
                    strokeWidth = if (proj.occluded) 2f else 2.5f,
                    pathEffect = if (proj.occluded) dashed else null,
                )
                drawCircle(
                    color = if (proj.occluded) Color(0xAA94A3B8) else Color(0xFF38BDF8),
                    radius = if (proj.occluded) 4.5f else 6f,
                    center = Offset(px, py),
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.2f,
                    center = Offset(px, py),
                )
            }

            // Subtle horizon center reticle
            val cx = w * 0.5f
            val cy = h * 0.5f
            drawLine(
                color = Color(0x66FFFFFF),
                start = Offset(cx - 18f, cy),
                end = Offset(cx + 18f, cy),
                strokeWidth = 1.5f,
            )
            drawLine(
                color = Color(0x66FFFFFF),
                start = Offset(cx, cy - 18f),
                end = Offset(cx, cy + 18f),
                strokeWidth = 1.5f,
            )
        }

        // 3. Clickable Floating AR Peak Callout Chips
        val vw = viewportSize.width.coerceAtLeast(1)
        val vh = viewportSize.height.coerceAtLeast(1)
        val halfChipPx = with(density) { 58.dp.roundToPx() }
        val chipHeightOffsetPx = with(density) { 20.dp.roundToPx() }
        for (proj in projectedPeaks) {
            val xPx = (proj.screenX * vw).roundToInt()
            val yPx = (proj.labelY * vh).roundToInt()
            val clampedX = (xPx - halfChipPx).coerceIn(8, (vw - halfChipPx * 2 - 8).coerceAtLeast(8))
            val isSelected = selectedPeak?.peak?.id == proj.peak.id

            Surface(
                color = when {
                    isSelected -> Color(0xEE0284C7)
                    proj.occluded -> Color(0x990F172A)
                    else -> Color(0xCC0B1D33)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .offset { IntOffset(clampedX, (yPx - chipHeightOffsetPx).coerceAtLeast(8)) }
                    .clickable { selectedPeak = proj },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = proj.peak.localizedName(localeCode),
                        color = if (proj.occluded) Color(0xFFCBD5E1) else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${proj.peak.elevationM.roundToInt()}m · ${"%.1f".format(proj.distanceM / 1000.0)}km",
                        color = if (proj.occluded) Color(0xFF94A3B8) else Color(0xFFBAE6FD),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }

        // 4. Top Compass Tape + Close & Camera Permission Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC061322), Color.Transparent),
                    ),
                )
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Landscape,
                    contentDescription = null,
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = arStrings.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = buildString {
                            if (!resortName.isNullOrBlank()) append("$resortName · ")
                            append("${effectiveEleM.roundToInt()}m · ")
                            append(
                                arStrings.bearingLabel(
                                    effectiveAzimuth.roundToInt(),
                                    ArPeakMath.compassCardinal(effectiveAzimuth),
                                ),
                            )
                        },
                        color = Color(0xFFBAE6FD),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (!hasCameraPermission) {
                    Surface(
                        onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                        color = Color(0xFF0284C7),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = arStrings.cameraEnableBtn,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                    )
                }
            }

            // Compass ribbon showing cardinal ticks across current FOV
            Surface(
                color = Color(0x88061322),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    listOf(-30.0, -15.0, 0.0, 15.0, 30.0).forEach { delta ->
                        val az = ArPeakMath.normalizeAzimuth(effectiveAzimuth + delta)
                        val isCenter = delta == 0.0
                        Text(
                            text = "${ArPeakMath.compassCardinal(az)} ${az.roundToInt()}°",
                            color = if (isCenter) Color(0xFF38BDF8) else Color(0xCCFFFFFF),
                            fontSize = if (isCenter) 12.sp else 10.5.sp,
                            fontWeight = if (isCenter) FontWeight.ExtraBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 5. Bottom Controls & Selected Peak Detail Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xDD061322)),
                    ),
                )
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            selectedPeak?.let { sel ->
                Surface(
                    color = Color(0xEE0F2942),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sel.peak.localizedName(localeCode),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = buildString {
                                    append(arStrings.elevationM(sel.peak.elevationM.roundToInt()))
                                    append(" · ")
                                    append(arStrings.distanceKm("%.1f".format(sel.distanceM / 1000.0)))
                                    append(" · ")
                                    append(
                                        arStrings.bearingLabel(
                                            sel.azimuthDeg.roundToInt(),
                                            ArPeakMath.compassCardinal(sel.azimuthDeg),
                                        ),
                                    )
                                    if (sel.occluded) append(" · ${arStrings.occludedBadge}")
                                },
                                color = Color(0xFFBAE6FD),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        IconButton(onClick = { selectedPeak = null }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = Color(0xFFCBD5E1),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                listOf(30.0, 80.0, 150.0).forEach { km ->
                    val active = abs(maxDistanceKm - km) < 1.0
                    Surface(
                        onClick = { maxDistanceKm = km },
                        color = if (active) Color(0xFF0284C7) else Color(0xAA0F2942),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "${km.roundToInt()}km",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                Surface(
                    onClick = { includeOccluded = !includeOccluded },
                    color = if (includeOccluded) Color(0xFF1D5C99) else Color(0xAA0F2942),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = arStrings.showOccludedLabel,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }

                if (abs(manualAzOffsetDeg) > 1.0 || abs(manualPitchOffsetDeg) > 1.0) {
                    Surface(
                        onClick = {
                            manualAzOffsetDeg = 0.0
                            manualPitchOffsetDeg = 0.0
                        },
                        color = Color(0xCC475569),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = arStrings.resetOffsetBtn,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Explore,
                    contentDescription = null,
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (hasCameraPermission) {
                        arStrings.dragCalibrateHint
                    } else {
                        "${arStrings.skyModeHint} · ${arStrings.dragCalibrateHint}"
                    },
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.sp,
                )
            }
        }
    }
}

private fun currentDisplayRotation(context: Context): Int {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
    }.getOrDefault(Surface.ROTATION_0)
}

private fun displayRotationToDegrees(rotation: Int): Int = when (rotation) {
    Surface.ROTATION_90 -> 90
    Surface.ROTATION_180 -> 180
    Surface.ROTATION_270 -> 270
    else -> 0
}

private class Camera2PreviewHolder {
    val disposed = AtomicBoolean(false)
    val generation = AtomicLong(0L)
    private val lock = Any()
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var surface: Surface? = null
    var previewSize: Size = Size(1280, 720)
    var sensorOrientation: Int = 90
    var sensorWidthMm: Double = 0.0
    var sensorHeightMm: Double = 0.0
    var focalLengthMm: Double = 0.0

    fun beginOpen(): Long = generation.incrementAndGet()

    fun isCurrent(gen: Long): Boolean = !disposed.get() && generation.get() == gen

    fun attachDevice(gen: Long, dev: CameraDevice): Boolean {
        synchronized(lock) {
            if (!isCurrent(gen)) {
                runCatching { dev.close() }
                return false
            }
            runCatching { device?.close() }
            device = dev
            return true
        }
    }

    fun attachSession(gen: Long, dev: CameraDevice, sess: CameraCaptureSession, surf: Surface): Boolean {
        synchronized(lock) {
            if (!isCurrent(gen) || device !== dev) {
                runCatching { sess.close() }
                runCatching { surf.release() }
                return false
            }
            runCatching { session?.close() }
            runCatching { surface?.release() }
            session = sess
            surface = surf
            return true
        }
    }

    fun closeCamera() {
        generation.incrementAndGet()
        synchronized(lock) {
            runCatching { session?.close() }
            runCatching { device?.close() }
            runCatching { surface?.release() }
            session = null
            device = null
            surface = null
        }
    }

    fun dispose() {
        disposed.set(true)
        closeCamera()
    }
}

private fun applyCenterCropTransform(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    previewSize: Size,
    sensorOrientation: Int,
    displayRotation: Int,
) {
    if (viewWidth <= 0 || viewHeight <= 0 || previewSize.width <= 0 || previewSize.height <= 0) return
    val matrix = Matrix()
    val cx = viewWidth / 2f
    val cy = viewHeight / 2f
    val bufW = previewSize.width.toFloat()
    val bufH = previewSize.height.toFloat()

    if (displayRotation == Surface.ROTATION_90 || displayRotation == Surface.ROTATION_270) {
        val scale = maxOf(viewWidth / bufW, viewHeight / bufH)
        matrix.postScale((bufH * scale) / viewWidth, (bufW * scale) / viewHeight, cx, cy)
        matrix.postRotate(if (displayRotation == Surface.ROTATION_90) 270f else 90f, cx, cy)
    } else {
        val swapped = sensorOrientation == 90 || sensorOrientation == 270
        val natW = if (swapped) bufH else bufW
        val natH = if (swapped) bufW else bufH
        val scale = maxOf(viewWidth / natW, viewHeight / natH)
        matrix.postScale((natW * scale) / viewWidth, (natH * scale) / viewHeight, cx, cy)
        if (displayRotation == Surface.ROTATION_180) {
            matrix.postRotate(180f, cx, cy)
        }
    }
    textureView.post { textureView.setTransform(matrix) }
}

/**
 * Lightweight zero-dependency Camera2 TextureView preview (back camera) with
 * center-crop aspect correction, optical FOV calculation, and race-free lifecycle cleanup.
 */
@SuppressLint("MissingPermission")
@Composable
private fun Camera2PreviewSurface(
    onOpticalFovReady: (Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val holder = remember { Camera2PreviewHolder() }
    val bgThread = remember { HandlerThread("ArPeakCamThread").apply { start() } }
    val bgHandler = remember { Handler(bgThread.looper) }
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> holder.closeCamera()
                Lifecycle.Event.ON_RESUME -> {
                    val tv = textureViewRef
                    val st = tv?.surfaceTexture
                    if (tv != null && tv.isAvailable && st != null && tv.width > 0 && tv.height > 0) {
                        openBackCamera(
                            ctx = context,
                            textureView = tv,
                            surfaceTexture = st,
                            viewWidth = tv.width,
                            viewHeight = tv.height,
                            handler = bgHandler,
                            holder = holder,
                            onOpticalFovReady = onOpticalFovReady,
                        )
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.dispose()
            bgHandler.post {
                holder.closeCamera()
                runCatching { bgThread.quitSafely() }
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                textureViewRef = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surfaceTexture: SurfaceTexture,
                        width: Int,
                        height: Int,
                    ) {
                        openBackCamera(
                            ctx = context,
                            textureView = this@apply,
                            surfaceTexture = surfaceTexture,
                            viewWidth = width,
                            viewHeight = height,
                            handler = bgHandler,
                            holder = holder,
                            onOpticalFovReady = onOpticalFovReady,
                        )
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                        val dispRot = currentDisplayRotation(context)
                        applyCenterCropTransform(
                            textureView = this@apply,
                            viewWidth = w,
                            viewHeight = h,
                            previewSize = holder.previewSize,
                            sensorOrientation = holder.sensorOrientation,
                            displayRotation = dispRot,
                        )
                        if (holder.focalLengthMm > 0.0) {
                            val relRot = (holder.sensorOrientation - displayRotationToDegrees(dispRot) + 360) % 360
                            val (hfov, vfov) = ArPeakMath.computeOpticalFovDeg(
                                sensorWidthMm = holder.sensorWidthMm,
                                sensorHeightMm = holder.sensorHeightMm,
                                focalLengthMm = holder.focalLengthMm,
                                viewWidth = w,
                                viewHeight = h,
                                relativeRotationDeg = relRot,
                            )
                            post { onOpticalFovReady(hfov, vfov) }
                        }
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        holder.closeCamera()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
    )
}

@SuppressLint("MissingPermission")
private fun openBackCamera(
    ctx: Context,
    textureView: TextureView,
    surfaceTexture: SurfaceTexture,
    viewWidth: Int,
    viewHeight: Int,
    handler: Handler,
    holder: Camera2PreviewHolder,
    onOpticalFovReady: (Double, Double) -> Unit,
) {
    if (holder.disposed.get()) return
    val manager = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
    val backId = runCatching {
        manager.cameraIdList.firstOrNull { id ->
            val chars = manager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: manager.cameraIdList.firstOrNull()
    }.getOrNull() ?: return

    val dispRot = currentDisplayRotation(ctx)
    runCatching {
        val chars = manager.getCameraCharacteristics(backId)
        val sensorOri = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        holder.sensorOrientation = sensorOri

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val choices = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        val chosenSize = choices
            .filter { it.width <= 1920 && it.height <= 1080 }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: choices.minByOrNull { it.width.toLong() * it.height.toLong() }
            ?: Size(1280, 720)
        holder.previewSize = chosenSize

        val physSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        if (physSize != null && focals != null && focals.isNotEmpty()) {
            holder.sensorWidthMm = physSize.width.toDouble()
            holder.sensorHeightMm = physSize.height.toDouble()
            holder.focalLengthMm = focals[0].toDouble()
            val relRot = (sensorOri - displayRotationToDegrees(dispRot) + 360) % 360
            val (hfov, vfov) = ArPeakMath.computeOpticalFovDeg(
                sensorWidthMm = holder.sensorWidthMm,
                sensorHeightMm = holder.sensorHeightMm,
                focalLengthMm = holder.focalLengthMm,
                viewWidth = viewWidth,
                viewHeight = viewHeight,
                relativeRotationDeg = relRot,
            )
            textureView.post { onOpticalFovReady(hfov, vfov) }
        }

        applyCenterCropTransform(
            textureView = textureView,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            previewSize = chosenSize,
            sensorOrientation = sensorOri,
            displayRotation = dispRot,
        )
    }

    val openGen = holder.beginOpen()
    runCatching {
        manager.openCamera(
            backId,
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!holder.attachDevice(openGen, camera)) {
                        return
                    }
                    var surface: Surface? = null
                    runCatching {
                        val size = holder.previewSize
                        surfaceTexture.setDefaultBufferSize(size.width, size.height)
                        val createdSurface = Surface(surfaceTexture)
                        surface = createdSurface
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(createdSurface)
                        }
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(createdSurface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    if (!holder.attachSession(openGen, camera, session, createdSurface)) return
                                    runCatching {
                                        session.setRepeatingRequest(req.build(), null, handler)
                                    }.onFailure {
                                        holder.closeCamera()
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    runCatching { createdSurface.release() }
                                    holder.closeCamera()
                                }
                            },
                            handler,
                        )
                    }.onFailure {
                        runCatching { surface?.release() }
                        holder.closeCamera()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    holder.closeCamera()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    holder.closeCamera()
                }
            },
            handler,
        )
    }
}
