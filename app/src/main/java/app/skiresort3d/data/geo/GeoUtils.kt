package app.skiresort3d.data.geo

import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.UnitSystem
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class UserLocation(
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val heading: Float? = null,
    val accuracy: Float? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class ResortDistance(
    val resort: ResortItem,
    val distanceKm: Double,
)

object GeoUtils {
    private const val EARTH_RADIUS_KM = 6371.0088
    private const val KM_TO_MI = 0.621371192
    private const val M_TO_FT = 3.280839895

    fun haversineDistanceKm(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val a = sinDLat * sinDLat + cos(rLat1) * cos(rLat2) * sinDLon * sinDLon
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_KM * c
    }

    fun isInsideJapanBounds(lat: Double, lon: Double): Boolean =
        lat in 24.0..46.0 && lon in 122.0..154.0

    fun findNearestResorts(
        lat: Double,
        lon: Double,
        resorts: List<ResortItem>,
        limit: Int = 3,
    ): List<ResortDistance> = resorts
        .map { resort ->
            ResortDistance(
                resort = resort,
                distanceKm = haversineDistanceKm(lat, lon, resort.lat, resort.lon),
            )
        }
        .sortedBy { it.distanceKm }
        .take(limit)

    fun distanceMap(
        lat: Double,
        lon: Double,
        resorts: List<ResortItem>,
    ): Map<String, Double> = resorts.associate { resort ->
        resort.id to haversineDistanceKm(lat, lon, resort.lat, resort.lon)
    }

    fun formatDistance(distanceKm: Double, unitSystem: UnitSystem): String {
        return when (unitSystem) {
            UnitSystem.METRIC -> when {
                distanceKm < 1.0 -> "${(distanceKm * 1000.0).roundToInt()} m"
                distanceKm < 100.0 -> String.format(Locale.US, "%.1f km", distanceKm)
                else -> "${distanceKm.roundToInt()} km"
            }

            UnitSystem.IMPERIAL -> {
                val mi = distanceKm * KM_TO_MI
                when {
                    mi < 0.2 -> "${(distanceKm * 1000.0 * M_TO_FT).roundToInt()} ft"
                    mi < 100.0 -> String.format(Locale.US, "%.1f mi", mi)
                    else -> "${mi.roundToInt()} mi"
                }
            }
        }
    }

    fun formatRadiusLabel(radiusKm: Double, unitSystem: UnitSystem): String =
        when (unitSystem) {
            UnitSystem.METRIC -> "${radiusKm.roundToInt()} km"
            UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f mi", radiusKm * KM_TO_MI)
        }
}
