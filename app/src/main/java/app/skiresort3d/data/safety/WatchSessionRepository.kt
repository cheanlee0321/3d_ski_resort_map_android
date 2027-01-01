package app.skiresort3d.data.safety

import android.content.Context
import app.skiresort3d.service.WatchReminderScheduler
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Persists and publishes live Watch Session state for family/companions to view
 * in the Web 3D Ski Resort Viewer without installing the app.
 *
 * CRITICAL: Intentionally does NOT call `onDisconnect().removeValue()` so that
 * when signal drops in trees / backcountry, `lastLocation` remains visible on the web.
 */
class WatchSessionRepository(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val sessionMutex = Mutex()
    private val _activeSession = MutableStateFlow<WatchSession?>(loadSavedSession())
    val activeSession: StateFlow<WatchSession?> = _activeSession.asStateFlow()

    @Volatile private var lastPublishedAtMs: Long = 0L
    @Volatile private var lastPublishedLat: Double? = null
    @Volatile private var lastPublishedLon: Double? = null
    @Volatile private var pendingOfflineLocation: WatchLastLocation? = null
    private val publishInFlight = AtomicBoolean(false)

    val isFirebaseAvailable: Boolean
        get() = runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)

    private fun loadSavedSession(): WatchSession? {
        val raw = prefs.getString(KEY_ACTIVE_SESSION, null) ?: return null
        return runCatching { json.decodeFromString<WatchSession>(raw) }.getOrNull()
            ?.takeIf { it.isActive }
    }

    private fun persistSession(session: WatchSession?) {
        _activeSession.value = session
        prefs.edit().apply {
            if (session == null) remove(KEY_ACTIVE_SESSION)
            else putString(KEY_ACTIVE_SESSION, json.encodeToString(session))
        }.apply()
    }

    private suspend fun ensureAuthUid(): String {
        if (!isFirebaseAvailable) return "demo_local_uid"
        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { return it.uid }
        val anon = auth.signInAnonymously().await()
        return anon.user?.uid ?: error("Anonymous sign-in failed")
    }

    private fun toRtdbMap(session: WatchSession): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>(
            "ownerUid" to session.ownerUid,
            "skierName" to session.skierName,
            "resortId" to session.resortId,
            "resortName" to session.resortName,
            "status" to session.status,
            "startedAtMs" to session.startedAtMs,
            "expectedReturnAtMs" to session.expectedReturnAtMs,
            "bufferMinutes" to session.bufferMinutes,
            "note" to session.note,
            "patrolPhone" to session.patrolPhone,
            "endedAtMs" to session.endedAtMs,
        )
        session.lastLocation?.let { loc ->
            map["lastLocation"] = toLocationMap(loc)
        }
        return map
    }

    private fun toLocationMap(loc: WatchLastLocation): Map<String, Any?> = mapOf(
        "lat" to loc.lat,
        "lon" to loc.lon,
        "ele" to loc.ele,
        "speedMps" to loc.speedMps,
        "headingDeg" to loc.headingDeg,
        "batteryPct" to loc.batteryPct,
        "updatedAtMs" to loc.updatedAtMs,
    )

    suspend fun startSession(
        skierName: String,
        resortId: String?,
        resortName: String,
        expectedReturnAtMs: Long,
        bufferMinutes: Int,
        note: String,
        initialLocation: WatchLastLocation? = null,
    ): Result<WatchSession> = withContext(Dispatchers.IO) {
        try {
            val uid = ensureAuthUid()
            val token = WatchSessionUtils.generateToken()
            val now = System.currentTimeMillis()
            val emergency = ResortEmergencyDirectory.lookup(resortId)
            val session = WatchSession(
                token = token,
                ownerUid = uid,
                skierName = skierName.trim().ifBlank { "Skier" },
                resortId = resortId?.takeIf { it.isNotBlank() },
                resortName = resortName.trim(),
                status = WatchSession.STATUS_ACTIVE,
                startedAtMs = now,
                expectedReturnAtMs = expectedReturnAtMs,
                bufferMinutes = bufferMinutes.coerceIn(5, 180),
                note = note.trim().take(280),
                patrolPhone = emergency.patrolPhone,
                lastLocation = initialLocation,
            )
            if (isFirebaseAvailable) {
                // Intentionally NO onDisconnect().removeValue() — lastLocation must survive signal loss.
                FirebaseDatabase.getInstance()
                    .getReference(RTDB_ROOT)
                    .child(token)
                    .setValue(toRtdbMap(session))
                    .await()
            }
            sessionMutex.withLock {
                lastPublishedAtMs = if (initialLocation != null) initialLocation.updatedAtMs else 0L
                lastPublishedLat = initialLocation?.lat
                lastPublishedLon = initialLocation?.lon
                pendingOfflineLocation = null
                persistSession(session)
            }
            WatchReminderScheduler.schedule(appContext, session)
            Result.success(session)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateLocation(
        location: WatchLastLocation,
        force: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        val currentToken = sessionMutex.withLock {
            val current = _activeSession.value ?: return@withContext false
            if (!current.isActive) return@withContext false

            val elapsedMs = location.updatedAtMs - lastPublishedAtMs
            val movedEnough = lastPublishedLat == null || lastPublishedLon == null ||
                abs(location.lat - lastPublishedLat!!) > 0.00012 ||
                abs(location.lon - lastPublishedLon!!) > 0.00012
            if (!force && pendingOfflineLocation == null && elapsedMs < MIN_PUBLISH_INTERVAL_MS && !movedEnough) {
                return@withContext false
            }

            persistSession(current.copy(lastLocation = location))
            current.token
        }

        if (!isFirebaseAvailable) {
            sessionMutex.withLock {
                if (_activeSession.value?.token == currentToken && _activeSession.value?.isActive == true) {
                    lastPublishedAtMs = location.updatedAtMs
                    lastPublishedLat = location.lat
                    lastPublishedLon = location.lon
                    pendingOfflineLocation = null
                }
            }
            return@withContext true
        }

        if (!publishInFlight.compareAndSet(false, true)) {
            sessionMutex.withLock {
                if (_activeSession.value?.token == currentToken && _activeSession.value?.isActive == true) {
                    pendingOfflineLocation = location
                }
            }
            return@withContext false
        }
        return@withContext try {
            val payload = sessionMutex.withLock {
                pendingOfflineLocation?.takeIf { it.updatedAtMs > location.updatedAtMs } ?: location
            }
            withTimeout(5_000L) {
                FirebaseDatabase.getInstance()
                    .getReference(RTDB_ROOT)
                    .child(currentToken)
                    .child("lastLocation")
                    .setValue(toLocationMap(payload))
                    .await()
            }
            sessionMutex.withLock {
                if (_activeSession.value?.token == currentToken && _activeSession.value?.isActive == true) {
                    lastPublishedAtMs = payload.updatedAtMs
                    lastPublishedLat = payload.lat
                    lastPublishedLon = payload.lon
                    pendingOfflineLocation = null
                }
            }
            true
        } catch (_: TimeoutCancellationException) {
            sessionMutex.withLock {
                if (_activeSession.value?.token == currentToken && _activeSession.value?.isActive == true) {
                    pendingOfflineLocation = location
                }
            }
            false
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Cache latest fix while offline so it flushes immediately when connectivity resumes.
            sessionMutex.withLock {
                if (_activeSession.value?.token == currentToken && _activeSession.value?.isActive == true) {
                    pendingOfflineLocation = location
                }
            }
            false
        } finally {
            publishInFlight.set(false)
        }
    }

    fun getPendingOfflineLocation(): WatchLastLocation? = pendingOfflineLocation

    suspend fun extendExpectedReturn(addMinutes: Int): Result<WatchSession> = withContext(Dispatchers.IO) {
        val current = _activeSession.value
            ?: return@withContext Result.failure(IllegalStateException("No active watch session"))
        if (!current.isActive) {
            return@withContext Result.failure(IllegalStateException("Watch session is not active"))
        }
        val now = System.currentTimeMillis()
        val nextExpectedMs = WatchSessionUtils.computeExtendedReturnMs(
            currentExpectedMs = current.expectedReturnAtMs,
            nowMs = now,
            addMinutes = addMinutes,
        )
        val updated = current.copy(expectedReturnAtMs = nextExpectedMs)
        return@withContext try {
            if (isFirebaseAvailable) {
                withTimeoutOrNull(5_000L) {
                    FirebaseDatabase.getInstance()
                        .getReference(RTDB_ROOT)
                        .child(current.token)
                        .updateChildren(mapOf("expectedReturnAtMs" to nextExpectedMs))
                        .await()
                }
            }
            val persisted = sessionMutex.withLock {
                val latest = _activeSession.value
                if (latest != null && latest.token == current.token && latest.isActive) {
                    val merged = latest.copy(expectedReturnAtMs = nextExpectedMs)
                    persistSession(merged)
                    merged
                } else {
                    updated
                }
            }
            WatchReminderScheduler.schedule(appContext, persisted, now)
            Result.success(persisted)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markSos(): Result<WatchSession> = updateStatus(WatchSession.STATUS_SOS, endedAtMs = null)

    suspend fun markSafeReturned(): Result<WatchSession> {
        val res = updateStatus(WatchSession.STATUS_SAFE_RETURNED, endedAtMs = System.currentTimeMillis())
        if (res.isSuccess) {
            sessionMutex.withLock {
                pendingOfflineLocation = null
                persistSession(null)
            }
            WatchReminderScheduler.cancel(appContext)
        }
        return res
    }

    suspend fun stopAndDeleteSession(): Result<Unit> = withContext(Dispatchers.IO) {
        val current = _activeSession.value ?: return@withContext Result.success(Unit)
        return@withContext try {
            if (isFirebaseAvailable) {
                withTimeoutOrNull(5_000L) {
                    FirebaseDatabase.getInstance()
                        .getReference(RTDB_ROOT)
                        .child(current.token)
                        .removeValue()
                        .await()
                }
            }
            sessionMutex.withLock {
                pendingOfflineLocation = null
                persistSession(null)
            }
            WatchReminderScheduler.cancel(appContext)
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            sessionMutex.withLock {
                pendingOfflineLocation = null
                persistSession(null)
            }
            WatchReminderScheduler.cancel(appContext)
            Result.failure(e)
        }
    }

    private suspend fun updateStatus(newStatus: String, endedAtMs: Long?): Result<WatchSession> =
        withContext(Dispatchers.IO) {
            val current = _activeSession.value ?: return@withContext Result.failure(IllegalStateException("No active watch session"))
            val updated = current.copy(status = newStatus, endedAtMs = endedAtMs)
            return@withContext try {
                if (isFirebaseAvailable) {
                    val patch = mutableMapOf<String, Any?>(
                        "status" to newStatus,
                    )
                    if (endedAtMs != null) patch["endedAtMs"] = endedAtMs
                    withTimeoutOrNull(5_000L) {
                        FirebaseDatabase.getInstance()
                            .getReference(RTDB_ROOT)
                            .child(current.token)
                            .updateChildren(patch)
                            .await()
                    }
                }
                val result = sessionMutex.withLock {
                    val latest = _activeSession.value
                    if (updated.isActive && latest != null && latest.token == current.token && latest.isActive) {
                        val merged = latest.copy(status = newStatus, endedAtMs = endedAtMs)
                        persistSession(merged)
                        merged
                    } else {
                        updated
                    }
                }
                Result.success(result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun buildShareUrl(session: WatchSession = _activeSession.value ?: error("No active session")): String {
        return WatchSessionUtils.buildWatchShareUrl(
            baseUrl = DEFAULT_WATCH_WEB_BASE_URL,
            resortId = session.resortId,
            token = session.token,
        )
    }

    companion object {
        const val RTDB_ROOT = "watchSessions"
        const val MIN_PUBLISH_INTERVAL_MS = 15_000L
        private const val PREFS_NAME = "ski_resort_watch_session"
        private const val KEY_ACTIVE_SESSION = "active_watch_session_json"

        @Volatile private var instance: WatchSessionRepository? = null

        fun getInstance(context: Context): WatchSessionRepository {
            return instance ?: synchronized(this) {
                instance ?: WatchSessionRepository(context).also { instance = it }
            }
        }
    }
}
