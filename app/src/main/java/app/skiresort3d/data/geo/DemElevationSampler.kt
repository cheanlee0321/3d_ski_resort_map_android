package app.skiresort3d.data.geo

import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.repository.PackRepository
import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.floor

private const val METERS_PER_DEG_LAT = 110_950.0
private const val METERS_PER_DEG_LON_EQ = 111_320.0

data class HeightGrid(
    val data: ShortArray, // unsigned 16-bit heights stored in Short; read via `.toInt() and 0xFFFF`
    val width: Int,
    val height: Int,
    val minX: Double,
    val maxX: Double,
    val minZ: Double,
    val maxZ: Double,
    val scaleToMeters: Double = 0.1,
) {
    fun sampleBilinear(x: Double, z: Double): Double? {
        if (!(x >= minX && x <= maxX && z >= minZ && z <= maxZ)) return null
        if (width < 2 || height < 2 || maxX <= minX || maxZ <= minZ) return null

        val fx = ((x - minX) / (maxX - minX)) * (width - 1)
        val fz = ((z - minZ) / (maxZ - minZ)) * (height - 1)

        val c0 = floor(fx).toInt().coerceIn(0, width - 2)
        val r0 = floor(fz).toInt().coerceIn(0, height - 2)
        val tx = fx - c0
        val tz = fz - r0

        val h00 = data[r0 * width + c0].toInt() and 0xFFFF
        val h10 = data[r0 * width + (c0 + 1)].toInt() and 0xFFFF
        val h01 = data[(r0 + 1) * width + c0].toInt() and 0xFFFF
        val h11 = data[(r0 + 1) * width + (c0 + 1)].toInt() and 0xFFFF

        val top = h00 + (h10 - h00) * tx
        val bot = h01 + (h11 - h01) * tx
        return (top + (bot - top) * tz) * scaleToMeters
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HeightGrid) return false
        return width == other.width && height == other.height &&
            minX == other.minX && maxX == other.maxX &&
            minZ == other.minZ && maxZ == other.maxZ &&
            scaleToMeters == other.scaleToMeters && data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

/**
 * Pure Kotlin port of src/core/projection.ts + src/core/heightSampler.ts.
 */
class ResortDemGrid(
    val resortId: String,
    val originLat: Double,
    val originLon: Double,
    val near: HeightGrid,
    val far: HeightGrid? = null,
) {
    private val metersPerDegLon = METERS_PER_DEG_LON_EQ * cos(Math.toRadians(originLat))

    fun latLonToWorld(lat: Double, lon: Double): Pair<Double, Double> {
        val x = (lon - originLon) * metersPerDegLon
        val z = (originLat - lat) * METERS_PER_DEG_LAT
        return x to z
    }

    fun isInsideNear(lat: Double, lon: Double): Boolean {
        val x = (lon - originLon) * metersPerDegLon
        val z = (originLat - lat) * METERS_PER_DEG_LAT
        return x in near.minX..near.maxX && z in near.minZ..near.maxZ
    }

    fun sampleElevationMeters(lat: Double, lon: Double): Double? {
        val x = (lon - originLon) * metersPerDegLon
        val z = (originLat - lat) * METERS_PER_DEG_LAT
        near.sampleBilinear(x, z)?.let { return it }
        far?.sampleBilinear(x, z)?.let { return it }
        return null
    }

    companion object {
        fun parseUint16LittleEndian(
            bytes: ByteArray,
            width: Int,
            height: Int,
            radiusMeters: Double,
            scaleToMeters: Double = 0.1,
        ): HeightGrid? {
            if (width < 2 || height < 2) return null
            if (!radiusMeters.isFinite() || radiusMeters <= 0.0 || !scaleToMeters.isFinite()) return null
            val expected = width.toLong() * height.toLong() * 2L
            if (expected <= 0L || expected > Int.MAX_VALUE.toLong() || bytes.size.toLong() != expected) return null
            val shorts = ShortArray(width * height)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            return HeightGrid(
                data = shorts,
                width = width,
                height = height,
                minX = -radiusMeters,
                maxX = radiusMeters,
                minZ = -radiusMeters,
                maxZ = radiusMeters,
                scaleToMeters = scaleToMeters,
            )
        }
    }
}

class DemElevationSampler(
    private val packRepository: PackRepository,
) {
    private data class NearBoundsMeta(
        val originLat: Double,
        val originLon: Double,
        val metersPerDegLon: Double,
        val nearRadius: Double,
        val packStamp: Long,
    ) {
        fun contains(lat: Double, lon: Double): Boolean {
            val x = (lon - originLon) * metersPerDegLon
            val z = (originLat - lat) * METERS_PER_DEG_LAT
            return x in -nearRadius..nearRadius && z in -nearRadius..nearRadius
        }
    }

    @Volatile
    private var cachedGrid: ResortDemGrid? = null

    @Volatile
    private var cachedPackStamp: Long = -1L

    private val boundsCache = HashMap<String, NearBoundsMeta>()

    fun clearCache(resortId: String? = null) {
        synchronized(this) {
            if (resortId == null || cachedGrid?.resortId == resortId) {
                cachedGrid = null
                cachedPackStamp = -1L
            }
            if (resortId == null) {
                boundsCache.clear()
            } else {
                boundsCache.remove(resortId)
            }
        }
    }

    /**
     * Fast bounds check using only cached grid or lightweight manifest.json metadata
     * (avoids reading 1 MB of binary near.bin/far.bin just to check waypoint coordinates).
     */
    fun areWaypointsInsideNear(resortId: String, waypoints: List<RouteWaypoint>): Boolean {
        if (waypoints.isEmpty()) return true
        val stamp = currentPackStamp(resortId)
        cachedGrid?.let { grid ->
            if (grid.resortId == resortId && cachedPackStamp == stamp) {
                return waypoints.all { grid.isInsideNear(it.lat, it.lon) }
            }
        }
        val meta = synchronized(this) {
            val existing = boundsCache[resortId]
            if (existing != null && existing.packStamp == stamp) {
                existing
            } else {
                readNearBoundsMeta(resortId, stamp)?.also { boundsCache[resortId] = it }
            }
        } ?: return true
        return waypoints.all { meta.contains(it.lat, it.lon) }
    }

    private fun readNearBoundsMeta(resortId: String, stamp: Long): NearBoundsMeta? {
        val manifestText = packRepository.openPackAsset(resortId, "manifest.json")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return null
        val manifest = runCatching { JSONObject(manifestText) }.getOrNull() ?: return null
        val origin = manifest.optJSONObject("origin") ?: return null
        val originLat = origin.optDouble("lat", Double.NaN)
        val originLon = origin.optDouble("lon", Double.NaN)
        if (!originLat.isFinite() || !originLon.isFinite()) return null
        val nearRadius = manifest.optJSONObject("terrain")
            ?.optJSONObject("heightmap")
            ?.optDouble("radius", 4096.0)
            ?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return NearBoundsMeta(
            originLat = originLat,
            originLon = originLon,
            metersPerDegLon = METERS_PER_DEG_LON_EQ * cos(Math.toRadians(originLat)),
            nearRadius = nearRadius,
            packStamp = stamp,
        )
    }

    private fun currentPackStamp(resortId: String): Long {
        val nearFile = java.io.File(packRepository.downloadedPackDir(resortId), "near.bin")
        return if (nearFile.isFile) nearFile.lastModified() else 0L
    }

    fun loadGrid(resortId: String): ResortDemGrid? {
        val stamp = currentPackStamp(resortId)
        cachedGrid?.let { if (it.resortId == resortId && cachedPackStamp == stamp) return it }
        synchronized(this) {
            val freshStamp = currentPackStamp(resortId)
            cachedGrid?.let { if (it.resortId == resortId && cachedPackStamp == freshStamp) return it }
            val grid = readGridFromAssets(resortId)
            if (grid != null) {
                cachedGrid = grid
                cachedPackStamp = freshStamp
            }
            return grid
        }
    }

    private fun readGridFromAssets(resortId: String): ResortDemGrid? {
        val manifestText = packRepository.openPackAsset(resortId, "manifest.json")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: return null
        val manifest = runCatching { JSONObject(manifestText) }.getOrNull() ?: return null
        val origin = manifest.optJSONObject("origin") ?: return null
        val originLat = origin.optDouble("lat", Double.NaN)
        val originLon = origin.optDouble("lon", Double.NaN)
        if (!originLat.isFinite() || !originLon.isFinite()) return null

        val terrain = manifest.optJSONObject("terrain") ?: return null
        val hm = terrain.optJSONObject("heightmap") ?: return null
        val nearUrl = hm.optString("url", "near.bin")
        val nearW = hm.optInt("width", 513)
        val nearH = hm.optInt("height", 513)
        val nearRadius = hm.optDouble("radius", 4096.0)

        val nearBytes = readAssetBytes(packRepository.openPackAsset(resortId, nearUrl)) ?: return null
        val nearGrid = ResortDemGrid.parseUint16LittleEndian(
            bytes = nearBytes,
            width = nearW,
            height = nearH,
            radiusMeters = nearRadius,
        ) ?: return null

        val farGrid = terrain.optJSONObject("backdrop")?.let { backdrop ->
            val farUrl = backdrop.optString("heightmapUrl", "")
            val farW = backdrop.optInt("width", 513)
            val farRadius = backdrop.optDouble("radius", 32000.0)
            if (farUrl.isNotBlank()) {
                readAssetBytes(packRepository.openPackAsset(resortId, farUrl))?.let { farBytes ->
                    ResortDemGrid.parseUint16LittleEndian(
                        bytes = farBytes,
                        width = farW,
                        height = farW,
                        radiusMeters = farRadius,
                    )
                }
            } else {
                null
            }
        }

        return ResortDemGrid(
            resortId = resortId,
            originLat = originLat,
            originLon = originLon,
            near = nearGrid,
            far = farGrid,
        )
    }

    private fun readAssetBytes(stream: InputStream?): ByteArray? =
        stream?.use { it.readBytes() }

    companion object {
        const val RESORT_MATCH_RADIUS_KM = 4.5

        fun findContainingResort(
            lat: Double,
            lon: Double,
            resorts: List<ResortItem>,
            radiusKm: Double = RESORT_MATCH_RADIUS_KM,
        ): ResortItem? {
            val nearest = GeoUtils.findNearestResorts(lat, lon, resorts, limit = 1).firstOrNull()
            return if (nearest != null && nearest.distanceKm <= radiusKm) nearest.resort else null
        }
    }
}
