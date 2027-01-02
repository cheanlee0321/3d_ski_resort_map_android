package app.skiresort3d.service

import app.skiresort3d.data.geo.GeoUtils

/**
 * Pure Kotlin policy governing live team GPS publish intervals, displacement skipping,
 * and stationary heartbeat refreshes. Shared by [TeamLocationService] and [TeamScreen].
 */
object TeamLocationPublishPolicy {
    const val DEFAULT_INTERVAL_SEC = 15
    const val MIN_INTERVAL_SEC = 1
    const val MAX_INTERVAL_SEC = 30
    val INTERVAL_OPTIONS_SEC = listOf(1, 3, 5, 15, 30)
    const val MIN_DISPLACEMENT_METERS = 10.0
    const val HEARTBEAT_INTERVAL_MS = 60_000L

    fun sanitizeIntervalSec(raw: Int): Int = raw.coerceIn(MIN_INTERVAL_SEC, MAX_INTERVAL_SEC)

    fun shouldPublish(
        lastPublishedLat: Double?,
        lastPublishedLon: Double?,
        lastPublishedAtMs: Long,
        nextLat: Double,
        nextLon: Double,
        nowMs: Long,
        minDisplacementMeters: Double = MIN_DISPLACEMENT_METERS,
        heartbeatIntervalMs: Long = HEARTBEAT_INTERVAL_MS,
    ): Boolean {
        if (!nextLat.isFinite() || !nextLon.isFinite()) return false
        if (lastPublishedLat == null ||
            lastPublishedLon == null ||
            lastPublishedAtMs <= 0L ||
            !lastPublishedLat.isFinite() ||
            !lastPublishedLon.isFinite()
        ) {
            return true
        }
        val elapsedMs = nowMs - lastPublishedAtMs
        if (elapsedMs >= heartbeatIntervalMs) return true
        val distanceMeters = GeoUtils.haversineDistanceKm(
            lastPublishedLat,
            lastPublishedLon,
            nextLat,
            nextLon,
        ) * 1000.0
        return distanceMeters >= minDisplacementMeters
    }
}
