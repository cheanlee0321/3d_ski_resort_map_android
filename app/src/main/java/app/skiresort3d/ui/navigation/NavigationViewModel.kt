package app.skiresort3d.ui.navigation

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Looper
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.SkiResortDatabase
import app.skiresort3d.data.geo.RecordLocationResolver
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.io.GpxBatchZipExporter
import app.skiresort3d.data.io.RouteGpxSerializer
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.navigation.NavigationEngine
import app.skiresort3d.data.navigation.NavigationState
import app.skiresort3d.data.repository.LocationRepository
import app.skiresort3d.data.repository.PackRepository
import app.skiresort3d.data.repository.RouteRepository
import app.skiresort3d.service.RecordingController
import app.skiresort3d.service.RecordingStatus
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

sealed interface RoutesToastEvent {
    data class Saved(val title: String) : RoutesToastEvent
    data object ExportFailed : RoutesToastEvent
    data object ImportFailed : RoutesToastEvent
    data object NoRouteToSave : RoutesToastEvent
    data object OutOfResortBounds : RoutesToastEvent
    data class BatchUpdated(val count: Int) : RoutesToastEvent
    data class BatchDeleted(val count: Int) : RoutesToastEvent
    data class ZipExported(val count: Int) : RoutesToastEvent
    data class AutoClassified(val count: Int) : RoutesToastEvent
}

data class SkiPlanDraftState(
    val isOpen: Boolean = false,
    val isCollapsed: Boolean = false,
    val interactionMode: String = "browse", // "browse" | "tap" | "draw"
    val drawMode: Boolean = false,
    val resortId: String? = null,
    val resortName: String = "",
    val title: String = "",
    val waypoints: List<RouteWaypoint> = emptyList(),
)

class NavigationViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {
    private val appContext = application.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val packRepo = PackRepository(appContext)
    private val demSampler = app.skiresort3d.data.geo.DemElevationSampler(packRepo)
    private val locationRepo = LocationRepository(appContext)
    private val routeRepo = RouteRepository(SkiResortDatabase.getInstance(appContext).routeDao())
    private val fusedClient: FusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(appContext)
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    val routes: StateFlow<List<RouteEntity>> = routeRepo.observeAllRoutes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _navigationState = MutableStateFlow(NavigationState())
    val navigationState: StateFlow<NavigationState> = _navigationState.asStateFlow()

    private val _skiPlanDraft = MutableStateFlow(SkiPlanDraftState())
    val skiPlanDraft: StateFlow<SkiPlanDraftState> = _skiPlanDraft.asStateFlow()

    private val _toastEvent = MutableStateFlow<RoutesToastEvent?>(null)
    val toastEvent: StateFlow<RoutesToastEvent?> = _toastEvent.asStateFlow()

    @Volatile
    private var currentHeadingDeg: Float? = null
    @Volatile
    private var lastUserLocation: UserLocation? = null
    private var lastCompassUiUpdateMs: Long = 0L
    private var lastEmittedCompassHeadingDeg: Float? = null
    private var currentOffRouteThresholdM: Double = 50.0
    private var locationUpdatesActive: Boolean = false

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private val navLocationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val userLoc = UserLocation(
                lat = loc.latitude,
                lon = loc.longitude,
                ele = if (loc.hasAltitude()) loc.altitude else null,
                heading = if (loc.hasBearing()) loc.bearing else null,
                accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
                timestampMs = loc.time,
            )
            onLocationUpdate(userLoc)
        }
    }

    fun consumeToast() {
        _toastEvent.value = null
    }

    fun setOffRouteThresholdM(meters: Int) {
        currentOffRouteThresholdM = meters.toDouble()
    }

    // --- Ski Plan Draft Management (Spec §10) ---
    fun openSkiPlan(resortId: String, resortName: String) {
        _skiPlanDraft.value = SkiPlanDraftState(
            isOpen = true,
            isCollapsed = false,
            interactionMode = "browse",
            drawMode = false,
            resortId = resortId,
            resortName = resortName,
            title = "$resortName Plan",
            waypoints = emptyList(),
        )
    }

    fun closeSkiPlan() {
        _skiPlanDraft.value = SkiPlanDraftState()
    }

    fun setPlanCollapsed(collapsed: Boolean) {
        _skiPlanDraft.update { it.copy(isCollapsed = collapsed) }
    }

    fun setInteractionMode(mode: String) {
        val safe = if (mode == "tap" || mode == "draw") mode else "browse"
        _skiPlanDraft.update { it.copy(interactionMode = safe, drawMode = safe == "draw") }
    }

    fun setDrawMode(enabled: Boolean) {
        setInteractionMode(if (enabled) "draw" else "browse")
    }

    fun reverseDraftWaypoints(): String {
        val next = _skiPlanDraft.value.waypoints.reversed()
        _skiPlanDraft.update { it.copy(waypoints = next) }
        return routeRepo.encodeWaypoints(next)
    }

    fun loadSavedRouteIntoDraft(route: RouteEntity): String {
        val wps = routeRepo.decodeWaypoints(route)
        _skiPlanDraft.value = SkiPlanDraftState(
            isOpen = true,
            isCollapsed = false,
            interactionMode = "browse",
            drawMode = false,
            resortId = route.resortId ?: _skiPlanDraft.value.resortId,
            resortName = route.locationLabel ?: _skiPlanDraft.value.resortName,
            title = route.title,
            waypoints = wps,
        )
        return routeRepo.encodeWaypoints(wps)
    }

    fun importAutoRouteIntoDraft(resortId: String, resortName: String, title: String, rawJson: String): String? {
        val parsed = runCatching { json.decodeFromString<List<RouteWaypoint>>(rawJson) }.getOrNull() ?: return null
        if (parsed.size < 2) return null
        _skiPlanDraft.value = SkiPlanDraftState(
            isOpen = true,
            isCollapsed = false,
            interactionMode = "browse",
            drawMode = false,
            resortId = resortId,
            resortName = resortName,
            title = title.ifBlank { "$resortName Plan" },
            waypoints = parsed,
        )
        return routeRepo.encodeWaypoints(parsed)
    }

    fun importGpxIntoDraft(context: Context, uri: Uri, onLoaded: (String) -> Unit) {
        val expectedResortId = _skiPlanDraft.value.resortId
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = queryDisplayName(uri)?.substringBeforeLast('.') ?: "Imported Route"
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching null
                    val parsed = RouteGpxSerializer.parseGpxRoute(bytes)
                    if (parsed.waypoints.isEmpty()) return@runCatching null
                    (parsed.title ?: name) to parsed.waypoints
                }.getOrNull()
            }
            if (!_skiPlanDraft.value.isOpen || _skiPlanDraft.value.resortId != expectedResortId) {
                return@launch
            }
            if (result != null) {
                val (importedTitle, wps) = result
                val draftResortId = _skiPlanDraft.value.resortId
                val inBounds = withContext(Dispatchers.IO) {
                    isWaypointsWithinResort(draftResortId, wps)
                }
                if (!_skiPlanDraft.value.isOpen || _skiPlanDraft.value.resortId != expectedResortId) {
                    return@launch
                }
                if (!inBounds) {
                    _toastEvent.value = RoutesToastEvent.OutOfResortBounds
                    return@launch
                }
                _skiPlanDraft.update { st ->
                    st.copy(
                        isOpen = true,
                        isCollapsed = false,
                        interactionMode = "browse",
                        drawMode = false,
                        title = importedTitle,
                        waypoints = wps,
                    )
                }
                val encoded = routeRepo.encodeWaypoints(wps)
                onLoaded(encoded)
                _toastEvent.value = RoutesToastEvent.Saved(importedTitle)
            } else {
                _toastEvent.value = RoutesToastEvent.ImportFailed
            }
        }
    }

    fun updateDraftTitle(title: String) {
        _skiPlanDraft.update { it.copy(title = title) }
    }

    fun onWebWaypointsChanged(rawJson: String) {
        val parsed = runCatching { json.decodeFromString<List<RouteWaypoint>>(rawJson) }.getOrNull() ?: return
        _skiPlanDraft.update { it.copy(waypoints = parsed) }
    }

    fun updateWaypointMeta(index: Int, name: String, note: String) {
        _skiPlanDraft.update { st ->
            if (index !in st.waypoints.indices) st
            else {
                val next = st.waypoints.toMutableList()
                next[index] = next[index].copy(name = name, note = note)
                st.copy(waypoints = next)
            }
        }
    }

    fun deleteDraftWaypoint(index: Int) {
        _skiPlanDraft.update { st ->
            if (index !in st.waypoints.indices) st
            else {
                val next = st.waypoints.toMutableList()
                next.removeAt(index)
                st.copy(waypoints = next)
            }
        }
    }

    fun encodeDraftWaypointsJson(): String = routeRepo.encodeWaypoints(_skiPlanDraft.value.waypoints)

    fun saveCurrentSkiPlan(startNavAfter: Boolean = false, onSavedRoute: ((RouteEntity) -> Unit)? = null) {
        val draft = _skiPlanDraft.value
        if (draft.waypoints.size < 2) return
        viewModelScope.launch {
            if (startNavAfter) {
                val inBounds = withContext(Dispatchers.IO) {
                    isWaypointsWithinResort(draft.resortId, draft.waypoints)
                }
                if (!inBounds) {
                    _toastEvent.value = RoutesToastEvent.OutOfResortBounds
                    return@launch
                }
            }
            val regionName = withContext(Dispatchers.IO) {
                val resorts = runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())
                draft.resortId?.let { id -> resorts.firstOrNull { it.id == id }?.regionName }
            }
            val saved = routeRepo.saveRoute(
                title = draft.title.ifBlank { "${draft.resortName} Plan" },
                activityType = "ski",
                resortId = draft.resortId,
                locationLabel = draft.resortName,
                waypoints = draft.waypoints,
                category = RecordCategory.RESORT_3D,
                regionName = regionName,
            )
            _toastEvent.value = RoutesToastEvent.Saved(saved.title)
            if (startNavAfter) {
                startNavigation(saved, skipBoundsCheck = true)
                closeSkiPlan()
            }
            onSavedRoute?.invoke(saved)
        }
    }

    fun shareDraftAsGpx(context: Context) {
        val draft = _skiPlanDraft.value
        if (draft.waypoints.isEmpty()) return
        val temp = RouteEntity(
            id = "draft",
            title = draft.title.ifBlank { "${draft.resortName} Plan" },
            activityType = "ski",
            resortId = draft.resortId,
            locationLabel = draft.resortName,
            waypointsJson = routeRepo.encodeWaypoints(draft.waypoints),
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            category = RecordCategory.RESORT_3D,
        )
        if (!RouteGpxSerializer.exportAndShare(context, temp, draft.waypoints)) {
            _toastEvent.value = RoutesToastEvent.ExportFailed
        }
    }

    // --- Saved Route CRUD & Explore Bridge Import ---
    fun saveExportedExploreRouteJson(rawJson: String?) {
        if (rawJson.isNullOrBlank() || rawJson == "null") {
            _toastEvent.value = RoutesToastEvent.NoRouteToSave
            return
        }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val parsed = parseExportedExploreRouteJson(rawJson) ?: return@withContext null
                val resorts = runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())
                val resolved = RecordLocationResolver.resolveWithGeocoder(
                    context = appContext,
                    coords = parsed.second.map { it.lat to it.lon },
                    resorts = resorts,
                    categoryHint = RecordCategory.EXPLORE,
                )
                routeRepo.saveRoute(
                    title = parsed.first,
                    activityType = "hike",
                    resortId = null,
                    locationLabel = resolved.locationLabel,
                    waypoints = parsed.second,
                    category = RecordCategory.EXPLORE,
                    regionName = resolved.regionName,
                )
            }
            if (saved != null) {
                _toastEvent.value = RoutesToastEvent.Saved(saved.title)
            } else {
                _toastEvent.value = RoutesToastEvent.NoRouteToSave
            }
        }
    }

    fun importGpxRoute(uri: Uri) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val name = queryDisplayName(uri)?.substringBeforeLast('.') ?: "Imported Route"
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching null
                    val parsed = RouteGpxSerializer.parseGpxRoute(bytes)
                    if (parsed.waypoints.size < 2) return@runCatching null
                    val resorts = runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())
                    routeRepo.importWaypointsAsRoute(
                        title = parsed.title ?: name,
                        activityTypeHint = parsed.activityTypeHint,
                        waypoints = parsed.waypoints,
                        resorts = resorts,
                        context = appContext,
                        categoryHint = parsed.categoryHint,
                        resortIdHint = parsed.resortIdHint,
                        regionNameHint = parsed.regionNameHint,
                        locationLabelHint = parsed.locationLabelHint,
                        notesHint = parsed.notesHint,
                        isStarredHint = parsed.isStarredHint,
                    )
                }.getOrNull()
            }
            if (saved != null) _toastEvent.value = RoutesToastEvent.Saved(saved.title)
            else _toastEvent.value = RoutesToastEvent.ImportFailed
        }
    }

    fun updateRouteMeta(
        routeId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
    ) {
        viewModelScope.launch {
            routeRepo.updateRouteMeta(
                routeId = routeId,
                title = title,
                category = category,
                resortId = resortId,
                regionName = regionName,
                locationLabel = locationLabel,
                notes = notes,
            )
        }
    }

    fun toggleRouteStar(routeId: String, currentStarred: Boolean) {
        viewModelScope.launch {
            routeRepo.setRouteStarred(routeId, !currentStarred)
        }
    }

    fun batchUpdateRoutes(
        routeIds: Collection<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    ) {
        val ids = routeIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            routeRepo.batchUpdateOrganization(ids, category, resortId, regionName, locationLabel)
            _toastEvent.value = RoutesToastEvent.BatchUpdated(ids.size)
        }
    }

    fun batchDeleteRoutes(routeIds: Collection<String>) {
        val ids = routeIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            routeRepo.deleteRoutes(ids)
            if (_navigationState.value.route?.id in ids) {
                stopNavigation()
            }
            _toastEvent.value = RoutesToastEvent.BatchDeleted(ids.size)
        }
    }

    fun exportRoutesZip(context: Context, routeIds: Collection<String>) {
        val ids = routeIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val bundle = withContext(Dispatchers.IO) {
                ids.mapNotNull { id ->
                    val route = routeRepo.getRoute(id) ?: return@mapNotNull null
                    val wps = routeRepo.decodeWaypoints(route)
                    route to wps
                }
            }
            if (bundle.isEmpty()) {
                _toastEvent.value = RoutesToastEvent.ExportFailed
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                GpxBatchZipExporter.exportAndShareRoutesZip(context, bundle)
            }
            _toastEvent.value = if (ok) {
                RoutesToastEvent.ZipExported(bundle.size)
            } else {
                RoutesToastEvent.ExportFailed
            }
        }
    }

    fun autoClassifyAllRoutes() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                val resorts = runCatching { packRepo.loadCatalog().resorts }.getOrDefault(emptyList())
                routeRepo.autoClassifyAllRoutes(resorts, appContext)
            }
            _toastEvent.value = RoutesToastEvent.AutoClassified(count)
        }
    }

    fun deleteRoute(routeId: String) {
        viewModelScope.launch {
            routeRepo.deleteRoute(routeId)
            if (_navigationState.value.route?.id == routeId) {
                stopNavigation()
            }
        }
    }

    fun shareRouteGpx(context: Context, route: RouteEntity) {
        val wps = routeRepo.decodeWaypoints(route)
        if (!RouteGpxSerializer.exportAndShare(context, route, wps)) {
            _toastEvent.value = RoutesToastEvent.ExportFailed
        }
    }

    fun isBundledResort(resortId: String?): Boolean =
        !resortId.isNullOrBlank() && packRepo.isPackBundled(resortId)

    private fun isWaypointsWithinResort(resortId: String?, waypoints: List<RouteWaypoint>): Boolean {
        if (resortId.isNullOrBlank() || waypoints.isEmpty()) return true
        return demSampler.areWaypointsInsideNear(resortId, waypoints)
    }

    // --- Active Navigation (Spec §8) ---
    fun startNavigationAsync(
        route: RouteEntity,
        offRouteThresholdM: Int? = null,
        onResult: (Boolean) -> Unit,
    ) {
        val wps = routeRepo.decodeWaypoints(route)
        if (wps.isEmpty()) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val needsBoundsCheck = RecordOrganizer.effectiveCategory(route) == RecordCategory.RESORT_3D &&
                !route.resortId.isNullOrBlank() &&
                withContext(Dispatchers.IO) { packRepo.isPackBundled(route.resortId) }
            if (needsBoundsCheck) {
                val inBounds = withContext(Dispatchers.IO) {
                    isWaypointsWithinResort(route.resortId, wps)
                }
                if (!inBounds) {
                    _toastEvent.value = RoutesToastEvent.OutOfResortBounds
                    onResult(false)
                    return@launch
                }
            }
            val started = startNavigation(route, offRouteThresholdM, skipBoundsCheck = true)
            onResult(started)
        }
    }

    fun startNavigation(
        route: RouteEntity,
        offRouteThresholdM: Int? = null,
        skipBoundsCheck: Boolean = false,
    ): Boolean {
        if (offRouteThresholdM != null) {
            currentOffRouteThresholdM = offRouteThresholdM.toDouble()
        }
        val wps = routeRepo.decodeWaypoints(route)
        if (wps.isEmpty()) return false
        if (!skipBoundsCheck &&
            RecordOrganizer.effectiveCategory(route) == RecordCategory.RESORT_3D &&
            !route.resortId.isNullOrBlank() &&
            packRepo.isPackBundled(route.resortId)
        ) {
            if (!isWaypointsWithinResort(route.resortId, wps)) {
                _toastEvent.value = RoutesToastEvent.OutOfResortBounds
                return false
            }
        }
        lastEmittedCompassHeadingDeg = null
        _navigationState.value = NavigationEngine.start(route, wps)
        registerCompass()
        startForegroundNavUpdates()
        return true
    }

    fun skipNextWaypoint() {
        val loc = lastUserLocation
        val liveSpd = if (RecordingController.state.value.status == RecordingStatus.RECORDING) {
            RecordingController.state.value.currentSpeedKmh.takeIf { it >= 1.5 }
        } else null
        _navigationState.update { st ->
            if (!st.isActive || st.waypoints.isEmpty()) st
            else {
                val advanced = if (st.targetIndex < st.waypoints.lastIndex) {
                    st.copy(targetIndex = st.targetIndex + 1, isArrived = false)
                } else {
                    st.copy(isArrived = true)
                }
                if (loc != null && !advanced.isArrived) {
                    NavigationEngine.advance(
                        state = advanced,
                        userLoc = loc,
                        headingDeg = currentHeadingDeg,
                        offRouteThresholdM = currentOffRouteThresholdM,
                        liveAvgSpeedKmh = liveSpd,
                    )
                } else {
                    advanced
                }
            }
        }
    }

    fun stopNavigation() {
        stopForegroundNavUpdates()
        sensorManager?.unregisterListener(this)
        lastUserLocation = null
        lastEmittedCompassHeadingDeg = null
        _navigationState.value = NavigationState()
    }

    fun onLocationUpdate(userLoc: UserLocation) {
        lastUserLocation = userLoc
        val current = _navigationState.value
        if (!current.isActive) return
        lastEmittedCompassHeadingDeg = currentHeadingDeg
        val liveSpd = if (RecordingController.state.value.status == RecordingStatus.RECORDING) {
            RecordingController.state.value.currentSpeedKmh.takeIf { it >= 1.5 }
        } else null
        _navigationState.value = NavigationEngine.advance(
            state = current,
            userLoc = userLoc,
            headingDeg = currentHeadingDeg,
            offRouteThresholdM = currentOffRouteThresholdM,
            liveAvgSpeedKmh = liveSpd,
        )
    }

    fun buildNavOverlayJson(state: NavigationState): String? {
        val route = state.route ?: return null
        if (!state.isActive || state.waypoints.isEmpty()) return null
        val arr = JSONArray()
        state.waypoints.forEach { w ->
            if (!w.lat.isFinite() || !w.lon.isFinite()) return@forEach
            arr.put(
                JSONObject().apply {
                    put("id", w.id)
                    put("lat", w.lat)
                    put("lon", w.lon)
                    put("ele", if (w.ele.isFinite()) w.ele else 0.0)
                    put("name", w.name)
                },
            )
        }
        if (arr.length() == 0) return null
        return JSONObject().apply {
            put("routeId", route.id)
            put("title", route.title)
            put("activityType", route.activityType)
            put("waypoints", arr)
            put("activeWaypointIndex", state.targetIndex.coerceIn(0, arr.length() - 1))
        }.toString()
    }

    @SuppressLint("MissingPermission")
    private fun startForegroundNavUpdates() {
        if (locationUpdatesActive || !locationRepo.hasLocationPermission()) return
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .build()
        runCatching {
            fusedClient.requestLocationUpdates(req, navLocationCallback, Looper.getMainLooper())
            locationUpdatesActive = true
        }
    }

    private fun stopForegroundNavUpdates() {
        if (!locationUpdatesActive) return
        runCatching { fusedClient.removeLocationUpdates(navLocationCallback) }
        locationUpdatesActive = false
    }

    private fun registerCompass() {
        val rv = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        sensorManager?.registerListener(this, rv, SensorManager.SENSOR_DELAY_UI)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientation)
            val azimuthDeg = ((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0).toFloat()
            currentHeadingDeg = azimuthDeg
            val now = System.currentTimeMillis()
            val loc = lastUserLocation
            val current = _navigationState.value
            if (current.isActive && loc != null && now - lastCompassUiUpdateMs >= 150L) {
                val prevEmitted = lastEmittedCompassHeadingDeg
                if (prevEmitted != null) {
                    val rawDiff = kotlin.math.abs(azimuthDeg - prevEmitted) % 360f
                    val shortestDiff = if (rawDiff > 180f) 360f - rawDiff else rawDiff
                    if (shortestDiff < 0.8f) return
                }
                lastCompassUiUpdateMs = now
                lastEmittedCompassHeadingDeg = azimuthDeg
                val liveSpd = if (RecordingController.state.value.status == RecordingStatus.RECORDING) {
                    RecordingController.state.value.currentSpeedKmh.takeIf { it >= 1.5 }
                } else null
                _navigationState.value = NavigationEngine.advance(
                    state = current,
                    userLoc = loc,
                    headingDeg = azimuthDeg,
                    offRouteThresholdM = currentOffRouteThresholdM,
                    liveAvgSpeedKmh = liveSpd,
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    }.getOrNull()

    override fun onCleared() {
        stopNavigation()
        super.onCleared()
    }
}

internal fun parseExportedExploreRouteJson(rawJson: String): Pair<String, List<RouteWaypoint>>? = runCatching {
    val obj = Json.parseToJsonElement(rawJson).jsonObject
    val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Hike Route"

    fun parsePoint(el: kotlinx.serialization.json.JsonElement): Triple<Double, Double, Double>? {
        val p = el as? JsonObject ?: return null
        val lat = (p["lat"] as? JsonPrimitive)?.doubleOrNull ?: Double.NaN
        val lon = (p["lon"] as? JsonPrimitive)?.doubleOrNull ?: Double.NaN
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val ele = (p["ele"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: 0.0
        return Triple(lat, lon, ele)
    }

    val anchors = mutableListOf<RouteWaypoint>()
    val wpArr = obj["waypoints"] as? JsonArray
    if (wpArr != null) {
        for (i in wpArr.indices) {
            val w = wpArr[i] as? JsonObject ?: continue
            val coords = parsePoint(w) ?: continue
            val id = (w["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString()
            val name = (w["name"] as? JsonPrimitive)?.contentOrNull ?: "P${i + 1}"
            val note = (w["note"] as? JsonPrimitive)?.contentOrNull ?: ""
            anchors += RouteWaypoint(
                id = id,
                lat = coords.first,
                lon = coords.second,
                ele = coords.third,
                name = name,
                note = note,
            )
        }
    }

    val anchorById = anchors.associateBy { it.id }
    val legsArr = obj["legs"] as? JsonArray
    val fromLegs = mutableListOf<RouteWaypoint>()
    if (legsArr != null && legsArr.isNotEmpty()) {
        fun isSameCoord(a: RouteWaypoint, lat: Double, lon: Double): Boolean =
            kotlin.math.abs(a.lat - lat) < 1e-6 && kotlin.math.abs(a.lon - lon) < 1e-6

        for (li in legsArr.indices) {
            val leg = legsArr[li] as? JsonObject ?: continue
            val pts = leg["points"] as? JsonArray ?: continue
            if (pts.isEmpty()) continue
            val fromAnchor = (leg["fromId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { anchorById[it] }
            val toAnchor = (leg["toId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { anchorById[it] }
            for (pi in pts.indices) {
                val coords = parsePoint(pts[pi]) ?: continue
                val isFirst = pi == 0
                val isLast = pi == pts.lastIndex
                val matchedAnchor = when {
                    isFirst -> fromAnchor
                    isLast -> toAnchor
                    else -> null
                }
                val prev = fromLegs.lastOrNull()
                if (prev != null && isSameCoord(prev, coords.first, coords.second)) {
                    if (matchedAnchor != null && prev.name.isBlank()) {
                        fromLegs[fromLegs.lastIndex] = prev.copy(
                            id = matchedAnchor.id,
                            name = matchedAnchor.name,
                            note = matchedAnchor.note,
                        )
                    }
                    continue
                }
                fromLegs += RouteWaypoint(
                    id = matchedAnchor?.id ?: "leg_${li}_$pi",
                    lat = coords.first,
                    lon = coords.second,
                    ele = coords.third,
                    name = matchedAnchor?.name ?: "",
                    note = matchedAnchor?.note ?: "",
                )
            }
        }
    }

    val result = if (fromLegs.size >= 2) fromLegs else anchors
    if (result.size < 2) null else title to result
}.getOrNull()
