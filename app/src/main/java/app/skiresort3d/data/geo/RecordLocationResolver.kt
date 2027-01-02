package app.skiresort3d.data.geo

import android.content.Context
import android.location.Geocoder
import android.os.Build
import app.skiresort3d.data.ar.ArPeak
import app.skiresort3d.data.ar.ArPeakRepository
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.ResortItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

data class ResolvedRecordLocation(
    val category: String, // RecordCategory.RESORT_3D | RecordCategory.EXPLORE
    val resortId: String?,
    val regionName: String?,
    val locationLabel: String?,
)

/**
 * Three-layer offline-first location & category resolver for GPX tracks and routes:
 *  Layer 1 (Offline): Match 3D Ski Resort catalog within RESORT_MATCH_RADIUS_KM -> category = "resort3d"
 *  Layer 2 (Offline): Match curated Japan peaks database within PEAK_MATCH_RADIUS_KM -> category = "explore"
 *  Layer 3 (Online, optional): Android Geocoder reverse-lookup for regionName + locationLabel
 */
object RecordLocationResolver {
    const val PEAK_MATCH_RADIUS_KM = 8.0
    private const val GEOCODER_TIMEOUT_MS = 3_500L

    fun computeCentroid(coords: List<Pair<Double, Double>>): Pair<Double, Double>? {
        val valid = coords.filter { (lat, lon) ->
            lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
        }
        if (valid.isEmpty()) return null
        val lat = valid.sumOf { it.first } / valid.size
        val lon = valid.sumOf { it.second } / valid.size
        return lat to lon
    }

    fun resolveOffline(
        lat: Double,
        lon: Double,
        resorts: List<ResortItem>,
        categoryHint: String? = null,
        resortIdHint: String? = null,
        regionNameHint: String? = null,
        locationLabelHint: String? = null,
        peaks: List<ArPeak> = ArPeakRepository.JAPAN_PEAKS_OFFLINE,
    ): ResolvedRecordLocation {
        // 1. Honor explicit resortId hint if valid
        val hintedResort = resortIdHint?.takeIf { it.isNotBlank() }?.let { id ->
            resorts.firstOrNull { it.id == id }
        }
        if (hintedResort != null) {
            val cat = if (categoryHint != null) {
                RecordCategory.normalize(categoryHint, hintedResort.id)
            } else {
                RecordCategory.RESORT_3D
            }
            return ResolvedRecordLocation(
                category = cat,
                resortId = if (cat == RecordCategory.RESORT_3D) hintedResort.id else null,
                regionName = regionNameHint?.takeIf { it.isNotBlank() } ?: hintedResort.regionName,
                locationLabel = locationLabelHint?.takeIf { it.isNotBlank() } ?: hintedResort.nameZh,
            )
        }

        // 2. If category explicitly marked explore with explicit location, respect it without overriding into resort3d
        val normalizedHint = categoryHint?.takeIf { it.isNotBlank() }?.let { RecordCategory.normalize(it, null) }
        if (normalizedHint == RecordCategory.EXPLORE && !locationLabelHint.isNullOrBlank()) {
            return ResolvedRecordLocation(
                category = RecordCategory.EXPLORE,
                resortId = null,
                regionName = regionNameHint?.takeIf { it.isNotBlank() },
                locationLabel = locationLabelHint.trim(),
            )
        }

        // Layer 1 (Offline): Match 3D ski resort catalog
        if (lat.isFinite() && lon.isFinite() && normalizedHint != RecordCategory.EXPLORE) {
            val matchedResort = DemElevationSampler.findContainingResort(lat, lon, resorts)
            if (matchedResort != null) {
                return ResolvedRecordLocation(
                    category = RecordCategory.RESORT_3D,
                    resortId = matchedResort.id,
                    regionName = regionNameHint?.takeIf { it.isNotBlank() } ?: matchedResort.regionName,
                    locationLabel = locationLabelHint?.takeIf { it.isNotBlank() } ?: matchedResort.nameZh,
                )
            }
        }

        // Layer 2 (Offline): Match curated Japan peaks database
        if (lat.isFinite() && lon.isFinite()) {
            var bestPeak: ArPeak? = null
            var bestDistKm = PEAK_MATCH_RADIUS_KM
            for (peak in peaks) {
                val d = GeoUtils.haversineDistanceKm(lat, lon, peak.lat, peak.lon)
                if (d <= bestDistKm) {
                    bestDistKm = d
                    bestPeak = peak
                }
            }
            if (bestPeak != null) {
                return ResolvedRecordLocation(
                    category = RecordCategory.EXPLORE,
                    resortId = null,
                    regionName = regionNameHint?.takeIf { it.isNotBlank() },
                    locationLabel = locationLabelHint?.takeIf { it.isNotBlank() } ?: bestPeak.nameZh,
                )
            }
        }

        // Fallback: explore with whatever hints exist
        return ResolvedRecordLocation(
            category = normalizedHint ?: RecordCategory.EXPLORE,
            resortId = null,
            regionName = regionNameHint?.takeIf { it.isNotBlank() },
            locationLabel = locationLabelHint?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Full 3-layer resolver: runs offline Layer 1 & 2 first, then optionally queries Android Geocoder
     * when online if regionName or locationLabel is still missing.
     */
    suspend fun resolveWithGeocoder(
        context: Context,
        coords: List<Pair<Double, Double>>,
        resorts: List<ResortItem>,
        categoryHint: String? = null,
        resortIdHint: String? = null,
        regionNameHint: String? = null,
        locationLabelHint: String? = null,
    ): ResolvedRecordLocation {
        val anchor = computeCentroid(coords) ?: coords.firstOrNull()
        val offline = if (anchor != null) {
            resolveOffline(
                lat = anchor.first,
                lon = anchor.second,
                resorts = resorts,
                categoryHint = categoryHint,
                resortIdHint = resortIdHint,
                regionNameHint = regionNameHint,
                locationLabelHint = locationLabelHint,
            )
        } else {
            ResolvedRecordLocation(
                category = RecordCategory.normalize(categoryHint, resortIdHint),
                resortId = resortIdHint?.takeIf { it.isNotBlank() },
                regionName = regionNameHint?.takeIf { it.isNotBlank() },
                locationLabel = locationLabelHint?.takeIf { it.isNotBlank() },
            )
        }

        // Only run Layer 3 Geocoder when missing region or location and we have coordinates
        if (anchor == null || (!offline.regionName.isNullOrBlank() && !offline.locationLabel.isNullOrBlank())) {
            return offline
        }

        val geo = reverseGeocodeSafe(context, anchor.first, anchor.second) ?: return offline
        return offline.copy(
            regionName = offline.regionName ?: geo.first,
            locationLabel = offline.locationLabel ?: geo.second,
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocodeSafe(
        context: Context,
        lat: Double,
        lon: Double,
    ): Pair<String?, String?>? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
            runCatching {
                val geocoder = Geocoder(context, Locale.getDefault())
                val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lon, 1) { list ->
                            if (cont.isActive) cont.resume(list.firstOrNull())
                        }
                    }
                } else {
                    geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
                } ?: return@runCatching null

                val region = addr.adminArea?.takeIf { it.isNotBlank() }
                    ?: addr.countryName?.takeIf { it.isNotBlank() }
                val place = listOfNotNull(
                    addr.locality?.takeIf { it.isNotBlank() },
                    addr.subAdminArea?.takeIf { it.isNotBlank() },
                    addr.subLocality?.takeIf { it.isNotBlank() },
                    addr.featureName?.takeIf { it.isNotBlank() && it.any { ch -> !ch.isDigit() && ch != '-' } },
                ).firstOrNull()
                if (region == null && place == null) null else (region to (place ?: region))
            }.getOrNull()
        }
    }
}
