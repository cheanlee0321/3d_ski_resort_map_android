package app.skiresort3d.data.team

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class RawTrackPoint(
    val epochMs: Long,
    val lat: Double,
    val lon: Double,
    val ele: Double = 0.0,
)

/**
 * Pure-Kotlin merger for Spec §9 Group GPS Recordings:
 * - High-frequency 1s per-member GPX points take priority.
 * - Captain's 5s proxy points fill gaps larger than [gapThresholdMs].
 * - Non-consented members are strictly excluded.
 */
object TeamTrackMerger {
    const val DEFAULT_GAP_THRESHOLD_MS = 15_000L

    fun mergeMemberPoints(
        highFreq: List<RawTrackPoint>,
        proxy5s: List<RawTrackPoint>,
        gapThresholdMs: Long = DEFAULT_GAP_THRESHOLD_MS,
    ): Pair<List<RawTrackPoint>, String> {
        val hi = sanitizePoints(highFreq).sortedBy { it.epochMs }.distinctBy { it.epochMs }
        val px = sanitizePoints(proxy5s).sortedBy { it.epochMs }.distinctBy { it.epochMs }

        if (hi.isEmpty() && px.isEmpty()) return emptyList<RawTrackPoint>() to "No Data"
        if (hi.isEmpty()) return px to "5s Proxy"
        if (px.isEmpty()) return hi to "1s High-Freq"

        val merged = ArrayList<RawTrackPoint>(hi.size + px.size)
        var usedFiller = false
        var pxIdx = 0
        val firstHi = hi.first().epochMs
        val lastHi = hi.last().epochMs

        // Leading proxy points before high-freq recording began
        val leadCutoff = firstHi - gapThresholdMs
        while (pxIdx < px.size && px[pxIdx].epochMs < leadCutoff) {
            merged.add(px[pxIdx++])
            usedFiller = true
        }

        merged.add(hi[0])

        // Interior gaps strictly > gapThresholdMs (single monotonic two-pointer scan)
        for (i in 1 until hi.size) {
            val prevT = hi[i - 1].epochMs
            val nextT = hi[i].epochMs
            if (nextT - prevT > gapThresholdMs) {
                while (pxIdx < px.size && px[pxIdx].epochMs <= prevT) {
                    pxIdx++
                }
                while (pxIdx < px.size && px[pxIdx].epochMs < nextT) {
                    merged.add(px[pxIdx++])
                    usedFiller = true
                }
            }
            merged.add(hi[i])
        }

        // Trailing proxy points after high-freq recording stopped
        val trailCutoff = lastHi + gapThresholdMs
        while (pxIdx < px.size && px[pxIdx].epochMs <= trailCutoff) {
            pxIdx++
        }
        while (pxIdx < px.size) {
            merged.add(px[pxIdx++])
            usedFiller = true
        }

        if (!usedFiller) return hi to "1s High-Freq"
        return merged to "1s + 5s Merged"
    }

    fun buildMergedRecording(
        sessionId: String,
        title: String,
        activityType: String,
        resortId: String?,
        consentedMembers: List<TeamMember>,
        highFreqByUid: Map<String, List<RawTrackPoint>>,
        proxyByUid: Map<String, List<RawTrackPoint>>,
    ): MergedGroupRecording {
        val summaries = ArrayList<MemberTrackSummary>()
        val tracksForOutput = ArrayList<Triple<TeamMember, List<RawTrackPoint>, String>>()
        var minMs = Long.MAX_VALUE
        var maxMs = Long.MIN_VALUE

        for (member in consentedMembers) {
            val hi = highFreqByUid[member.uid].orEmpty()
            val px = proxyByUid[member.uid].orEmpty()
            val (merged, sourceLabel) = mergeMemberPoints(hi, px)
            if (merged.isEmpty()) continue

            minMs = minOf(minMs, merged.first().epochMs)
            maxMs = maxOf(maxMs, merged.last().epochMs)

            val stats = computeStats(merged)
            val singleGpx = exportSingleTrackGpx(title, member.displayName, merged)
            summaries.add(
                MemberTrackSummary(
                    uid = member.uid,
                    displayName = member.displayName,
                    colorHex = member.colorHex,
                    distanceM = stats.distanceM,
                    verticalDropM = stats.verticalDropM,
                    maxSpeedKmh = stats.maxSpeedKmh,
                    avgPaceSecPerKm = stats.avgPaceSecPerKm,
                    pointCount = merged.size,
                    sourceLabel = sourceLabel,
                    gpxContent = singleGpx,
                ),
            )
            tracksForOutput.add(Triple(member, merged, sourceLabel))
        }

        val startMs = if (minMs == Long.MAX_VALUE) 0L else minMs
        val endMs = if (maxMs == Long.MIN_VALUE) startMs else maxMs
        val mergedGpx = exportMultiTrackGpx(title, tracksForOutput.map { it.first to it.second })
        val replayJson = buildMultiReplayJson(title, startMs, endMs, tracksForOutput.map { it.first to it.second })

        return MergedGroupRecording(
            sessionId = sessionId,
            title = title,
            activityType = activityType,
            resortId = resortId,
            startMs = startMs,
            endMs = endMs,
            summaries = summaries,
            mergedGpx = mergedGpx,
            multiReplayJson = replayJson,
        )
    }

    fun exportSingleTrackGpx(title: String, memberName: String, points: List<RawTrackPoint>): String =
        exportMultiTrackGpx(
            title = "$title - $memberName",
            tracks = listOf(
                TeamMember(uid = "single", displayName = memberName, colorHex = "#0284c7") to points,
            ),
        )

    fun exportMultiTrackGpx(
        title: String,
        tracks: List<Pair<TeamMember, List<RawTrackPoint>>>,
    ): String {
        val totalPts = tracks.sumOf { it.second.size }
        return buildString(totalPts * 96 + 256) {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<gpx version="1.1" creator="3D Ski Resort" xmlns="http://www.topografix.com/GPX/1/1">""")
            appendLine("  <metadata><name>${escapeXml(title)}</name></metadata>")
            for ((member, pts) in tracks) {
                if (pts.isEmpty()) continue
                appendLine("  <trk>")
                appendLine("    <name>${escapeXml(member.displayName)}</name>")
                appendLine("    <trkseg>")
                for (p in pts) {
                    val latStr = String.format(Locale.US, "%.6f", p.lat)
                    val lonStr = String.format(Locale.US, "%.6f", p.lon)
                    val eleStr = String.format(Locale.US, "%.1f", p.ele)
                    val timeIso = Instant.ofEpochMilli(p.epochMs).truncatedTo(ChronoUnit.SECONDS).toString()
                    appendLine("""      <trkpt lat="$latStr" lon="$lonStr"><ele>$eleStr</ele><time>$timeIso</time></trkpt>""")
                }
                appendLine("    </trkseg>")
                appendLine("  </trk>")
            }
            appendLine("</gpx>")
        }
    }

    fun buildMultiReplayJson(
        title: String,
        startMs: Long,
        endMs: Long,
        tracks: List<Pair<TeamMember, List<RawTrackPoint>>>,
    ): String {
        val root = buildJsonObject {
            put("contract", "multi-replay-v1")
            put("title", title)
            put("startMs", startMs)
            put("endMs", maxOf(startMs + 1000L, endMs))
            put(
                "participants",
                buildJsonArray {
                    for ((member, pts) in tracks) {
                        if (pts.isEmpty()) continue
                        add(
                            buildJsonObject {
                                put("id", member.uid)
                                put("name", member.displayName)
                                put("color", member.colorHex)
                                put(
                                    "points",
                                    buildJsonArray {
                                        var lastTs = -1L
                                        for (p in pts) {
                                            val ts = if (p.epochMs <= lastTs) lastTs + 1 else p.epochMs
                                            lastTs = ts
                                            add(
                                                buildJsonArray {
                                                    add(JsonPrimitive(ts))
                                                    add(JsonPrimitive(p.lat))
                                                    add(JsonPrimitive(p.lon))
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }
        return root.toString()
    }

    private data class TrackQuickStats(
        val distanceM: Double,
        val verticalDropM: Double,
        val maxSpeedKmh: Double,
        val avgPaceSecPerKm: Double?,
    )

    private fun computeStats(points: List<RawTrackPoint>): TrackQuickStats {
        if (points.size < 2) return TrackQuickStats(0.0, 0.0, 0.0, null)
        var dist = 0.0
        var drop = 0.0
        var maxSpeedMps = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val hDist = haversineM(a.lat, a.lon, b.lat, b.lon)
            val dEle = b.ele - a.ele
            val seg3d = hypot(hDist, dEle)
            dist += seg3d
            if (dEle < 0) drop += -dEle
            val dtSec = (b.epochMs - a.epochMs) / 1000.0
            if (dtSec >= 0.5) {
                val speed = seg3d / dtSec
                if (speed in 0.0..45.0 && speed > maxSpeedMps) {
                    maxSpeedMps = speed
                }
            }
        }
        val totalSec = ((points.last().epochMs - points.first().epochMs) / 1000.0).coerceAtLeast(1.0)
        val avgPace = if (dist >= 50.0) totalSec / (dist / 1000.0) else null
        return TrackQuickStats(
            distanceM = dist,
            verticalDropM = drop,
            maxSpeedKmh = maxSpeedMps * 3.6,
            avgPaceSecPerKm = avgPace,
        )
    }

    private fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1.0 - a).coerceAtLeast(0.0)))
    }

    fun extractMemberGpx(mergedGpx: String, memberName: String, sessionTitle: String): String {
        if (mergedGpx.isBlank() || memberName.isBlank()) return ""
        val targetName = escapeXml(memberName)
        val regex = Regex("""<trk>\s*<name>(.*?)</name>[\s\S]*?</trk>""")
        val match = regex.findAll(mergedGpx).firstOrNull { it.groupValues[1] == targetName } ?: return ""
        return buildString(match.value.length + 256) {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<gpx version="1.1" creator="3D Ski Resort" xmlns="http://www.topografix.com/GPX/1/1">""")
            appendLine("  <metadata><name>${escapeXml("$sessionTitle - $memberName")}</name></metadata>")
            append("  ")
            appendLine(match.value)
            appendLine("</gpx>")
        }
    }

    private fun sanitizePoints(points: List<RawTrackPoint>): List<RawTrackPoint> =
        points.mapNotNull { pt ->
            if (!pt.lat.isFinite() || !pt.lon.isFinite() || pt.lat !in -90.0..90.0 || pt.lon !in -180.0..180.0) {
                null
            } else if (!pt.ele.isFinite()) {
                pt.copy(ele = 0.0)
            } else {
                pt
            }
        }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
