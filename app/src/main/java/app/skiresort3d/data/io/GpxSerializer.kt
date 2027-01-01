package app.skiresort3d.data.io

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

object GpxSerializer {

    private fun formatIsoUtc(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.SECONDS).toString()

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    fun toGpx11Xml(track: TrackEntity, points: List<TrackPointEntity>): String {
        val sb = StringBuilder(points.size * 96 + 512)
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append(
            """<gpx version="1.1" creator="3D Ski Resort Android" xmlns="http://www.topografix.com/GPX/1/1">""",
        ).append('\n')
        sb.append("  <metadata>\n")
        sb.append("    <name>").append(escapeXml(track.title)).append("</name>\n")
        sb.append("    <time>").append(formatIsoUtc(track.startedAtMs)).append("</time>\n")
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
            val safeName = track.title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fff_-]+"), "_").take(40)
                .ifBlank { "track_${track.id.take(8)}" }
            val file = File(exportDir, "$safeName.gpx")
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
