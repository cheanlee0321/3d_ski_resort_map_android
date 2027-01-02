package app.skiresort3d.data.repository

import android.content.Context
import app.skiresort3d.data.db.RouteDao
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.RecordLocationResolver
import app.skiresort3d.data.model.RecordCategory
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

    suspend fun getAllRoutes(): List<RouteEntity> = withContext(Dispatchers.IO) {
        routeDao.getAllRoutes()
    }

    suspend fun getRoute(routeId: String): RouteEntity? = withContext(Dispatchers.IO) {
        routeDao.getRoute(routeId)
    }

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
        category: String = if (!resortId.isNullOrBlank()) RecordCategory.RESORT_3D else RecordCategory.EXPLORE,
        regionName: String? = null,
        notes: String? = null,
        isStarred: Boolean = false,
    ): RouteEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val metrics = NavigationEngine.estimateRouteMetrics(waypoints, activityType)
        val normalizedCat = RecordCategory.normalize(category, resortId)
        val cleanResortId = if (normalizedCat == RecordCategory.RESORT_3D) resortId?.takeIf { it.isNotBlank() } else null
        val entity = RouteEntity(
            id = id ?: UUID.randomUUID().toString(),
            title = title.trim().ifBlank { if (activityType == "ski") "Ski Plan" else "Hike Route" },
            activityType = activityType,
            resortId = cleanResortId,
            locationLabel = locationLabel?.trim()?.takeIf { it.isNotBlank() },
            waypointsJson = encodeWaypoints(waypoints),
            totalDistanceM = metrics.totalDistance3dM,
            totalAscentM = metrics.ascentM,
            totalDescentM = metrics.descentM,
            estimatedDurationSec = metrics.estimatedDurationSec,
            createdAtMs = existingCreatedAtMs ?: now,
            updatedAtMs = now,
            category = normalizedCat,
            regionName = regionName?.trim()?.takeIf { it.isNotBlank() },
            notes = notes?.trim()?.takeIf { it.isNotBlank() },
            isStarred = isStarred,
        )
        routeDao.upsertRoute(entity)
        entity
    }

    suspend fun importWaypointsAsRoute(
        title: String,
        activityTypeHint: String?,
        waypoints: List<RouteWaypoint>,
        resorts: List<ResortItem>,
        context: Context? = null,
        categoryHint: String? = null,
        resortIdHint: String? = null,
        regionNameHint: String? = null,
        locationLabelHint: String? = null,
        notesHint: String? = null,
        isStarredHint: Boolean = false,
    ): RouteEntity? = withContext(Dispatchers.IO) {
        if (waypoints.isEmpty()) return@withContext null
        val coords = waypoints.map { it.lat to it.lon }
        val resolved = if (context != null) {
            RecordLocationResolver.resolveWithGeocoder(
                context = context,
                coords = coords,
                resorts = resorts,
                categoryHint = categoryHint,
                resortIdHint = resortIdHint,
                regionNameHint = regionNameHint,
                locationLabelHint = locationLabelHint,
            )
        } else {
            val anchor = RecordLocationResolver.computeCentroid(coords) ?: coords.first()
            RecordLocationResolver.resolveOffline(
                lat = anchor.first,
                lon = anchor.second,
                resorts = resorts,
                categoryHint = categoryHint,
                resortIdHint = resortIdHint,
                regionNameHint = regionNameHint,
                locationLabelHint = locationLabelHint,
            )
        }
        val type = activityTypeHint ?: if (resolved.category == RecordCategory.RESORT_3D) "ski" else "hike"
        saveRoute(
            title = title,
            activityType = type,
            resortId = resolved.resortId,
            locationLabel = resolved.locationLabel,
            waypoints = waypoints,
            category = resolved.category,
            regionName = resolved.regionName,
            notes = notesHint,
            isStarred = isStarredHint,
        )
    }

    suspend fun updateRouteMeta(
        routeId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
    ) = withContext(Dispatchers.IO) {
        val existing = routeDao.getRoute(routeId) ?: return@withContext
        val cleanTitle = title.trim().ifBlank { existing.title }
        val normalizedCat = RecordCategory.normalize(category, resortId)
        val cleanResortId = if (normalizedCat == RecordCategory.RESORT_3D) resortId?.takeIf { it.isNotBlank() } else null
        routeDao.updateRouteMeta(
            routeId = routeId,
            title = cleanTitle,
            category = normalizedCat,
            resortId = cleanResortId,
            regionName = regionName?.trim()?.takeIf { it.isNotBlank() },
            locationLabel = locationLabel?.trim()?.takeIf { it.isNotBlank() },
            notes = notes?.trim()?.takeIf { it.isNotBlank() },
            updatedAtMs = existing.updatedAtMs,
        )
    }

    suspend fun setRouteStarred(routeId: String, isStarred: Boolean) = withContext(Dispatchers.IO) {
        routeDao.setRouteStarred(routeId, isStarred)
    }

    suspend fun batchUpdateOrganization(
        routeIds: List<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    ) = withContext(Dispatchers.IO) {
        if (routeIds.isEmpty()) return@withContext
        val normalizedCat = RecordCategory.normalize(category, resortId)
        val cleanResortId = if (normalizedCat == RecordCategory.RESORT_3D) resortId?.takeIf { it.isNotBlank() } else null
        routeDao.batchUpdateRoutesOrganization(
            routeIds = routeIds,
            category = normalizedCat,
            resortId = cleanResortId,
            regionName = regionName?.trim()?.takeIf { it.isNotBlank() },
            locationLabel = locationLabel?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun autoClassifyAllRoutes(
        resorts: List<ResortItem>,
        context: Context? = null,
    ): Int = withContext(Dispatchers.IO) {
        val all = routeDao.getAllRoutes()
        var updatedCount = 0
        for (r in all) {
            val needsUpdate = r.locationLabel.isNullOrBlank() ||
                r.regionName.isNullOrBlank() ||
                (r.resortId != null && r.category != RecordCategory.RESORT_3D)
            if (!needsUpdate) continue
            val wps = decodeWaypoints(r)
            val coords = wps.map { it.lat to it.lon }
            if (coords.isEmpty() && r.resortId.isNullOrBlank()) continue
            val explicitExploreHint = if (
                r.category == RecordCategory.EXPLORE &&
                r.resortId.isNullOrBlank() &&
                (!r.locationLabel.isNullOrBlank() || !r.regionName.isNullOrBlank())
            ) {
                RecordCategory.EXPLORE
            } else {
                null
            }
            val resolved = if (context != null) {
                RecordLocationResolver.resolveWithGeocoder(
                    context = context,
                    coords = coords,
                    resorts = resorts,
                    categoryHint = explicitExploreHint,
                    resortIdHint = r.resortId,
                    regionNameHint = r.regionName,
                    locationLabelHint = r.locationLabel,
                )
            } else {
                val anchor = RecordLocationResolver.computeCentroid(coords) ?: coords.firstOrNull()
                RecordLocationResolver.resolveOffline(
                    lat = anchor?.first ?: Double.NaN,
                    lon = anchor?.second ?: Double.NaN,
                    resorts = resorts,
                    categoryHint = explicitExploreHint,
                    resortIdHint = r.resortId,
                    regionNameHint = r.regionName,
                    locationLabelHint = r.locationLabel,
                )
            }
            val updated = r.copy(
                category = resolved.category,
                resortId = resolved.resortId,
                regionName = resolved.regionName,
                locationLabel = resolved.locationLabel,
            )
            if (updated != r) {
                routeDao.upsertRoute(updated)
                updatedCount++
            }
        }
        updatedCount
    }

    suspend fun deleteRoute(routeId: String) = withContext(Dispatchers.IO) {
        routeDao.deleteRoute(routeId)
    }

    suspend fun deleteRoutes(routeIds: List<String>) = withContext(Dispatchers.IO) {
        if (routeIds.isNotEmpty()) {
            routeDao.deleteRoutes(routeIds)
        }
    }
}
