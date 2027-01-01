package app.skiresort3d.data.io

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.model.RouteWaypoint
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

data class ParsedGpxRoute(
    val title: String?,
    val activityTypeHint: String?,
    val waypoints: List<RouteWaypoint>,
)

object RouteGpxSerializer {

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun formatIsoUtc(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.SECONDS).toString()

    private fun newSafeDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }

    fun toGpx11Xml(route: RouteEntity, waypoints: List<RouteWaypoint>): String {
        val sb = StringBuilder(waypoints.size * 128 + 512)
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append(
            """<gpx version="1.1" creator="3D Ski Resort Android" xmlns="http://www.topografix.com/GPX/1/1">""",
        ).append('\n')
        sb.append("  <metadata>\n")
        sb.append("    <name>").append(escapeXml(route.title)).append("</name>\n")
        sb.append("    <time>").append(formatIsoUtc(route.updatedAtMs)).append("</time>\n")
        sb.append("  </metadata>\n")

        // Write <rte> sequence for route planners and <trk> for broad viewer compatibility (Spec §10)
        sb.append("  <rte>\n")
        sb.append("    <name>").append(escapeXml(route.title)).append("</name>\n")
        sb.append("    <type>").append(escapeXml(route.activityType)).append("</type>\n")
        val validWaypoints = waypoints.filter { it.lat.isFinite() && it.lon.isFinite() }
        validWaypoints.forEachIndexed { idx, wp ->
            sb.append(String.format(Locale.US, """    <rtept lat="%.7f" lon="%.7f">""", wp.lat, wp.lon))
            if (wp.ele.isFinite()) {
                sb.append(String.format(Locale.US, "<ele>%.1f</ele>", wp.ele))
            }
            val name = wp.name.ifBlank { "P${idx + 1}" }
            sb.append("<name>").append(escapeXml(name)).append("</name>")
            if (wp.note.isNotBlank()) {
                sb.append("<desc>").append(escapeXml(wp.note)).append("</desc>")
            }
            sb.append("</rtept>\n")
        }
        sb.append("  </rte>\n")

        if (validWaypoints.size >= 2) {
            sb.append("  <trk>\n")
            sb.append("    <name>").append(escapeXml(route.title)).append("</name>\n")
            sb.append("    <type>").append(escapeXml(route.activityType)).append("</type>\n")
            sb.append("    <trkseg>\n")
            validWaypoints.forEach { wp ->
                sb.append(String.format(Locale.US, """      <trkpt lat="%.7f" lon="%.7f">""", wp.lat, wp.lon))
                if (wp.ele.isFinite()) {
                    sb.append(String.format(Locale.US, "<ele>%.1f</ele>", wp.ele))
                }
                sb.append("</trkpt>\n")
            }
            sb.append("    </trkseg>\n  </trk>\n")
        }

        sb.append("</gpx>\n")
        return sb.toString()
    }

    fun parseGpxRoute(bytes: ByteArray): ParsedGpxRoute {
        val doc = newSafeDocumentBuilderFactory()
            .newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        val root = doc.documentElement
        root.normalize()

        val metaEl = root.firstChildElement("metadata")
        val rteEl = root.firstChildElement("rte")
        val trkEl = root.firstChildElement("trk")

        val title = metaEl?.directChildText("name")
            ?: rteEl?.directChildText("name")
            ?: trkEl?.directChildText("name")
            ?: root.directChildText("name")
            ?: doc.getElementsByTagName("name").let { nodes ->
                if (nodes.length > 0) nodes.item(0).textContent?.trim()?.takeIf { it.isNotEmpty() } else null
            }

        val rawType = (
            rteEl?.directChildText("type")
                ?: trkEl?.directChildText("type")
                ?: metaEl?.directChildText("type")
                ?: doc.getElementsByTagName("type").let { nodes ->
                    if (nodes.length > 0) nodes.item(0).textContent?.trim() else null
                }
            )?.lowercase(Locale.ROOT)
        val typeHint = when {
            rawType == null -> null
            rawType.contains("ski") -> "ski"
            rawType.contains("hike") || rawType.contains("walk") -> "hike"
            else -> null
        }

        val wps = mutableListOf<RouteWaypoint>()
        val rtePts = doc.getElementsByTagName("rtept")
        val sourceNodes = if (rtePts.length > 0) rtePts else doc.getElementsByTagName("trkpt")
        for (i in 0 until sourceNodes.length) {
            val el = sourceNodes.item(i) as? Element ?: continue
            val lat = el.getAttribute("lat").toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: continue
            val lon = el.getAttribute("lon").toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: continue
            val ele = el.directChildText("ele")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            val name = el.directChildText("name") ?: "P${i + 1}"
            val desc = el.directChildText("desc").orEmpty()
            wps += RouteWaypoint(
                id = UUID.randomUUID().toString(),
                lat = lat,
                lon = lon,
                ele = ele,
                name = name,
                note = desc,
            )
        }
        return ParsedGpxRoute(title = title, activityTypeHint = typeHint, waypoints = wps)
    }

    private fun Element.firstChildElement(tag: String): Element? {
        var child: Node? = firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE && child.nodeName.equals(tag, ignoreCase = true)) {
                return child as Element
            }
            child = child.nextSibling
        }
        return null
    }

    private fun Element.directChildText(tag: String): String? =
        firstChildElement(tag)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

    fun exportAndShare(context: Context, route: RouteEntity, waypoints: List<RouteWaypoint>): Boolean {
        return runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safe = route.title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fff_-]+"), "_").take(40)
                .ifBlank { "route_${route.id.take(8)}" }
            val file = File(dir, "$safe.gpx")
            file.writeText(toGpx11Xml(route, waypoints), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, route.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, route.title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }
}
