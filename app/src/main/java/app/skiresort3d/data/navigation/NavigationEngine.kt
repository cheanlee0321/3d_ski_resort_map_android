package app.skiresort3d.data.navigation

import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.geo.GeoUtils
import app.skiresort3d.data.geo.UserLocation
import app.skiresort3d.data.model.RouteMetrics
import app.skiresort3d.data.model.RouteWaypoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin

data class NavigationState(
    val isActive: Boolean = false,
    val route: RouteEntity? = null,
    val waypoints: List<RouteWaypoint> = emptyList(),
    val targetIndex: Int = 0,
    val distanceToNextM: Double = 0.0,
    val bearingToNextDeg: Double = 0.0,
    val relativeArrowDeg: Float = 0f,
    val remainingDistanceM: Double = 0.0,
    val remainingEtaSec: Long = 0L,
    val offRouteDistanceM: Double = 0.0,
    val isOffRoute: Boolean = false,
    val isArrived: Boolean = false,
    val liveAvgSpeedKmh: Double? = null,
)

/**
 * Pure Kotlin navigation math, off-route detection, arrival progression, and dual-mode ETA engine
 * (Spec §8). 100% JVM unit-testable.
 */
object NavigationEngine {
    const val ARRIVAL_RADIUS_M = 20.0
    const val DEFAULT_OFF_ROUTE_M = 50.0
    const val DEFAULT_SKI_SPEED_KMH = 20.0
    const val DEFAULT_HIKE_BASE_KMH = 3.8
    private const val HIKE_CLIMB_PENALTY_SEC_PER_M = 6.0 // +1 min per 10 m climb
    private const val HIKE_STEEP_DESCENT_SEC_PER_M = 1.5

    fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    fun relativeTurnAngleDeg(bearingToTargetDeg: Double, userHeadingDeg: Float?): Float {
        if (userHeadingDeg == null || !userHeadingDeg.isFinite()) return bearingToTargetDeg.toFloat()
        var diff = bearingToTargetDeg - userHeadingDeg.toDouble()
        while (diff > 180.0) diff -= 360.0
        while (diff < -180.0) diff += 360.0
        return diff.toFloat()
    }

    fun distanceToPolylineMeters(
        lat: Double,
        lon: Double,
        waypoints: List<RouteWaypoint>,
    ): Double {
        if (waypoints.isEmpty()) return 0.0
        if (waypoints.size == 1) {
            return GeoUtils.haversineDistanceKm(lat, lon, waypoints[0].lat, waypoints[0].lon) * 1000.0
        }
        val mPerDegLat = 110_950.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(lat))

        var minDist = Double.POSITIVE_INFINITY
        for (i in 1 until waypoints.size) {
            val a = waypoints[i - 1]
            val b = waypoints[i]
            val ax = (a.lon - lon) * mPerDegLon
            val ay = (a.lat - lat) * mPerDegLat
            val bx = (b.lon - lon) * mPerDegLon
            val by = (b.lat - lat) * mPerDegLat
            val vx = bx - ax
            val vy = by - ay
            val lenSq = vx * vx + vy * vy
            val d = if (lenSq < 1e-6) {
                hypot(ax, ay)
            } else {
                val t = (-(ax * vx + ay * vy) / lenSq).coerceIn(0.0, 1.0)
                hypot(ax + vx * t, ay + vy * t)
            }
            if (d < minDist) minDist = d
        }
        return minDist
    }

    fun estimateRouteMetrics(
        waypoints: List<RouteWaypoint>,
        activityType: String,
    ): RouteMetrics {
        if (waypoints.size < 2) {
            return RouteMetrics(0.0, 0.0, 0.0, 0.0, 0L)
        }
        var dist3d = 0.0
        var ascent = 0.0
        var descent = 0.0
        for (i in 1 until waypoints.size) {
            val a = waypoints[i - 1]
            val b = waypoints[i]
            val h = GeoUtils.haversineDistanceKm(a.lat, a.lon, b.lat, b.lon) * 1000.0
            val dEle = b.ele - a.ele
            dist3d += hypot(h, dEle)
            if (dEle > 0) ascent += dEle else descent += -dEle
        }
        val drop = abs(waypoints.first().ele - waypoints.last().ele).coerceAtLeast(descent)
        val eta = estimateRemainingSeconds(
            remainingDistM = dist3d,
            remainingAscentM = ascent,
            remainingDescentM = descent,
            activityType = activityType,
            liveAvgSpeedKmh = null,
        )
        return RouteMetrics(
            totalDistance3dM = dist3d,
            ascentM = ascent,
            descentM = descent,
            verticalDropM = drop,
            estimatedDurationSec = eta,
        )
    }

    fun estimateRemainingSeconds(
        remainingDistM: Double,
        remainingAscentM: Double = 0.0,
        remainingDescentM: Double = 0.0,
        activityType: String,
        liveAvgSpeedKmh: Double? = null,
    ): Long {
        if (remainingDistM <= 1.0) return 0L
        return if (activityType == "ski") {
            val spdKmh = liveAvgSpeedKmh?.takeIf { it.isFinite() && it >= 3.0 } ?: DEFAULT_SKI_SPEED_KMH
            val mps = spdKmh / 3.6
            (remainingDistM / mps).roundToLong()
        } else {
            if (liveAvgSpeedKmh != null && liveAvgSpeedKmh.isFinite() && liveAvgSpeedKmh >= 0.8) {
                (remainingDistM / (liveAvgSpeedKmh / 3.6)).roundToLong()
            } else {
                val flatSec = remainingDistM / (DEFAULT_HIKE_BASE_KMH / 3.6)
                val climbSec = remainingAscentM.coerceAtLeast(0.0) * HIKE_CLIMB_PENALTY_SEC_PER_M
                val descSec = remainingDescentM.coerceAtLeast(0.0) * HIKE_STEEP_DESCENT_SEC_PER_M * 0.25
                (flatSec + climbSec + descSec).roundToLong()
            }
        }
    }

    fun start(route: RouteEntity, waypoints: List<RouteWaypoint>): NavigationState {
        if (waypoints.isEmpty()) return NavigationState()
        val metrics = estimateRouteMetrics(waypoints, route.activityType)
        return NavigationState(
            isActive = true,
            route = route,
            waypoints = waypoints,
            targetIndex = 0,
            remainingDistanceM = metrics.totalDistance3dM,
            remainingEtaSec = metrics.estimatedDurationSec,
        )
    }

    fun advance(
        state: NavigationState,
        userLoc: UserLocation,
        headingDeg: Float?,
        offRouteThresholdM: Double = DEFAULT_OFF_ROUTE_M,
        liveAvgSpeedKmh: Double? = null,
    ): NavigationState {
        if (!state.isActive || state.waypoints.isEmpty() || state.route == null) return state

        val wps = state.waypoints
        var idx = state.targetIndex.coerceIn(0, wps.lastIndex)
        var arrived = state.isArrived

        var distToTarget = GeoUtils.haversineDistanceKm(
            userLoc.lat,
            userLoc.lon,
            wps[idx].lat,
            wps[idx].lon,
        ) * 1000.0

        // Auto-advance through waypoints within 20 m arrival radius (Spec §8)
        while (!arrived && distToTarget <= ARRIVAL_RADIUS_M) {
            if (idx < wps.lastIndex) {
                idx++
                distToTarget = GeoUtils.haversineDistanceKm(
                    userLoc.lat,
                    userLoc.lon,
                    wps[idx].lat,
                    wps[idx].lon,
                ) * 1000.0
            } else {
                arrived = true
                break
            }
        }

        val target = wps[idx]
        val bearing = initialBearingDeg(userLoc.lat, userLoc.lon, target.lat, target.lon)
        val arrowDeg = relativeTurnAngleDeg(bearing, headingDeg ?: userLoc.heading)

        var remDist = distToTarget
        var remAsc = (target.ele - (userLoc.ele ?: target.ele)).coerceAtLeast(0.0)
        var remDesc = ((userLoc.ele ?: target.ele) - target.ele).coerceAtLeast(0.0)
        for (i in (idx + 1) until wps.size) {
            val a = wps[i - 1]
            val b = wps[i]
            val h = GeoUtils.haversineDistanceKm(a.lat, a.lon, b.lat, b.lon) * 1000.0
            val dEle = b.ele - a.ele
            remDist += hypot(h, dEle)
            if (dEle > 0) remAsc += dEle else remDesc += -dEle
        }

        val offRouteDist = distanceToPolylineMeters(userLoc.lat, userLoc.lon, wps)
        val isOffRoute = !arrived && offRouteDist > offRouteThresholdM
        val effectiveSpd = liveAvgSpeedKmh ?: state.liveAvgSpeedKmh
        val eta = if (arrived) {
            0L
        } else {
            estimateRemainingSeconds(
                remainingDistM = remDist,
                remainingAscentM = remAsc,
                remainingDescentM = remDesc,
                activityType = state.route.activityType,
                liveAvgSpeedKmh = effectiveSpd,
            )
        }

        return state.copy(
            targetIndex = idx,
            distanceToNextM = distToTarget,
            bearingToNextDeg = bearing,
            relativeArrowDeg = arrowDeg,
            remainingDistanceM = if (arrived) 0.0 else remDist,
            remainingEtaSec = eta,
            offRouteDistanceM = offRouteDist,
            isOffRoute = isOffRoute,
            isArrived = arrived,
            liveAvgSpeedKmh = effectiveSpd,
        )
    }
}
