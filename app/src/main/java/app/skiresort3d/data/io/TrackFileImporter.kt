package app.skiresort3d.data.io

import app.skiresort3d.data.db.TrackPointEntity
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

data class ParsedTrackFile(
    val title: String?,
    val activityTypeHint: String?, // "ski" | "hike" | null
    val points: List<TrackPointEntity>,
    val categoryHint: String? = null, // "resort3d" | "explore" | null
    val resortIdHint: String? = null,
    val regionNameHint: String? = null,
    val locationLabelHint: String? = null,
    val notesHint: String? = null,
    val isStarredHint: Boolean = false,
)

/**
 * Pure Kotlin GPX 1.1, TCX, and binary FIT parser (Spec §4).
 * Uses JDK DOM parser (instead of Android XmlPullParser) so it runs directly inside JVM unit tests!
 */
object TrackFileImporter {
    private const val FIT_EPOCH_OFFSET_SEC = 631_065_600L // 1989-12-31T00:00:00Z -> 1970-01-01
    private const val SEMICIRCLE_TO_DEG = 180.0 / 2_147_483_648.0 // 180 / 2^31

    fun parse(
        bytes: ByteArray,
        fileName: String? = null,
        fallbackTrackId: String = "imported",
    ): ParsedTrackFile {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        return when {
            ext == "fit" || isFitMagic(bytes) -> parseFit(bytes, fallbackTrackId)
            ext == "tcx" || looksLikeTcx(bytes) -> parseTcx(ByteArrayInputStream(bytes), fallbackTrackId)
            else -> parseGpx(ByteArrayInputStream(bytes), fallbackTrackId)
        }
    }

    private fun isFitMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return bytes[8] == '.'.code.toByte() &&
            bytes[9] == 'F'.code.toByte() &&
            bytes[10] == 'I'.code.toByte() &&
            bytes[11] == 'T'.code.toByte()
    }

    private fun looksLikeTcx(bytes: ByteArray): Boolean {
        val head = bytes.copyOfRange(0, minOf(bytes.size, 600)).toString(Charsets.UTF_8)
        return head.contains("TrainingCenterDatabase", ignoreCase = true)
    }

    private fun newSafeDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }

    fun parseGpx(input: InputStream, trackId: String = "imported"): ParsedTrackFile {
        val doc = newSafeDocumentBuilderFactory()
            .newDocumentBuilder().parse(input)
        val root = doc.documentElement
        root.normalize()

        val metaEl = root.firstChildElement("metadata")
        val extEl = metaEl?.firstChildElement("extensions")
        val trkEl = root.firstChildElement("trk")
        val rteEl = root.firstChildElement("rte")

        val title = metaEl?.directChildText("name")
            ?: trkEl?.directChildText("name")
            ?: rteEl?.directChildText("name")
            ?: root.directChildText("name")
            ?: doc.getElementsByTagName("name").let { nodes ->
                if (nodes.length > 0) nodes.item(0).textContent?.trim()?.takeIf { it.isNotEmpty() } else null
            }

        val extCategory = extEl?.extensionText("category")
        val extActivityType = extEl?.extensionText("activityType")
        val extResortId = extEl?.extensionText("resortId")
        val extRegionName = extEl?.extensionText("regionName")
        val extLocationLabel = extEl?.extensionText("locationLabel")
        val extNotes = extEl?.extensionText("notes")
        val extStarred = extEl?.extensionText("starred")?.equals("true", ignoreCase = true) == true

        val rawType = (
            extActivityType
                ?: trkEl?.directChildText("type")
                ?: rteEl?.directChildText("type")
                ?: metaEl?.directChildText("type")
                ?: doc.getElementsByTagName("type").let { nodes ->
                    if (nodes.length > 0) nodes.item(0).textContent?.trim() else null
                }
            )?.lowercase(Locale.ROOT)
        val typeHint = when {
            rawType == null -> null
            rawType.contains("ski") || rawType.contains("snowboard") -> "ski"
            rawType.contains("hike") || rawType.contains("walk") || rawType.contains("trail") -> "hike"
            else -> null
        }

        val points = mutableListOf<TrackPointEntity>()
        val trkSegs = root.elementsByLocalName("trkseg")
        var fallbackEpoch = System.currentTimeMillis() - 600_000L

        if (trkSegs.isNotEmpty()) {
            trkSegs.forEachIndexed { s, segEl ->
                var child: Node? = segEl.firstChild
                var ptIdx = 0
                while (child != null) {
                    val localName = child.nodeName.substringAfter(':', child.nodeName)
                    if (child.nodeType == Node.ELEMENT_NODE && localName.equals("trkpt", ignoreCase = true)) {
                        val el = child as Element
                        val lat = el.getAttribute("lat").toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 }
                        val lon = el.getAttribute("lon").toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 }
                        if (lat != null && lon != null) {
                            val ele = el.directChildText("ele")?.toDoubleOrNull()?.takeIf { it.isFinite() }
                            val tMs = el.directChildText("time")?.let(::parseIsoTimestamp) ?: fallbackEpoch
                            fallbackEpoch = tMs + 1000L
                            points += TrackPointEntity(
                                trackId = trackId,
                                timestampMs = tMs,
                                lat = lat,
                                lon = lon,
                                rawEleM = ele,
                                isPauseResumeBreak = s > 0 && ptIdx == 0,
                            )
                            ptIdx++
                        }
                    }
                    child = child.nextSibling
                }
            }
        } else {
            // Fallback to <rtept>
            val rtePts = root.elementsByLocalName("rtept")
            for (el in rtePts) {
                val lat = el.getAttribute("lat").toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: continue
                val lon = el.getAttribute("lon").toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: continue
                val ele = el.directChildText("ele")?.toDoubleOrNull()?.takeIf { it.isFinite() }
                val tMs = el.directChildText("time")?.let(::parseIsoTimestamp) ?: fallbackEpoch
                fallbackEpoch = tMs + 1000L
                points += TrackPointEntity(
                    trackId = trackId,
                    timestampMs = tMs,
                    lat = lat,
                    lon = lon,
                    rawEleM = ele,
                )
            }
        }

        return ParsedTrackFile(
            title = title,
            activityTypeHint = typeHint,
            points = points.sortedBy { it.timestampMs },
            categoryHint = extCategory,
            resortIdHint = extResortId,
            regionNameHint = extRegionName,
            locationLabelHint = extLocationLabel,
            notesHint = extNotes,
            isStarredHint = extStarred,
        )
    }

    fun parseTcx(input: InputStream, trackId: String = "imported"): ParsedTrackFile {
        val doc = newSafeDocumentBuilderFactory()
            .newDocumentBuilder().parse(input)
        doc.documentElement.normalize()

        var typeHint: String? = null
        val activities = doc.getElementsByTagName("Activity")
        if (activities.length > 0) {
            val sport = (activities.item(0) as? Element)?.getAttribute("Sport")?.lowercase(Locale.ROOT)
            typeHint = when {
                sport == null -> null
                sport.contains("ski") -> "ski"
                sport.contains("hik") || sport.contains("walk") -> "hike"
                else -> null
            }
        }

        val points = mutableListOf<TrackPointEntity>()
        val tpNodes = doc.getElementsByTagName("Trackpoint")
        var fallbackEpoch = System.currentTimeMillis() - 600_000L

        for (i in 0 until tpNodes.length) {
            val tp = tpNodes.item(i) as? Element ?: continue
            val pos = tp.firstChildElement("Position") ?: continue
            val lat = pos.directChildText("LatitudeDegrees")?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: continue
            val lon = pos.directChildText("LongitudeDegrees")?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: continue
            val ele = tp.directChildText("AltitudeMeters")?.toDoubleOrNull()?.takeIf { it.isFinite() }
            val tMs = tp.directChildText("Time")?.let(::parseIsoTimestamp) ?: fallbackEpoch
            fallbackEpoch = tMs + 1000L
            points += TrackPointEntity(
                trackId = trackId,
                timestampMs = tMs,
                lat = lat,
                lon = lon,
                rawEleM = ele,
            )
        }

        return ParsedTrackFile(title = null, activityTypeHint = typeHint, points = points.sortedBy { it.timestampMs })
    }

    private data class FitFieldDef(val num: Int, val size: Int, val baseType: Int)
    private data class FitMsgDef(
        val globalMsgNum: Int,
        val bigEndian: Boolean,
        val fields: List<FitFieldDef>,
        val devFieldBytes: Int,
    ) {
        val payloadSize: Int = fields.sumOf { it.size } + devFieldBytes
    }

    /**
     * Pure Kotlin Garmin/FIT binary parser supporting Definition/Data messages,
     * developer fields, and compressed timestamp headers. Extracts Record messages (global 20).
     */
    fun parseFit(bytes: ByteArray, trackId: String = "imported"): ParsedTrackFile {
        if (bytes.size < 14) return ParsedTrackFile(null, null, emptyList())
        val headerSize = bytes[0].toInt() and 0xFF
        if (headerSize < 12 || headerSize > bytes.size) return ParsedTrackFile(null, null, emptyList())

        val dataSize = readUint32(bytes, 4, bigEndian = false)
        val dataEnd = minOf(bytes.size.toLong(), headerSize.toLong() + dataSize).toInt()
        var pos = headerSize

        val defs = HashMap<Int, FitMsgDef>()
        val points = mutableListOf<TrackPointEntity>()
        var lastTimestampSec = 0L

        while (pos < dataEnd) {
            val recordHeader = bytes[pos++].toInt() and 0xFF
            val isCompressedTs = (recordHeader and 0x80) != 0

            if (isCompressedTs) {
                val localMsgType = (recordHeader shr 5) and 0x03
                val timeOffset = recordHeader and 0x1F
                val def = defs[localMsgType] ?: break
                val newTs = (lastTimestampSec and 0xFFFFFFE0L) + timeOffset
                lastTimestampSec = if (newTs < lastTimestampSec) newTs + 32L else newTs
                val payloadEnd = pos + def.payloadSize
                if (payloadEnd > dataEnd) break
                if (def.globalMsgNum == 20) {
                    parseFitRecord(bytes, pos, def, lastTimestampSec, trackId)?.let { points += it }
                }
                pos = payloadEnd
                continue
            }

            val isDefinition = (recordHeader and 0x40) != 0
            val hasDevFields = (recordHeader and 0x20) != 0
            val localMsgType = recordHeader and 0x0F

            if (isDefinition) {
                if (pos + 5 > dataEnd) break
                pos++ // reserved byte
                val arch = bytes[pos++].toInt() and 0xFF
                val bigEndian = arch == 1
                val globalMsgNum = readUint16(bytes, pos, bigEndian)
                pos += 2
                val numFields = bytes[pos++].toInt() and 0xFF
                if (pos + numFields * 3 > dataEnd) break
                val fields = ArrayList<FitFieldDef>(numFields)
                for (i in 0 until numFields) {
                    val fNum = bytes[pos++].toInt() and 0xFF
                    val fSize = bytes[pos++].toInt() and 0xFF
                    val fType = bytes[pos++].toInt() and 0xFF
                    fields += FitFieldDef(fNum, fSize, fType)
                }
                var devBytes = 0
                if (hasDevFields) {
                    if (pos >= dataEnd) break
                    val numDev = bytes[pos++].toInt() and 0xFF
                    for (i in 0 until numDev) {
                        if (pos + 3 > dataEnd) break
                        pos++ // field number
                        devBytes += bytes[pos++].toInt() and 0xFF // size
                        pos++ // dev data index
                    }
                }
                defs[localMsgType] = FitMsgDef(globalMsgNum, bigEndian, fields, devBytes)
            } else {
                val def = defs[localMsgType] ?: break
                val payloadEnd = pos + def.payloadSize
                if (payloadEnd > dataEnd) break
                extractFitTimestampSec(bytes, pos, def)?.let { ts ->
                    lastTimestampSec = ts
                }
                if (def.globalMsgNum == 20) {
                    parseFitRecord(bytes, pos, def, lastTimestampSec, trackId)?.let { pt ->
                        points += pt
                    }
                }
                pos = payloadEnd
            }
        }

        return ParsedTrackFile(title = null, activityTypeHint = null, points = points.sortedBy { it.timestampMs })
    }

    private fun parseFitRecord(
        bytes: ByteArray,
        startOffset: Int,
        def: FitMsgDef,
        fallbackTsSec: Long,
        trackId: String,
    ): TrackPointEntity? {
        var offset = startOffset
        var latSemi: Int? = null
        var lonSemi: Int? = null
        var altM: Double? = null
        var enhAltM: Double? = null
        var spdMps: Double? = null
        var enhSpdMps: Double? = null
        var tsSec: Long? = null

        for (f in def.fields) {
            when (f.num) {
                0 -> if (f.size == 4) {
                    val v = readInt32(bytes, offset, def.bigEndian)
                    if (v != 0x7FFFFFFF) latSemi = v
                }
                1 -> if (f.size == 4) {
                    val v = readInt32(bytes, offset, def.bigEndian)
                    if (v != 0x7FFFFFFF) lonSemi = v
                }
                2 -> if (f.size == 2) {
                    val v = readUint16(bytes, offset, def.bigEndian)
                    if (v != 0xFFFF) altM = v / 5.0 - 500.0
                }
                6 -> if (f.size == 2) {
                    val v = readUint16(bytes, offset, def.bigEndian)
                    if (v != 0xFFFF) spdMps = v / 1000.0
                }
                73 -> if (f.size == 4) {
                    val v = readUint32(bytes, offset, def.bigEndian)
                    if (v != 0xFFFFFFFFL) enhSpdMps = v / 1000.0
                }
                78 -> if (f.size == 4) {
                    val v = readUint32(bytes, offset, def.bigEndian)
                    if (v != 0xFFFFFFFFL) enhAltM = v / 5.0 - 500.0
                }
                253 -> if (f.size == 4) {
                    val v = readUint32(bytes, offset, def.bigEndian)
                    if (v != 0xFFFFFFFFL) tsSec = v
                }
            }
            offset += f.size
        }

        val latS = latSemi ?: return null
        val lonS = lonSemi ?: return null
        val effectiveTsSec = tsSec ?: fallbackTsSec
        if (effectiveTsSec <= 0L) return null

        return TrackPointEntity(
            trackId = trackId,
            timestampMs = (effectiveTsSec + FIT_EPOCH_OFFSET_SEC) * 1000L,
            lat = latS * SEMICIRCLE_TO_DEG,
            lon = lonS * SEMICIRCLE_TO_DEG,
            rawEleM = enhAltM ?: altM,
            speedMps = enhSpdMps ?: spdMps,
        )
    }

    private fun readUint16(bytes: ByteArray, pos: Int, bigEndian: Boolean): Int {
        val b0 = bytes[pos].toInt() and 0xFF
        val b1 = bytes[pos + 1].toInt() and 0xFF
        return if (bigEndian) (b0 shl 8) or b1 else (b1 shl 8) or b0
    }

    private fun readInt32(bytes: ByteArray, pos: Int, bigEndian: Boolean): Int {
        val b0 = bytes[pos].toInt() and 0xFF
        val b1 = bytes[pos + 1].toInt() and 0xFF
        val b2 = bytes[pos + 2].toInt() and 0xFF
        val b3 = bytes[pos + 3].toInt() and 0xFF
        return if (bigEndian) {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        } else {
            (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
        }
    }

    private fun readUint32(bytes: ByteArray, pos: Int, bigEndian: Boolean): Long =
        readInt32(bytes, pos, bigEndian).toLong() and 0xFFFFFFFFL

    private fun Element.elementsByLocalName(tag: String): List<Element> {
        val result = mutableListOf<Element>()
        val all = getElementsByTagName("*")
        for (i in 0 until all.length) {
            val el = all.item(i) as? Element ?: continue
            val local = el.nodeName.substringAfter(':', el.nodeName)
            if (local.equals(tag, ignoreCase = true)) {
                result += el
            }
        }
        return result
    }

    private fun Element.firstChildElement(tag: String): Element? {
        var child: Node? = firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) {
                val local = child.nodeName.substringAfter(':', child.nodeName)
                if (local.equals(tag, ignoreCase = true)) {
                    return child as Element
                }
            }
            child = child.nextSibling
        }
        return null
    }

    private fun Element.directChildText(tag: String): String? =
        firstChildElement(tag)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

    private fun Element.extensionText(localName: String): String? {
        var child: Node? = firstChild
        while (child != null) {
            if (child.nodeType == Node.ELEMENT_NODE) {
                val n = child.nodeName
                val stripped = n.substringAfter(':', n)
                if (stripped.equals(localName, ignoreCase = true)) {
                    return child.textContent?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
            child = child.nextSibling
        }
        return null
    }

    private fun extractFitTimestampSec(
        bytes: ByteArray,
        startOffset: Int,
        def: FitMsgDef,
    ): Long? {
        var offset = startOffset
        for (f in def.fields) {
            if (f.num == 253 && f.size == 4) {
                val v = readUint32(bytes, offset, def.bigEndian)
                if (v != 0xFFFFFFFFL && v > 0L) return v
            }
            offset += f.size
        }
        return null
    }

    private fun parseIsoTimestamp(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        runCatching { return Instant.parse(trimmed).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }
        return null
    }
}
