package app.skiresort3d.data.ar

import app.skiresort3d.data.geo.ResortDemGrid
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class ArPeak(
    val id: String,
    val nameZh: String,
    val nameJa: String,
    val nameEn: String,
    val lat: Double,
    val lon: Double,
    val elevationM: Double,
    val source: String = "index", // "pack" | "index"
) {
    fun localizedName(localeCode: String): String = when {
        localeCode.startsWith("ja") -> nameJa.ifBlank { nameZh.ifBlank { nameEn } }
        localeCode.startsWith("en") -> nameEn.ifBlank { nameJa.ifBlank { nameZh } }
        else -> nameZh.ifBlank { nameJa.ifBlank { nameEn } }
    }
}

data class ObserverPose(
    val lat: Double,
    val lon: Double,
    val elevationM: Double,
    /** Compass bearing in degrees [0..360): 0=N, 90=E, 180=S, 270=W. */
    val azimuthDeg: Double,
    /** Camera pitch in degrees [-90..+90]: 0=horizon, +up, -down. */
    val pitchDeg: Double,
    /** Horizontal camera field of view in degrees. */
    val hfovDeg: Double = 60.0,
    /** Vertical camera field of view in degrees. */
    val vfovDeg: Double = 46.0,
)

data class ProjectedPeak(
    val peak: ArPeak,
    val azimuthDeg: Double,
    val altitudeDeg: Double,
    val distanceM: Double,
    val occluded: Boolean,
    /** Normalized screen X in [0..1] (0=left, 1=right). */
    val screenX: Float,
    /** Normalized screen Y in [0..1] (0=top, 1=bottom). */
    val screenY: Float,
    /** De-overlapped label anchor Y in [0..1] for readable AR callouts. */
    val labelY: Float,
)

data class HorizonSample(
    val azimuthDeg: Double,
    val maxAltitudeDeg: Double,
    val screenX: Float,
    val screenY: Float,
)

/**
 * Pure Kotlin offline AR Peak Finder astronomy/geodesy/DEM projection engine.
 * Accounts for Earth curvature + standard atmospheric refraction (k = 0.13)
 * and uses ResortDemGrid (near + far 32 km DEM) for terrain line-of-sight occlusion
 * and real-time horizon ridge silhouettes.
 */
object ArPeakMath {
    private const val EARTH_RADIUS_M = 6_371_000.0
    private const val ATMOSPHERIC_REFRACTION_K = 0.13
    private const val METERS_PER_DEG_LAT = 110_950.0
    private const val METERS_PER_DEG_LON_EQ = 111_320.0

    fun normalizeAzimuth(deg: Double): Double {
        var d = deg % 360.0
        if (d < 0.0) d += 360.0
        return d
    }

    /** Shortest signed angular delta (target - current) in (-180..+180]. */
    fun signedAngleDeltaDeg(targetDeg: Double, referenceDeg: Double): Double {
        var diff = (targetDeg - referenceDeg + 540.0) % 360.0 - 180.0
        if (diff <= -180.0) diff += 360.0
        return diff
    }

    /** Great-circle distance (meters) and initial compass bearing (degrees 0=N, 90=E). */
    fun distanceAndBearing(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Pair<Double, Double> {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dPhi = Math.toRadians(lat2 - lat1)
        val dLam = Math.toRadians(lon2 - lon1)

        val a = sin(dPhi / 2.0) * sin(dPhi / 2.0) +
            cos(phi1) * cos(phi2) * sin(dLam / 2.0) * sin(dLam / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        val distanceM = EARTH_RADIUS_M * c

        val y = sin(dLam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLam)
        val bearingDeg = normalizeAzimuth(Math.toDegrees(atan2(y, x)))
        return distanceM to bearingDeg
    }

    /**
     * Computes apparent elevation angle (degrees) from observer to peak,
     * correcting for Earth curvature and standard atmospheric refraction (k = 0.13).
     */
    fun apparentAltitudeDeg(
        observerEleM: Double,
        peakEleM: Double,
        distanceM: Double,
    ): Double {
        if (distanceM < 1.0) return 0.0
        val curvatureDropM =
            (1.0 - ATMOSPHERIC_REFRACTION_K) * (distanceM * distanceM) / (2.0 * EARTH_RADIUS_M)
        val deltaH = peakEleM - observerEleM - curvatureDropM
        return Math.toDegrees(atan2(deltaH, distanceM))
    }

    /**
     * Converts pack local tangent-plane (x East, z South) back to WGS84 (lat, lon).
     */
    fun worldToLatLon(
        originLat: Double,
        originLon: Double,
        xMeters: Double,
        zMeters: Double,
    ): Pair<Double, Double> {
        val metersPerLon = METERS_PER_DEG_LON_EQ * cos(Math.toRadians(originLat))
        val lat = originLat - zMeters / METERS_PER_DEG_LAT
        val lon = originLon + xMeters / metersPerLon.coerceAtLeast(1.0)
        return lat to lon
    }

    /**
     * Ray-marches the offline ResortDemGrid between observer and peak to detect whether
     * an intervening ridge blocks the line of sight.
     */
    fun isOccludedByDem(
        observerLat: Double,
        observerLon: Double,
        observerEleM: Double,
        peakLat: Double,
        peakLon: Double,
        peakEleM: Double,
        distanceM: Double,
        demGrid: ResortDemGrid?,
    ): Boolean {
        if (demGrid == null || distanceM < 180.0) return false
        val targetAltDeg = apparentAltitudeDeg(observerEleM, peakEleM, distanceM)
        val steps = 28
        // Stop at 92% of distance so the peak's own summit flank does not self-occlude
        for (i in 2 until steps) {
            val frac = (i.toDouble() / steps) * 0.92
            val sampleDist = distanceM * frac
            val lat = observerLat + (peakLat - observerLat) * frac
            val lon = observerLon + (peakLon - observerLon) * frac
            val terrainH = demGrid.sampleElevationMeters(lat, lon) ?: continue
            // Allow 18m tolerance for DEM quantization & standing height
            val ridgeAlt = apparentAltitudeDeg(observerEleM, terrainH - 18.0, sampleDist)
            if (ridgeAlt > targetAltDeg + 0.35) {
                return true
            }
        }
        return false
    }

    /**
     * Projects visible peaks into normalized screen coordinates and resolves vertical label collisions.
     */
    fun projectPeaks(
        peaks: List<ArPeak>,
        pose: ObserverPose,
        maxDistanceKm: Double = 80.0,
        demGrid: ResortDemGrid? = null,
        includeOccluded: Boolean = true,
        maxLabels: Int = 22,
    ): List<ProjectedPeak> {
        val maxDistM = maxDistanceKm * 1000.0
        val halfH = pose.hfovDeg * 0.52
        val halfV = pose.vfovDeg * 0.58

        val raw = ArrayList<ProjectedPeak>()
        for (pk in peaks) {
            val (distM, azDeg) = distanceAndBearing(pose.lat, pose.lon, pk.lat, pk.lon)
            if (distM < 120.0 || distM > maxDistM) continue

            val dAz = signedAngleDeltaDeg(azDeg, pose.azimuthDeg)
            if (abs(dAz) > halfH) continue

            val altDeg = apparentAltitudeDeg(pose.elevationM, pk.elevationM, distM)
            val dAlt = altDeg - pose.pitchDeg
            if (abs(dAlt) > halfV) continue

            val occluded = isOccludedByDem(
                observerLat = pose.lat,
                observerLon = pose.lon,
                observerEleM = pose.elevationM,
                peakLat = pk.lat,
                peakLon = pk.lon,
                peakEleM = pk.elevationM,
                distanceM = distM,
                demGrid = demGrid,
            )
            if (occluded && !includeOccluded) continue

            val sx = (0.5 + dAz / pose.hfovDeg).toFloat()
            val sy = (0.5 - dAlt / pose.vfovDeg).toFloat()

            raw.add(
                ProjectedPeak(
                    peak = pk,
                    azimuthDeg = azDeg,
                    altitudeDeg = altDeg,
                    distanceM = distM,
                    occluded = occluded,
                    screenX = sx,
                    screenY = sy,
                    labelY = (sy - 0.06f).coerceIn(0.16f, 0.78f),
                ),
            )
        }

        // Prioritize visible + prominent (high elevation & closer) peaks
        raw.sortWith(
            compareBy<ProjectedPeak> { it.occluded }
                .thenByDescending { it.peak.elevationM - it.distanceM * 0.015 },
        )

        val kept = raw.take(maxLabels).toMutableList()

        // Greedy vertical collision resolution within safe HUD band [0.16..0.78],
        // trying upward offsets first and falling back to downward stagger if top is full.
        val placed = ArrayList<ProjectedPeak>(kept.size)
        for (item in kept) {
            val hasClash: (Float) -> Boolean = { candidateY ->
                placed.any { other ->
                    abs(other.screenX - item.screenX) < 0.21f && abs(other.labelY - candidateY) < 0.072f
                }
            }
            var chosenY = item.labelY.coerceIn(0.16f, 0.78f)
            if (hasClash(chosenY)) {
                var resolved = false
                for (step in 1..6) {
                    val up = chosenY - step * 0.076f
                    if (up >= 0.16f && !hasClash(up)) {
                        chosenY = up
                        resolved = true
                        break
                    }
                }
                if (!resolved) {
                    for (step in 1..6) {
                        val down = chosenY + step * 0.076f
                        if (down <= 0.78f && !hasClash(down)) {
                            chosenY = down
                            resolved = true
                            break
                        }
                    }
                }
                if (!resolved) {
                    chosenY = (chosenY - 0.076f).coerceIn(0.16f, 0.78f)
                }
            }
            placed.add(item.copy(labelY = chosenY))
        }
        return placed
    }

    /**
     * Computes center-cropped horizontal and vertical camera FOV (degrees) from physical sensor
     * dimensions, focal length, viewport size, and relative sensor-to-display rotation.
     */
    fun computeOpticalFovDeg(
        sensorWidthMm: Double,
        sensorHeightMm: Double,
        focalLengthMm: Double,
        viewWidth: Int,
        viewHeight: Int,
        relativeRotationDeg: Int,
    ): Pair<Double, Double> {
        if (sensorWidthMm <= 0.0 || sensorHeightMm <= 0.0 || focalLengthMm <= 0.0 ||
            viewWidth <= 0 || viewHeight <= 0
        ) {
            return fallbackFovForViewport(viewWidth, viewHeight)
        }
        val normRot = ((relativeRotationDeg % 360) + 360) % 360
        val swapped = normRot == 90 || normRot == 270
        val dispSensorW = if (swapped) sensorHeightMm else sensorWidthMm
        val dispSensorH = if (swapped) sensorWidthMm else sensorHeightMm

        val tanHalfH = dispSensorW / (2.0 * focalLengthMm)
        val tanHalfV = dispSensorH / (2.0 * focalLengthMm)

        val bufAspect = dispSensorW / dispSensorH
        val viewAspect = viewWidth.toDouble() / viewHeight.toDouble()

        val croppedTanH: Double
        val croppedTanV: Double
        if (viewAspect < bufAspect) {
            // Viewport is taller/narrower than sensor buffer -> center-crop horizontally
            croppedTanH = tanHalfH * (viewAspect / bufAspect)
            croppedTanV = tanHalfV
        } else {
            // Viewport is wider than sensor buffer -> center-crop vertically
            croppedTanH = tanHalfH
            croppedTanV = tanHalfV * (bufAspect / viewAspect)
        }

        val hfov = Math.toDegrees(2.0 * atan(croppedTanH)).coerceIn(25.0, 100.0)
        val vfov = Math.toDegrees(2.0 * atan(croppedTanV)).coerceIn(25.0, 100.0)
        return hfov to vfov
    }

    /** Aspect-consistent default FOV for sky-silhouette fallback when camera is unavailable. */
    fun fallbackFovForViewport(viewWidth: Int, viewHeight: Int): Pair<Double, Double> {
        if (viewWidth <= 0 || viewHeight <= 0) return 54.0 to 70.0
        val aspect = viewWidth.toDouble() / viewHeight.toDouble()
        val hfov = if (aspect < 1.0) 52.0 else 68.0
        val tanHalfV = tan(Math.toRadians(hfov * 0.5)) / aspect
        val vfov = Math.toDegrees(2.0 * atan(tanHalfV)).coerceIn(32.0, 88.0)
        return hfov to vfov
    }

    /**
     * Computes a horizon ridge silhouette across the current camera horizontal FOV
     * by ray-marching the offline ResortDemGrid.
     */
    fun computeHorizonProfile(
        pose: ObserverPose,
        demGrid: ResortDemGrid?,
        sampleCount: Int = 48,
    ): List<HorizonSample> {
        if (demGrid == null || sampleCount < 4) return emptyList()
        val metersPerLon = METERS_PER_DEG_LON_EQ * cos(Math.toRadians(pose.lat))
        val out = ArrayList<HorizonSample>(sampleCount)

        for (i in 0 until sampleCount) {
            val frac = i.toDouble() / (sampleCount - 1)
            val dAz = (frac - 0.5) * pose.hfovDeg
            val azDeg = normalizeAzimuth(pose.azimuthDeg + dAz)
            val azRad = Math.toRadians(azDeg)
            val sinAz = sin(azRad)
            val cosAz = cos(azRad)

            var maxAlt = -18.0
            var dist = 140.0
            for (step in 0 until 26) {
                val dNorth = cosAz * dist
                val dEast = sinAz * dist
                val lat = pose.lat + dNorth / METERS_PER_DEG_LAT
                val lon = pose.lon + dEast / metersPerLon.coerceAtLeast(1.0)
                val h = demGrid.sampleElevationMeters(lat, lon)
                if (h != null) {
                    val alt = apparentAltitudeDeg(pose.elevationM, h, dist)
                    if (alt > maxAlt) maxAlt = alt
                }
                dist = dist * 1.24 + 90.0
                if (dist > 30_000.0) break
            }

            val sx = frac.toFloat()
            val sy = (0.5 - (maxAlt - pose.pitchDeg) / pose.vfovDeg).toFloat()
            out.add(HorizonSample(azDeg, maxAlt, sx, sy))
        }
        return out
    }

    fun compassCardinal(azimuthDeg: Double): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = ((normalizeAzimuth(azimuthDeg) + 22.5) / 45.0).toInt() % 8
        return dirs[idx]
    }
}
