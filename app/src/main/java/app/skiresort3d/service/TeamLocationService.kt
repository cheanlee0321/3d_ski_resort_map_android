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
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.skiresort3d.MainActivity
import app.skiresort3d.R
import app.skiresort3d.data.safety.WatchLastLocation
import app.skiresort3d.data.safety.WatchSessionRepository
import app.skiresort3d.data.team.LiveMemberLocation
import app.skiresort3d.ui.safety.readDeviceBatteryPct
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class TeamSharingState(
    val isSharing: Boolean = false,
    val teamId: String? = null,
    val intervalSec: Int = TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC,
    val autoStopMinutes: Int = 0, // 0 = manual
    val startedAtMs: Long = 0L,
)

/**
 * In-process bridge letting [TeamLocationService] publish live GPS coordinates
 * to whichever [app.skiresort3d.data.team.TeamBackend] is currently active.
 */
object TeamLocationBridge {
    private val _state = MutableStateFlow(TeamSharingState())
    val state: StateFlow<TeamSharingState> = _state.asStateFlow()

    @Volatile
    var onPublish: (suspend (String?, LiveMemberLocation) -> Unit)? = null

    @Volatile
    var onClear: (suspend (String?) -> Unit)? = null

    @Volatile
    var identityProvider: (() -> Triple<String, String, String>?)? = null

    @Volatile
    var startPending: Boolean = false

    @Volatile
    var pendingTeamId: String? = null

    fun setState(next: TeamSharingState) {
        _state.value = next
    }
}

/**
 * Dedicated foreground service (Spec §0 & §6) active ONLY while the user enables
 * live location sharing with their team. Immediately clears their RTDB node on stop.
 */
class TeamLocationService : Service() {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val publishDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val serviceScope = CoroutineScope(SupervisorJob() + publishDispatcher)
    private val publishMutex = Mutex()
    private lateinit var fusedClient: FusedLocationProviderClient
    private val wakeLockGuard = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoStopJob: Job? = null
    private var publishJob: Job? = null
    private var watchPublishJob: Job? = null
    private var intervalSec: Int = TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC
    private var autoStopMinutes: Int = 0
    private var teamId: String? = null
    private var teamName: String = "Team"
    private var lastPublishedTeamId: String? = null
    private var lastPublishedLat: Double? = null
    private var lastPublishedLon: Double? = null
    private var lastPublishedAtMs: Long = 0L
    @Volatile private var isStopping: Boolean = false
    @Volatile private var clearedOnStop: Boolean = false
    @Volatile private var sessionGeneration: Long = 0L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (isStopping) return
            val loc = result.lastLocation ?: return
            val nowMs = System.currentTimeMillis()
            val watchRepo = WatchSessionRepository.getInstance(applicationContext)
            if (watchRepo.activeSession.value?.isActive == true) {
                val watchLoc = WatchLastLocation(
                    lat = loc.latitude,
                    lon = loc.longitude,
                    ele = if (loc.hasAltitude()) loc.altitude else null,
                    speedMps = if (loc.hasSpeed()) loc.speed else null,
                    headingDeg = if (loc.hasBearing()) loc.bearing else null,
                    batteryPct = readDeviceBatteryPct(applicationContext),
                    updatedAtMs = nowMs,
                )
                watchPublishJob?.cancel()
                watchPublishJob = serviceScope.launch(Dispatchers.IO) {
                    watchRepo.updateLocation(watchLoc)
                }
            }
            val id = TeamLocationBridge.identityProvider?.invoke() ?: return
            val activeTeamId = teamId?.takeIf { it.isNotBlank() } ?: return
            val gen = sessionGeneration
            val memberLoc = LiveMemberLocation(
                uid = id.first,
                displayName = id.second,
                colorHex = id.third,
                lat = loc.latitude,
                lon = loc.longitude,
                ele = if (loc.hasAltitude()) loc.altitude else null,
                headingDeg = if (loc.hasBearing()) loc.bearing else null,
                speedMps = if (loc.hasSpeed()) loc.speed else null,
                updatedAtMs = nowMs,
            )
            publishJob?.cancel()
            publishJob = serviceScope.launch {
                publishMutex.withLock {
                    if (isStopping || sessionGeneration != gen) return@withLock
                    publishIfEligibleLocked(activeTeamId, memberLoc)
                }
            }
        }
    }

    private suspend fun publishIfEligibleLocked(activeTeamId: String, memberLoc: LiveMemberLocation) {
        val sameTeam = lastPublishedTeamId == activeTeamId
        val shouldSend = TeamLocationPublishPolicy.shouldPublish(
            lastPublishedLat = if (sameTeam) lastPublishedLat else null,
            lastPublishedLon = if (sameTeam) lastPublishedLon else null,
            lastPublishedAtMs = if (sameTeam) lastPublishedAtMs else 0L,
            nextLat = memberLoc.lat,
            nextLon = memberLoc.lon,
            nowMs = memberLoc.updatedAtMs,
        )
        if (!shouldSend) return
        val completed = withTimeoutOrNull(4_000L) {
            TeamLocationBridge.onPublish?.invoke(activeTeamId, memberLoc)
        } != null
        if (completed) {
            lastPublishedTeamId = activeTeamId
            lastPublishedLat = memberLoc.lat
            lastPublishedLon = memberLoc.lon
            lastPublishedAtMs = memberLoc.updatedAtMs
        }
    }

    private fun resetLastPublishedLocked() {
        lastPublishedTeamId = null
        lastPublishedLat = null
        lastPublishedLon = null
        lastPublishedAtMs = 0L
    }

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val prevTeamId = teamId
                intervalSec = TeamLocationPublishPolicy.sanitizeIntervalSec(
                    intent.getIntExtra(EXTRA_INTERVAL_SEC, TeamLocationPublishPolicy.DEFAULT_INTERVAL_SEC),
                )
                autoStopMinutes = intent.getIntExtra(EXTRA_AUTO_STOP_MIN, 0).coerceAtLeast(0)
                teamId = intent.getStringExtra(EXTRA_TEAM_ID)
                teamName = intent.getStringExtra(EXTRA_TEAM_NAME) ?: "Team"
                if (!prevTeamId.isNullOrBlank() && prevTeamId != teamId) {
                    serviceScope.launch {
                        publishMutex.withLock {
                            resetLastPublishedLocked()
                            runCatching { TeamLocationBridge.onClear?.invoke(prevTeamId) }
                        }
                    }
                }
                startSharing()
            }
            ACTION_STOP -> stopSharingAndSelf()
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

    @SuppressLint("MissingPermission")
    private fun startSharing() {
        TeamLocationBridge.startPending = false
        TeamLocationBridge.pendingTeamId = null
        if (!hasLocationPermission()) {
            TeamLocationBridge.setState(TeamSharingState(isSharing = false))
            stopSelf()
            return
        }
        val gen = ++sessionGeneration
        isStopping = false
        clearedOnStop = false
        val notif = buildNotification()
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
            TeamLocationBridge.setState(TeamSharingState(isSharing = false))
            stopSelf()
            return
        }
        acquireWakeLock()
        TeamLocationBridge.setState(
            TeamSharingState(
                isSharing = true,
                teamId = teamId,
                intervalSec = intervalSec,
                autoStopMinutes = autoStopMinutes,
                startedAtMs = System.currentTimeMillis(),
            ),
        )
        val intervalMs = intervalSec * 1000L
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis((intervalMs / 2L).coerceAtLeast(500L))
            .build()
        runCatching {
            fusedClient.removeLocationUpdates(locationCallback)
            fusedClient.requestLocationUpdates(req, locationCallback, Looper.getMainLooper())
            // Seed immediately from lastLocation for snappy emulator/device feedback
            val activeTeamId = teamId?.takeIf { it.isNotBlank() }
            if (activeTeamId != null) {
                fusedClient.lastLocation.addOnSuccessListener { loc ->
                    if (isStopping || sessionGeneration != gen || loc == null) return@addOnSuccessListener
                    val id = TeamLocationBridge.identityProvider?.invoke() ?: return@addOnSuccessListener
                    serviceScope.launch {
                        publishMutex.withLock {
                            if (isStopping || sessionGeneration != gen) return@withLock
                            publishIfEligibleLocked(
                                activeTeamId,
                                LiveMemberLocation(
                                    uid = id.first,
                                    displayName = id.second,
                                    colorHex = id.third,
                                    lat = loc.latitude,
                                    lon = loc.longitude,
                                    ele = if (loc.hasAltitude()) loc.altitude else null,
                                    headingDeg = if (loc.hasBearing()) loc.bearing else null,
                                    speedMps = if (loc.hasSpeed()) loc.speed else null,
                                    updatedAtMs = System.currentTimeMillis(),
                                ),
                            )
                        }
                    }
                }
            }
        }
        autoStopJob?.cancel()
        if (autoStopMinutes > 0) {
            autoStopJob = serviceScope.launch(Dispatchers.Default) {
                delay(autoStopMinutes * 60_000L)
                withContext(Dispatchers.Main) {
                    if (sessionGeneration == gen) {
                        stopSharingAndSelf()
                    }
                }
            }
        }
    }

    private fun stopSharingAndSelf() {
        TeamLocationBridge.startPending = false
        TeamLocationBridge.pendingTeamId = null
        val stopGen = sessionGeneration
        val clearedTeamId = teamId
        isStopping = true
        autoStopJob?.cancel()
        publishJob?.cancel()
        watchPublishJob?.cancel()
        releaseWakeLock()
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        TeamLocationBridge.setState(TeamSharingState(isSharing = false))
        serviceScope.launch {
            withTimeoutOrNull(2_000L) {
                publishMutex.withLock {
                    if (isStopping && sessionGeneration == stopGen) {
                        clearedOnStop = true
                        resetLastPublishedLocked()
                        if (!clearedTeamId.isNullOrBlank()) {
                            runCatching { TeamLocationBridge.onClear?.invoke(clearedTeamId) }
                        }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                if (isStopping && sessionGeneration == stopGen) {
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    stopSelf()
                }
            }
        }
    }

    private fun acquireWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                val lock = wakeLock ?: run {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                    pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                        setReferenceCounted(false)
                        wakeLock = this
                    }
                }
                lock.acquire(WAKE_LOCK_TIMEOUT_MS)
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
        }
    }

    override fun onDestroy() {
        TeamLocationBridge.startPending = false
        TeamLocationBridge.pendingTeamId = null
        isStopping = true
        autoStopJob?.cancel()
        releaseWakeLock()
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        TeamLocationBridge.setState(TeamSharingState(isSharing = false))
        if (!clearedOnStop) {
            clearedOnStop = true
            val clearedTeamId = teamId
            val clearAction = TeamLocationBridge.onClear
            if (!clearedTeamId.isNullOrBlank() && clearAction != null) {
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    runCatching { clearAction.invoke(clearedTeamId) }
                }
            }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Team Location Sharing",
            NotificationManager.IMPORTANCE_LOW,
        )
        mgr.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TeamLocationService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val suffix = when {
            autoStopMinutes <= 0 -> ""
            autoStopMinutes < 60 -> " · Auto-off ${autoStopMinutes}m"
            autoStopMinutes % 60 == 0 -> " · Auto-off ${autoStopMinutes / 60}h"
            else -> " · Auto-off ${autoStopMinutes / 60}h${autoStopMinutes % 60}m"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Sharing location with $teamName")
            .setContentText("Every ${intervalSec}s$suffix")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "team_location_sharing"
        private const val NOTIF_ID = 5001
        private const val WAKE_LOCK_TAG = "app.skiresort3d:TeamLocationWakeLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 12L * 60L * 60L * 1000L
        private const val ACTION_START = "app.skiresort3d.TEAM_LOC_START"
        private const val ACTION_STOP = "app.skiresort3d.TEAM_LOC_STOP"
        private const val EXTRA_INTERVAL_SEC = "interval_sec"
        private const val EXTRA_AUTO_STOP_MIN = "auto_stop_min"
        private const val EXTRA_TEAM_ID = "team_id"
        private const val EXTRA_TEAM_NAME = "team_name"

        fun start(
            context: Context,
            teamName: String,
            intervalSec: Int,
            autoStopMinutes: Int,
            teamId: String? = null,
        ) {
            val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (!hasFine && !hasCoarse) {
                TeamLocationBridge.setState(TeamSharingState(isSharing = false))
                return
            }
            val intent = Intent(context, TeamLocationService::class.java).apply {
                action = ACTION_START
                if (!teamId.isNullOrBlank()) {
                    putExtra(EXTRA_TEAM_ID, teamId)
                }
                putExtra(EXTRA_TEAM_NAME, teamName)
                putExtra(EXTRA_INTERVAL_SEC, intervalSec)
                putExtra(EXTRA_AUTO_STOP_MIN, autoStopMinutes)
            }
            TeamLocationBridge.startPending = true
            TeamLocationBridge.pendingTeamId = teamId?.takeIf { it.isNotBlank() }
            runCatching {
                context.startForegroundService(intent)
            }.onFailure {
                TeamLocationBridge.startPending = false
                TeamLocationBridge.pendingTeamId = null
            }
        }

        fun stop(context: Context) {
            if (!TeamLocationBridge.state.value.isSharing && !TeamLocationBridge.startPending) return
            TeamLocationBridge.startPending = false
            TeamLocationBridge.pendingTeamId = null
            val intent = Intent(context, TeamLocationService::class.java).apply { action = ACTION_STOP }
            runCatching {
                context.startService(intent)
            }.onFailure {
                runCatching { context.stopService(Intent(context, TeamLocationService::class.java)) }
            }
        }
    }
}
