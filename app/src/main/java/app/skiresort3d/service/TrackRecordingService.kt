package app.skiresort3d.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.skiresort3d.MainActivity
import app.skiresort3d.R
import app.skiresort3d.data.db.SkiResortDatabase
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.TrackRepository
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class TrackRecordingService : Service(), SensorEventListener {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dbDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val serviceScope = CoroutineScope(SupervisorJob() + dbDispatcher)
    private val dbMutex = Mutex()
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var packRepository: PackRepository
    private lateinit var trackRepository: TrackRepository
    private var sensorManager: SensorManager? = null
    @Volatile private var latestPressureHpa: Double? = null
    private val wakeLockGuard = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var lastWakeLockRenewMs: Long = 0L

    private var timerJob: Job? = null
    @Volatile private var activeTrackId: String? = null
    @Volatile private var isStarting: Boolean = false
    @Volatile private var isStopping: Boolean = false
    @Volatile private var activeActivityType: String = "ski"
    @Volatile private var samplingIntervalSec: Int = 1
    @Volatile private var isPaused: Boolean = false
    @Volatile private var nextPointIsBreak: Boolean = false
    private var lastSavedLocation: Location? = null
    @Volatile private var accumulatedDistM: Double = 0.0
    @Volatile private var activeElapsedSec: Long = 0L
    @Volatile private var baseElapsedSec: Long = 0L
    @Volatile private var segmentStartRealtimeMs: Long = 0L
    @Volatile private var pointCount: Int = 0

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (isPaused) return
            for (loc in result.locations) {
                handleNewLocation(loc)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        val db = SkiResortDatabase.getInstance(this)
        packRepository = PackRepository(this)
        trackRepository = TrackRepository(db.trackDao(), DemElevationSampler(packRepository))
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null) {
            if (activeTrackId == null && !isStarting) stopSelf()
            return START_NOT_STICKY
        }
        when (action) {
            ACTION_START -> {
                val activityType = intent.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: "ski"
                val resortId = intent.getStringExtra(EXTRA_RESORT_ID)
                val regionName = intent.getStringExtra(EXTRA_REGION_NAME)
                val locationLabel = intent.getStringExtra(EXTRA_LOCATION_LABEL)
                val category = intent.getStringExtra(EXTRA_CATEGORY)
                val intervalSec = intent.getIntExtra(EXTRA_INTERVAL_SEC, 1).coerceIn(1, 5)
                val resumeTrackId = intent.getStringExtra(EXTRA_RESUME_TRACK_ID)
                startRecording(
                    activityType = activityType,
                    resortId = resortId,
                    regionName = regionName,
                    locationLabel = locationLabel,
                    category = category,
                    intervalSec = intervalSec,
                    resumeTrackId = resumeTrackId,
                )
            }
            ACTION_PAUSE -> {
                if (activeTrackId == null && !isStarting) stopSelf() else pauseRecording()
            }
            ACTION_RESUME -> {
                if (activeTrackId == null && !isStarting) stopSelf() else resumeRecording()
            }
            ACTION_STOP -> stopAndFinalize()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun startRecording(
        activityType: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        category: String?,
        intervalSec: Int,
        resumeTrackId: String?,
    ) {
        if (activeTrackId != null || isStarting) return
        if (!hasLocationPermission()) {
            RecordingController.reset()
            stopSelf()
            return
        }

        activeActivityType = activityType
        samplingIntervalSec = intervalSec
        isPaused = false
        isStopping = false
        isStarting = true

        val notif = buildNotification(0L, 0.0, paused = false)
        val startedForeground = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }.isSuccess
        if (!startedForeground) {
            isStarting = false
            RecordingController.reset()
            stopSelf()
            return
        }

        serviceScope.launch {
            val nowMs = System.currentTimeMillis()
            val trackId = dbMutex.withLock {
                if (!resumeTrackId.isNullOrBlank()) {
                    val existing = trackRepository.getTrack(resumeTrackId)
                    if (existing != null) {
                        activeActivityType = existing.activityType
                        val pts = trackRepository.getPoints(existing.id)
                        pointCount = pts.size
                        val (resumedDistM, resumedSec) = computeResumedProgress(pts)
                        accumulatedDistM = maxOf(existing.totalDistanceM, resumedDistM)
                        activeElapsedSec = maxOf(existing.durationSec, resumedSec)
                        nextPointIsBreak = pts.isNotEmpty()
                        lastSavedLocation = null
                        existing.id
                    } else {
                        createNewTrack(activityType, resortId, regionName, locationLabel, category, nowMs)
                    }
                } else {
                    pointCount = 0
                    accumulatedDistM = 0.0
                    activeElapsedSec = 0L
                    lastSavedLocation = null
                    nextPointIsBreak = false
                    createNewTrack(activityType, resortId, regionName, locationLabel, category, nowMs)
                }
            }
            activeTrackId = trackId
            baseElapsedSec = activeElapsedSec
            segmentStartRealtimeMs = SystemClock.elapsedRealtime()
            isStarting = false
            if (isStopping) {
                segmentStartRealtimeMs = 0L
                return@launch
            }

            RecordingController.update {
                ActiveRecordingState(
                    status = RecordingStatus.RECORDING,
                    trackId = trackId,
                    activityType = activeActivityType,
                    startedAtMs = nowMs,
                    elapsedSec = activeElapsedSec,
                    distanceM = accumulatedDistM,
                    pointCount = pointCount,
                )
            }

            withContext(Dispatchers.Main) {
                if (!isStopping) {
                    acquireWakeLock()
                    updateNotification(paused = false)
                    registerBarometer()
                    requestUpdates()
                    startElapsedTimer()
                }
            }
        }
    }

    private fun computeResumedProgress(pts: List<TrackPointEntity>): Pair<Double, Long> {
        if (pts.size < 2) return 0.0 to 0L
        var distM = 0.0
        var elapsedMs = 0L
        for (i in 1 until pts.size) {
            val prev = pts[i - 1]
            val curr = pts[i]
            val dtMs = curr.timestampMs - prev.timestampMs
            if (curr.isPauseResumeBreak || dtMs <= 0L || dtMs > 30_000L) continue
            distM += GeoUtils.haversineDistanceKm(prev.lat, prev.lon, curr.lat, curr.lon) * 1000.0
            elapsedMs += dtMs
        }
        return distM to (elapsedMs / 1000L)
    }

    private suspend fun createNewTrack(
        activityType: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        category: String?,
        nowMs: Long,
    ): String {
        val id = UUID.randomUUID().toString()
        val timeLabel = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(nowMs))
        val prefix = if (activityType == "ski") "Ski" else "Hike"
        val title = if (!locationLabel.isNullOrBlank()) "$locationLabel · $timeLabel" else "$prefix · $timeLabel"
        val resolvedCat = RecordCategory.normalize(category, resortId)
        trackRepository.insertTrack(
            TrackEntity(
                id = id,
                title = title,
                activityType = activityType,
                source = "recorded",
                resortId = resortId,
                locationLabel = locationLabel,
                startedAtMs = nowMs,
                isFinished = false,
                category = resolvedCat,
                regionName = regionName,
            ),
        )
        return id
    }

    private fun pauseRecording() {
        if (isPaused || activeTrackId == null) return
        val elapsed = currentElapsedSec()
        isPaused = true
        baseElapsedSec = elapsed
        activeElapsedSec = elapsed
        segmentStartRealtimeMs = 0L
        nextPointIsBreak = true
        lastSavedLocation = null
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        sensorManager?.unregisterListener(this)
        latestPressureHpa = null
        releaseWakeLock()
        RecordingController.update {
            it.copy(
                status = RecordingStatus.PAUSED,
                elapsedSec = elapsed,
                currentSpeedKmh = 0.0,
            )
        }
        updateNotification(paused = true)
    }

    private fun resumeRecording() {
        if (!isPaused || activeTrackId == null) return
        isPaused = false
        segmentStartRealtimeMs = SystemClock.elapsedRealtime()
        acquireWakeLock()
        if (hasLocationPermission()) {
            registerBarometer()
            requestUpdates()
        }
        RecordingController.update { it.copy(status = RecordingStatus.RECORDING) }
        updateNotification(paused = false)
    }

    private fun stopAndFinalize() {
        isStopping = true
        isPaused = true
        segmentStartRealtimeMs = 0L
        baseElapsedSec = 0L
        timerJob?.cancel()
        releaseWakeLock()
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        sensorManager?.unregisterListener(this)

        // Serialized with dbMutex so createNewTrack / insertPoint suspend calls complete before finalization.
        serviceScope.launch {
            dbMutex.withLock {
                val finishedId = activeTrackId
                activeTrackId = null
                if (finishedId != null) {
                    val resorts = runCatching { packRepository.loadCatalog().resorts }.getOrDefault(emptyList())
                    trackRepository.autoResolveLocationIfMissing(finishedId, resorts, this@TrackRecordingService)
                    trackRepository.recomputeAndSaveStats(finishedId, markFinished = true)
                }
            }
            RecordingController.reset()
            withContext(Dispatchers.Main) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
            }
        }
    }

    private fun handleNewLocation(loc: Location) {
        val trackId = activeTrackId ?: return
        val prev = lastSavedLocation
        val stepM = if (prev != null && !nextPointIsBreak) {
            GeoUtils.haversineDistanceKm(prev.latitude, prev.longitude, loc.latitude, loc.longitude) * 1000.0
        } else {
            0.0
        }
        if (prev != null && !nextPointIsBreak && stepM < 0.8 && loc.speed < 0.4f) {
            // Still record every few seconds to keep idle/lift timeline intact
        }
        accumulatedDistM += stepM
        val speedKmh = if (loc.hasSpeed()) (loc.speed * 3.6).coerceIn(0.0, 180.0) else 0.0
        val ele = if (loc.hasAltitude()) loc.altitude else null
        val isBreak = nextPointIsBreak
        nextPointIsBreak = false
        lastSavedLocation = loc
        pointCount++

        val pt = TrackPointEntity(
            trackId = trackId,
            timestampMs = if (loc.time > 0L) loc.time else System.currentTimeMillis(),
            lat = loc.latitude,
            lon = loc.longitude,
            rawEleM = ele,
            pressureHpa = latestPressureHpa,
            speedMps = if (loc.hasSpeed()) loc.speed.toDouble() else null,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
            isPauseResumeBreak = isBreak,
        )

        serviceScope.launch {
            dbMutex.withLock {
                trackRepository.insertPoint(pt)
            }
        }

        val userLoc = UserLocation(
            lat = loc.latitude,
            lon = loc.longitude,
            ele = ele,
            heading = if (loc.hasBearing()) loc.bearing else null,
            accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
            timestampMs = pt.timestampMs,
        )

        RecordingController.update {
            it.copy(
                distanceM = accumulatedDistM,
                currentSpeedKmh = speedKmh,
                currentElevationM = ele ?: it.currentElevationM,
                pointCount = pointCount,
                lastLocation = userLoc,
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        val intervalMs = samplingIntervalSec * 1000L
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setWaitForAccurateLocation(false)
            .build()
        runCatching {
            fusedClient.requestLocationUpdates(req, locationCallback, Looper.getMainLooper())
        }
    }

    private fun registerBarometer() {
        val baro = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return
        sensorManager?.registerListener(this, baro, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun currentElapsedSec(): Long {
        val segStart = segmentStartRealtimeMs
        if (isPaused || segStart <= 0L) return baseElapsedSec
        val deltaSec = (SystemClock.elapsedRealtime() - segStart).coerceAtLeast(0L) / 1000L
        return baseElapsedSec + deltaSec
    }

    private fun acquireWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                val existing = wakeLock
                val lock = existing ?: run {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                    pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                        setReferenceCounted(false)
                        wakeLock = this
                    }
                }
                lock.acquire(WAKE_LOCK_TIMEOUT_MS)
                lastWakeLockRenewMs = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun releaseWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                }
            }
            wakeLock = null
            lastWakeLockRenewMs = 0L
        }
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = serviceScope.launch(Dispatchers.Default) {
            var lastNotifSec = -1L
            while (true) {
                delay(1000L)
                if (!isPaused && !isStopping && activeTrackId != null) {
                    val elapsed = currentElapsedSec()
                    activeElapsedSec = elapsed
                    RecordingController.update { it.copy(elapsedSec = elapsed) }
                    if (elapsed != lastNotifSec && elapsed % 3L == 0L) {
                        lastNotifSec = elapsed
                        updateNotification(paused = false)
                    }
                    val renewedAt = lastWakeLockRenewMs
                    if (renewedAt > 0L &&
                        SystemClock.elapsedRealtime() - renewedAt >= WAKE_LOCK_RENEW_INTERVAL_MS
                    ) {
                        acquireWakeLock()
                    }
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_PRESSURE) {
            latestPressureHpa = event.values.firstOrNull()?.toDouble()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "GPS Track Recording",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active ski / hike GPS recording notification"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(paused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(activeElapsedSec, accumulatedDistM, paused))
    }

    private fun buildNotification(elapsedSec: Long, distanceM: Double, paused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (paused) "Resume" else "Pause"
        val togglePending = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackRecordingService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this,
            2,
            Intent(this, TrackRecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val modeTitle = if (activeActivityType == "ski") "Ski Recording" else "Hike Recording"
        val statusText = if (paused) "Paused" else String.format(
            Locale.US,
            "%02d:%02d · %.2f km",
            elapsedSec / 60,
            elapsedSec % 60,
            distanceM / 1000.0,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.brand_logo)
            .setContentTitle(modeTitle)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, toggleLabel, togglePending)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    override fun onDestroy() {
        isStopping = true
        segmentStartRealtimeMs = 0L
        baseElapsedSec = 0L
        timerJob?.cancel()
        releaseWakeLock()
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        sensorManager?.unregisterListener(this)
        RecordingController.reset()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ski3d_track_recording"
        private const val NOTIF_ID = 3001
        private const val WAKE_LOCK_TAG = "app.skiresort3d:TrackRecordingWakeLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 12L * 60L * 60L * 1000L
        private const val WAKE_LOCK_RENEW_INTERVAL_MS = 6L * 60L * 60L * 1000L

        const val ACTION_START = "app.skiresort3d.action.START_RECORDING"
        const val ACTION_PAUSE = "app.skiresort3d.action.PAUSE_RECORDING"
        const val ACTION_RESUME = "app.skiresort3d.action.RESUME_RECORDING"
        const val ACTION_STOP = "app.skiresort3d.action.STOP_RECORDING"

        const val EXTRA_ACTIVITY_TYPE = "activity_type"
        const val EXTRA_RESORT_ID = "resort_id"
        const val EXTRA_REGION_NAME = "region_name"
        const val EXTRA_LOCATION_LABEL = "location_label"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_INTERVAL_SEC = "interval_sec"
        const val EXTRA_RESUME_TRACK_ID = "resume_track_id"

        fun sendAction(
            context: Context,
            action: String,
            activityType: String = "ski",
            resortId: String? = null,
            regionName: String? = null,
            locationLabel: String? = null,
            category: String? = null,
            intervalSec: Int = 1,
            resumeTrackId: String? = null,
        ) {
            if (action != ACTION_START && action != ACTION_STOP && RecordingController.state.value.status == RecordingStatus.IDLE) {
                return
            }
            if (action == ACTION_START) {
                val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                if (!hasFine && !hasCoarse) {
                    RecordingController.reset()
                    return
                }
            }
            val intent = Intent(context, TrackRecordingService::class.java).apply {
                this.action = action
                putExtra(EXTRA_ACTIVITY_TYPE, activityType)
                putExtra(EXTRA_RESORT_ID, resortId)
                putExtra(EXTRA_REGION_NAME, regionName)
                putExtra(EXTRA_LOCATION_LABEL, locationLabel)
                putExtra(EXTRA_CATEGORY, category)
                putExtra(EXTRA_INTERVAL_SEC, intervalSec)
                putExtra(EXTRA_RESUME_TRACK_ID, resumeTrackId)
            }
            runCatching {
                if (action == ACTION_START) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                if (action == ACTION_STOP) {
                    runCatching { context.stopService(Intent(context, TrackRecordingService::class.java)) }
                    RecordingController.reset()
                }
            }
        }
    }
}
