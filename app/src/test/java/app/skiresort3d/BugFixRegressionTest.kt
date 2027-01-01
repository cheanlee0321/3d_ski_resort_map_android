package app.skiresort3d

import app.skiresort3d.data.db.RouteEntity
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.geo.HeightGrid
import app.skiresort3d.data.geo.ResortDemGrid
import app.skiresort3d.data.io.RouteGpxSerializer
import app.skiresort3d.data.io.TrackFileImporter
import app.skiresort3d.data.model.RouteWaypoint
import app.skiresort3d.data.model.UnitSystem
import app.skiresort3d.data.repository.PackDownloadManager
import app.skiresort3d.data.team.RawTrackPoint
import app.skiresort3d.data.team.TeamMember
import app.skiresort3d.data.team.TeamTrackMerger
import app.skiresort3d.data.tracking.TrackStatsCalculator
import app.skiresort3d.ui.records.formatDist
import app.skiresort3d.ui.records.formatEle
import app.skiresort3d.ui.records.formatPace
import app.skiresort3d.ui.records.formatSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant

class BugFixRegressionTest {

    @Test
    fun gpxMicrosecondTimestampsPreserveExactChronologicalOrder() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
              <trk><name>Microsecond Test</name><trkseg>
                <trkpt lat="42.8600" lon="140.6800"><ele>900.0</ele><time>2026-01-15T09:12:34.123456Z</time></trkpt>
                <trkpt lat="42.8610" lon="140.6810"><ele>880.0</ele><time>2026-01-15T09:12:35.010000Z</time></trkpt>
                <trkpt lat="42.8620" lon="140.6820"><ele>860.0</ele><time>2026-01-15T09:12:35.5Z</time></trkpt>
                <trkpt lat="42.8630" lon="140.6830"><ele>840.0</ele><time>2026-01-15T18:12:36.250+09:00</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val parsed = TrackFileImporter.parseGpx(ByteArrayInputStream(gpx.toByteArray(Charsets.UTF_8)))
        assertEquals(4, parsed.points.size)
        assertEquals(Instant.parse("2026-01-15T09:12:34.123456Z").toEpochMilli(), parsed.points[0].timestampMs)
        assertEquals(Instant.parse("2026-01-15T09:12:35.010000Z").toEpochMilli(), parsed.points[1].timestampMs)
        assertEquals(Instant.parse("2026-01-15T09:12:35.500Z").toEpochMilli(), parsed.points[2].timestampMs)
        assertEquals(Instant.parse("2026-01-15T09:12:36.250Z").toEpochMilli(), parsed.points[3].timestampMs)
        // Verify ordering was not scrambled by .123456Z > .010000Z ms misparse
        assertEquals(42.8600, parsed.points[0].lat, 1e-6)
        assertEquals(42.8610, parsed.points[1].lat, 1e-6)
        assertEquals(42.8620, parsed.points[2].lat, 1e-6)
        assertEquals(42.8630, parsed.points[3].lat, 1e-6)
    }

    @Test
    fun gpxAndRouteParsersRejectNonFiniteAndOutOfRangeValues() {
        val badGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
              <trk><trkseg>
                <trkpt lat="NaN" lon="140.68"><ele>1000</ele><time>2026-01-15T09:00:00Z</time></trkpt>
                <trkpt lat="95.0" lon="140.68"><ele>1000</ele><time>2026-01-15T09:00:01Z</time></trkpt>
                <trkpt lat="42.86" lon="Infinity"><ele>1000</ele><time>2026-01-15T09:00:02Z</time></trkpt>
                <trkpt lat="42.86" lon="140.68"><ele>NaN</ele><time>2026-01-15T09:00:03Z</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val parsedTrack = TrackFileImporter.parseGpx(ByteArrayInputStream(badGpx.toByteArray(Charsets.UTF_8)))
        assertEquals(1, parsedTrack.points.size)
        assertNull(parsedTrack.points[0].rawEleM)

        val parsedRoute = RouteGpxSerializer.parseGpxRoute(badGpx.toByteArray(Charsets.UTF_8))
        assertEquals(1, parsedRoute.waypoints.size)
        assertEquals(0.0, parsedRoute.waypoints[0].ele, 1e-6)

        val xml = RouteGpxSerializer.toGpx11Xml(
            RouteEntity("r1", "Test", "ski", null, null, "[]", 0.0, 0.0, 0.0, 0L, 0L, 0L),
            listOf(
                RouteWaypoint("1", 42.86, 140.68, Double.NaN, "A"),
                RouteWaypoint("2", Double.NaN, 140.68, 500.0, "Bad"),
            ),
        )
        assertFalse("Serialized GPX must not contain NaN", xml.contains("NaN"))
    }

    @Test
    fun fitCompressedTimestampInheritsReferenceFromNonGpsEventMessage() {
        val refFitTsSec = 1_100_000_000L // ~2024-11
        val expectedEpochMs = (refFitTsSec + 5L + 631_065_600L) * 1000L
        val latSemi = (42.867 / (180.0 / 2_147_483_648.0)).toInt()
        val lonSemi = (140.670 / (180.0 / 2_147_483_648.0)).toInt()

        val data = ByteArrayOutputStream()
        // 1. Definition for local 0 -> Event message (global 21) with field 253 (timestamp, 4 bytes)
        data.write(0x40) // def, local 0
        data.write(0x00) // reserved
        data.write(0x00) // little-endian
        data.write(byteArrayOf(21, 0)) // globalMsgNum = 21 (Event)
        data.write(1) // 1 field
        data.write(byteArrayOf(253.toByte(), 4, 0x86.toByte())) // timestamp

        // 2. Data message for local 0 setting lastTimestampSec
        data.write(0x00)
        data.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(refFitTsSec.toInt()).array())

        // 3. Definition for local 1 -> Record message (global 20) with lat(0), lon(1) only (timestamp via compressed header)
        data.write(0x41) // def, local 1
        data.write(0x00) // reserved
        data.write(0x00) // little-endian
        data.write(byteArrayOf(20, 0)) // globalMsgNum = 20 (Record)
        data.write(2) // 2 fields
        data.write(byteArrayOf(0, 4, 0x85.toByte())) // lat
        data.write(byteArrayOf(1, 4, 0x85.toByte())) // lon

        // 4. Compressed timestamp data message for local 1 with offset = (refFitTsSec + 5) & 0x1F
        val offset5 = ((refFitTsSec + 5L) and 0x1FL).toInt()
        data.write(0x80 or (1 shl 5) or offset5)
        data.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(latSemi).array())
        data.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(lonSemi).array())

        val payload = data.toByteArray()
        val full = ByteArrayOutputStream()
        // 14-byte FIT header
        full.write(14)
        full.write(0x10)
        full.write(byteArrayOf(0, 0))
        full.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array())
        full.write(".FIT".toByteArray(Charsets.US_ASCII))
        full.write(byteArrayOf(0, 0)) // header CRC
        full.write(payload)
        full.write(byteArrayOf(0, 0)) // file CRC

        val parsed = TrackFileImporter.parseFit(full.toByteArray())
        assertEquals(1, parsed.points.size)
        assertEquals(expectedEpochMs, parsed.points[0].timestampMs)
    }

    @Test
    fun skiStatsDoNotFabricateVerticalDropWhenEndpointElevationIsNull() {
        val startMs = 1_736_930_000_000L
        val track = TrackEntity(
            id = "t-null-ele",
            title = "Null Endpoint Test",
            activityType = "ski",
            source = "recorded",
            startedAtMs = startMs,
        )
        // Build a synthetic fast flat/gentle descent where the last point loses altitude (rawEleM = null)
        // Wait: without DEM, filterElevations carries lastEle forward, so test with a synthetic DEM grid
        // where only the first points are inside near DEM and the last point is outside near DEM with rawEleM = null.
        val flatDem = HeightGrid(
            data = ShortArray(4) { 15000.toShort() }, // 1500m
            width = 2,
            height = 2,
            minX = -500.0,
            maxX = 500.0,
            minZ = -500.0,
            maxZ = 500.0,
        )
        val dem = ResortDemGrid("test", 42.86, 140.68, flatDem)
        val points = (0 until 20).map { i ->
            val inside = i < 19
            TrackPointEntity(
                trackId = track.id,
                timestampMs = startMs + i * 1000L,
                lat = 42.86 - i * 0.0001,
                lon = if (inside) 140.68 else 140.75, // last point exits near DEM
                rawEleM = if (inside) 1500.0 - i * 0.5 else null,
                speedMps = 8.0,
            )
        }
        val computed = TrackStatsCalculator.compute(track, points, dem)
        assertTrue(
            "Vertical drop must not fabricate ~1500m from null endpoint, got ${computed.updatedTrack.skiVerticalDropM}",
            computed.updatedTrack.skiVerticalDropM < 200.0,
        )
    }

    @Test
    fun demHeightGridRejectsInvalidDimensionsAndNanCoordinates() {
        assertNull(ResortDemGrid.parseUint16LittleEndian(ByteArray(0), 1, 1, 4096.0))
        assertNull(ResortDemGrid.parseUint16LittleEndian(ByteArray(8), 2, 2, 0.0))
        assertNull(ResortDemGrid.parseUint16LittleEndian(ByteArray(8), 2, 2, Double.NaN))
        assertNull(ResortDemGrid.parseUint16LittleEndian(ByteArray(8), 50_000, 50_000, 4096.0))

        val grid = ResortDemGrid.parseUint16LittleEndian(ByteArray(8), 2, 2, 100.0)
        assertNotNull(grid)
        assertNull(grid!!.sampleBilinear(Double.NaN, 0.0))
        assertNull(grid.sampleBilinear(0.0, Double.NaN))
    }

    @Test
    fun packResortIdValidationRejectsPathTraversal() {
        assertTrue(PackDownloadManager.isValidResortId("niseko-united"))
        assertTrue(PackDownloadManager.isValidResortId("hakuba_47"))
        assertFalse(PackDownloadManager.isValidResortId("../databases"))
        assertFalse(PackDownloadManager.isValidResortId("a/b"))
        assertFalse(PackDownloadManager.isValidResortId(".."))
        assertFalse(PackDownloadManager.isValidResortId(""))
    }

    @Test
    fun formattersHandleNonFiniteValuesWithoutCrashing() {
        assertEquals("—", formatEle(Double.NaN, UnitSystem.METRIC))
        assertEquals("—", formatEle(Double.POSITIVE_INFINITY, UnitSystem.IMPERIAL))
        assertEquals("—", formatDist(Double.NaN, UnitSystem.METRIC))
        assertEquals("—", formatSpeed(Double.NaN, UnitSystem.IMPERIAL))
        assertEquals("—:—", formatPace(Double.NaN, UnitSystem.METRIC))
        assertEquals("—:—", formatPace(Double.POSITIVE_INFINITY, UnitSystem.IMPERIAL))
    }

    @Test
    fun teamTrackMergerHandlesAntipodalCoordinatesWithoutNan() {
        val member = TeamMember(uid = "u1", displayName = "Skier", colorHex = "#0284c7")
        val merged = TeamTrackMerger.buildMergedRecording(
            sessionId = "s1",
            title = "Antipode",
            activityType = "ski",
            resortId = null,
            consentedMembers = listOf(member),
            highFreqByUid = mapOf(
                "u1" to listOf(
                    RawTrackPoint(1_736_930_000_000L, 0.0, 0.0, 100.0),
                    RawTrackPoint(1_736_930_010_000L, 0.0, 180.0, 100.0),
                ),
            ),
            proxyByUid = emptyMap(),
        )
        assertEquals(1, merged.summaries.size)
        assertTrue(merged.summaries[0].distanceM.isFinite())
    }
}
