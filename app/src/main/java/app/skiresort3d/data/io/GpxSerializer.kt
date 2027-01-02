package app.skiresort3d.data.io

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.model.RecordCategory
import app.skiresort3d.data.model.RecordOrganizer
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

object GpxSerializer {
    const val SKI3D_NS = "https://skiresort3d.app/gpx/1"

    private fun formatIsoUtc(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.SECONDS).toString()

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    fun sanitizeFileSegment(raw: String, maxLen: Int = 36): String = raw
        .trim()
        .replace(Regex("[^a-zA-Z0-9\\u3040-\\u30ff\\u3400-\\u9fff_-]+"), "_")
        .trim('_')
        .take(maxLen)

    fun buildStructuredFileName(
        track: TrackEntity,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateStr = RecordOrganizer.dateKey(track.startedAtMs, zoneId)
        val cat = RecordOrganizer.effectiveCategory(track)
        val catLabel = if (cat == RecordCategory.RESORT_3D) "3D雪場" else "探索登山"
        val locPart = track.locationLabel?.let { sanitizeFileSegment(it, 24) }.orEmpty()
        val titlePart = sanitizeFileSegment(track.title, 32)
        val tail = when {
            locPart.isNotEmpty() && titlePart.isNotEmpty() && !titlePart.contains(locPart) -> "${locPart}_${titlePart}"
            titlePart.isNotEmpty() -> titlePart
            locPart.isNotEmpty() -> locPart
            else -> "track_${track.id.take(8)}"
        }
        return "${dateStr}_${catLabel}_${tail}.gpx"
    }

    fun toGpx11Xml(track: TrackEntity, points: List<TrackPointEntity>): String {
        val effectiveCat = RecordOrganizer.effectiveCategory(track)
        val sb = StringBuilder(points.size * 96 + 768)
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append(
            """<gpx version="1.1" creator="3D Ski Resort Android" xmlns="http://www.topografix.com/GPX/1/1" xmlns:ski3d="$SKI3D_NS">""",
        ).append('\n')
        sb.append("  <metadata>\n")
        sb.append("    <name>").append(escapeXml(track.title)).append("</name>\n")
        sb.append("    <time>").append(formatIsoUtc(track.startedAtMs)).append("</time>\n")
        sb.append("    <extensions>\n")
        sb.append("      <ski3d:category>").append(escapeXml(effectiveCat)).append("</ski3d:category>\n")
        sb.append("      <ski3d:activityType>").append(escapeXml(track.activityType)).append("</ski3d:activityType>\n")
        track.resortId?.takeIf { it.isNotBlank() }?.let {
            sb.append("      <ski3d:resortId>").append(escapeXml(it)).append("</ski3d:resortId>\n")
        }
        track.regionName?.takeIf { it.isNotBlank() }?.let {
            sb.append("      <ski3d:regionName>").append(escapeXml(it)).append("</ski3d:regionName>\n")
        }
        track.locationLabel?.takeIf { it.isNotBlank() }?.let {
            sb.append("      <ski3d:locationLabel>").append(escapeXml(it)).append("</ski3d:locationLabel>\n")
        }
        track.notes?.takeIf { it.isNotBlank() }?.let {
            sb.append("      <ski3d:notes>").append(escapeXml(it)).append("</ski3d:notes>\n")
        }
        if (track.isStarred) {
            sb.append("      <ski3d:starred>true</ski3d:starred>\n")
        }
        sb.append("    </extensions>\n")
        sb.append("  </metadata>\n")
        sb.append("  <trk>\n")
        sb.append("    <name>").append(escapeXml(track.title)).append("</name>\n")
        sb.append("    <type>").append(escapeXml(track.activityType)).append("</type>\n")

        if (points.isNotEmpty()) {
            sb.append("    <trkseg>\n")
            points.forEachIndexed { idx, pt ->
                if (idx > 0 && pt.isPauseResumeBreak) {
                    sb.append("    </trkseg>\n    <trkseg>\n")
                }
                sb.append(
                    String.format(Locale.US, """      <trkpt lat="%.7f" lon="%.7f">""", pt.lat, pt.lon),
                )
                val ele = pt.filteredEleM ?: pt.rawEleM
                if (ele != null && ele.isFinite()) {
                    sb.append(String.format(Locale.US, "<ele>%.1f</ele>", ele))
                }
                sb.append("<time>").append(formatIsoUtc(pt.timestampMs)).append("</time>")
                sb.append("</trkpt>\n")
            }
            sb.append("    </trkseg>\n")
        }

        sb.append("  </trk>\n</gpx>\n")
        return sb.toString()
    }

    fun exportAndShare(context: Context, track: TrackEntity, points: List<TrackPointEntity>): Boolean {
        return runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val fileName = buildStructuredFileName(track)
            val file = File(exportDir, fileName)
            file.writeText(toGpx11Xml(track, points), Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, track.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, track.title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }
}
