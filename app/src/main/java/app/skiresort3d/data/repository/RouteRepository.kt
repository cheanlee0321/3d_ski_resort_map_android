package app.skiresort3d.data.repository

import app.skiresort3d.data.db.RouteDao
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.navigation.NavigationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class RouteRepository(
    private val routeDao: RouteDao,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeAllRoutes(): Flow<List<RouteEntity>> = routeDao.observeAllRoutes()

    fun decodeWaypoints(route: RouteEntity): List<RouteWaypoint> =
        runCatching { json.decodeFromString<List<RouteWaypoint>>(route.waypointsJson) }
            .getOrDefault(emptyList())

    fun encodeWaypoints(waypoints: List<RouteWaypoint>): String =
        json.encodeToString(waypoints)

    suspend fun saveRoute(
        id: String? = null,
        title: String,
        activityType: String,
        resortId: String?,
        locationLabel: String?,
        waypoints: List<RouteWaypoint>,
        existingCreatedAtMs: Long? = null,
    ): RouteEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val metrics = NavigationEngine.estimateRouteMetrics(waypoints, activityType)
        val entity = RouteEntity(
            id = id ?: UUID.randomUUID().toString(),
            title = title.trim().ifBlank { if (activityType == "ski") "Ski Plan" else "Hike Route" },
            activityType = activityType,
            resortId = resortId,
            locationLabel = locationLabel,
            waypointsJson = encodeWaypoints(waypoints),
            totalDistanceM = metrics.totalDistance3dM,
            totalAscentM = metrics.ascentM,
            totalDescentM = metrics.descentM,
            estimatedDurationSec = metrics.estimatedDurationSec,
            createdAtMs = existingCreatedAtMs ?: now,
            updatedAtMs = now,
        )
        routeDao.upsertRoute(entity)
        entity
    }

    suspend fun importWaypointsAsRoute(
        title: String,
        activityTypeHint: String?,
        waypoints: List<RouteWaypoint>,
        resorts: List<ResortItem>,
    ): RouteEntity? = withContext(Dispatchers.IO) {
        if (waypoints.isEmpty()) return@withContext null
        val first = waypoints.first()
        val matched = DemElevationSampler.findContainingResort(first.lat, first.lon, resorts)
        val type = activityTypeHint ?: if (matched != null) "ski" else "hike"
        saveRoute(
            title = title,
            activityType = type,
            resortId = matched?.id,
            locationLabel = matched?.nameZh,
            waypoints = waypoints,
        )
    }

    suspend fun deleteRoute(routeId: String) = withContext(Dispatchers.IO) {
        routeDao.deleteRoute(routeId)
    }
}
