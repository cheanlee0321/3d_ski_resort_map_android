package app.skiresort3d.data.io

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordOrganizer
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.model.RouteWaypoint
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports batches of GPX tracks and/or routes into a structured ZIP archive organized by:
 *   - 3D雪場/<season>/<region_location>/<date>_<title>.gpx
 *   - 探索登山規劃/<year>/<region_location>/<date>_<title>.gpx
 */
object GpxBatchZipExporter {

    private fun buildPlaceFolder(regionName: String?, locationLabel: String?): String {
        val reg = regionName?.let { GpxSerializer.sanitizeFileSegment(it, 20) }.orEmpty()
        val loc = locationLabel?.let { GpxSerializer.sanitizeFileSegment(it, 28) }.orEmpty()
        return when {
            reg.isNotEmpty() && loc.isNotEmpty() && reg != loc -> "${reg}_${loc}"
            loc.isNotEmpty() -> loc
            reg.isNotEmpty() -> reg
            else -> "未分類地點"
        }
    }

    fun buildTrackZipEntryPath(
        track: TrackEntity,
        zoneId: ZoneId = ZoneId.systemDefault(),
        resortMap: Map<String, ResortItem> = emptyMap(),
    ): String {
        val cat = RecordOrganizer.effectiveCategory(track)
        val dateStr = RecordOrganizer.dateKey(track.startedAtMs, zoneId)
        val fallbackResort = track.resortId?.let { resortMap[it] }
        val effectiveRegion = track.regionName?.takeIf { it.isNotBlank() } ?: fallbackResort?.regionName
        val effectiveLoc = track.locationLabel?.takeIf { it.isNotBlank() } ?: fallbackResort?.nameZh
        val placeFolder = buildPlaceFolder(effectiveRegion, effectiveLoc)
        val titleSeg = GpxSerializer.sanitizeFileSegment(track.title, 36).ifBlank { "track_${track.id.take(8)}" }
        val fileName = "${dateStr}_${titleSeg}.gpx"
        return if (cat == RecordCategory.RESORT_3D) {
            val seasonFolder = RecordOrganizer.seasonKey(track.startedAtMs, zoneId).replace('/', '-')
            "3D雪場/$seasonFolder/$placeFolder/$fileName"
        } else {
            val yearFolder = RecordOrganizer.yearKey(track.startedAtMs, zoneId)
            "探索登山規劃/$yearFolder/$placeFolder/$fileName"
        }
    }

    fun buildRouteZipEntryPath(
        route: RouteEntity,
        zoneId: ZoneId = ZoneId.systemDefault(),
        resortMap: Map<String, ResortItem> = emptyMap(),
    ): String {
        val cat = RecordOrganizer.effectiveCategory(route)
        val dateStr = RecordOrganizer.dateKey(route.updatedAtMs, zoneId)
        val fallbackResort = route.resortId?.let { resortMap[it] }
        val effectiveRegion = route.regionName?.takeIf { it.isNotBlank() } ?: fallbackResort?.regionName
        val effectiveLoc = route.locationLabel?.takeIf { it.isNotBlank() } ?: fallbackResort?.nameZh
        val placeFolder = buildPlaceFolder(effectiveRegion, effectiveLoc)
        val titleSeg = GpxSerializer.sanitizeFileSegment(route.title, 36).ifBlank { "route_${route.id.take(8)}" }
        val fileName = "${dateStr}_${titleSeg}.gpx"
        return if (cat == RecordCategory.RESORT_3D) {
            val seasonFolder = RecordOrganizer.seasonKey(route.updatedAtMs, zoneId).replace('/', '-')
            "3D雪場/規劃路線/$seasonFolder/$placeFolder/$fileName"
        } else {
            val yearFolder = RecordOrganizer.yearKey(route.updatedAtMs, zoneId)
            "探索登山規劃/規劃路線/$yearFolder/$placeFolder/$fileName"
        }
    }

    private fun uniqueEntryPath(rawPath: String, usedPaths: MutableSet<String>): String {
        if (usedPaths.add(rawPath)) return rawPath
        val base = rawPath.removeSuffix(".gpx")
        var idx = 2
        while (true) {
            val candidate = "${base}_${idx}.gpx"
            if (usedPaths.add(candidate)) return candidate
            idx++
        }
    }

    fun writeTracksZip(
        items: List<Pair<TrackEntity, List<TrackPointEntity>>>,
        out: OutputStream,
        zoneId: ZoneId = ZoneId.systemDefault(),
        resortMap: Map<String, ResortItem> = emptyMap(),
    ): Int {
        if (items.isEmpty()) return 0
        val used = HashSet<String>()
        var count = 0
        ZipOutputStream(out).use { zos ->
            for ((track, points) in items) {
                val path = uniqueEntryPath(buildTrackZipEntryPath(track, zoneId, resortMap), used)
                val xmlBytes = GpxSerializer.toGpx11Xml(track, points).toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry(path))
                zos.write(xmlBytes)
                zos.closeEntry()
                count++
            }
        }
        return count
    }

    fun writeRoutesZip(
        items: List<Pair<RouteEntity, List<RouteWaypoint>>>,
        out: OutputStream,
        zoneId: ZoneId = ZoneId.systemDefault(),
        resortMap: Map<String, ResortItem> = emptyMap(),
    ): Int {
        if (items.isEmpty()) return 0
        val used = HashSet<String>()
        var count = 0
        ZipOutputStream(out).use { zos ->
            for ((route, waypoints) in items) {
                val path = uniqueEntryPath(buildRouteZipEntryPath(route, zoneId, resortMap), used)
                val xmlBytes = RouteGpxSerializer.toGpx11Xml(route, waypoints).toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry(path))
                zos.write(xmlBytes)
                zos.closeEntry()
                count++
            }
        }
        return count
    }

    fun exportAndShareTracksZip(
        context: Context,
        items: List<Pair<TrackEntity, List<TrackPointEntity>>>,
    ): Boolean {
        if (items.isEmpty()) return false
        return runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val stamp = RecordOrganizer.dateKey(System.currentTimeMillis()).replace("-", "")
            val zipFile = File(dir, "SkiResort3D_Tracks_$stamp.zip")
            FileOutputStream(zipFile).use { fos ->
                writeTracksZip(items, fos)
            }
            shareZipFile(context, zipFile, "GPX Tracks Backup ($stamp)")
        }.getOrDefault(false)
    }

    fun exportAndShareRoutesZip(
        context: Context,
        items: List<Pair<RouteEntity, List<RouteWaypoint>>>,
    ): Boolean {
        if (items.isEmpty()) return false
        return runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val stamp = RecordOrganizer.dateKey(System.currentTimeMillis()).replace("-", "")
            val zipFile = File(dir, "SkiResort3D_Routes_$stamp.zip")
            FileOutputStream(zipFile).use { fos ->
                writeRoutesZip(items, fos)
            }
            shareZipFile(context, zipFile, "GPX Routes Backup ($stamp)")
        }.getOrDefault(false)
    }

    private fun shareZipFile(context: Context, file: File, subject: String): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, subject).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        return true
    }
}
