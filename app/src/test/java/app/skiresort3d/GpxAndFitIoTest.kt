package app.skiresort3d

import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.io.GpxSerializer
import app.skiresort3d.data.io.TrackFileImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GpxAndFitIoTest {

    @Test
    fun gpxRoundTripPreservesPointsAndMetadata() {
        val base = 1_700_000_000_000L
        val track = TrackEntity(
            id = "g1",
            title = "Niseko Morning Run",
            activityType = "ski",
            source = "recorded",
            startedAtMs = base,
        )
        val points = listOf(
            TrackPointEntity(trackId = "g1", timestampMs = base, lat = 42.8670, lon = 140.6700, filteredEleM = 1200.0),
            TrackPointEntity(trackId = "g1", timestampMs = base + 5000L, lat = 42.8650, lon = 140.6720, filteredEleM = 1120.0),
            TrackPointEntity(trackId = "g1", timestampMs = base + 10_000L, lat = 42.8630, lon = 140.6740, filteredEleM = 1040.0),
        )

        val xml = GpxSerializer.toGpx11Xml(track, points)
        val parsed = TrackFileImporter.parse(xml.toByteArray(Charsets.UTF_8), "morning.gpx", "g1")

        assertEquals("Niseko Morning Run", parsed.title)
        assertEquals("ski", parsed.activityTypeHint)
        assertEquals(3, parsed.points.size)
        assertEquals(42.8670, parsed.points[0].lat, 0.0001)
        assertEquals(1120.0, parsed.points[1].rawEleM ?: 0.0, 0.5)
    }

    @Test
    fun tcxParserExtractsTrackpoints() {
        val tcx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase>
              <Activities>
                <Activity Sport="Hiking">
                  <Lap>
                    <Track>
                      <Trackpoint>
                        <Time>2026-01-10T01:00:00Z</Time>
                        <Position><LatitudeDegrees>36.7000</LatitudeDegrees><LongitudeDegrees>137.8180</LongitudeDegrees></Position>
                        <AltitudeMeters>1500.5</AltitudeMeters>
                      </Trackpoint>
                      <Trackpoint>
                        <Time>2026-01-10T01:01:00Z</Time>
                        <Position><LatitudeDegrees>36.7010</LatitudeDegrees><LongitudeDegrees>137.8190</LongitudeDegrees></Position>
                        <AltitudeMeters>1520.0</AltitudeMeters>
                      </Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val parsed = TrackFileImporter.parse(tcx.toByteArray(Charsets.UTF_8), "hike.tcx", "tcx1")
        assertEquals("hike", parsed.activityTypeHint)
        assertEquals(2, parsed.points.size)
        assertEquals(1520.0, parsed.points[1].rawEleM ?: 0.0, 0.1)
    }

    @Test
    fun pureKotlinFitParserReadsSyntheticRecordMessages() {
        val data = ByteArrayOutputStream()
        // Definition message for local msg 0 -> global msg 20 (Record), little-endian, 4 fields:
        // field 253 (timestamp, 4 bytes, uint32), field 0 (lat, 4, sint32), field 1 (lon, 4, sint32), field 2 (alt, 2, uint16)
        data.write(byteArrayOf(0x40, 0x00, 0x00, 20, 0, 4))
        data.write(byteArrayOf(253.toByte(), 4, 0x86.toByte()))
        data.write(byteArrayOf(0, 4, 0x85.toByte()))
        data.write(byteArrayOf(1, 4, 0x85.toByte()))
        data.write(byteArrayOf(2, 2, 0x84.toByte()))

        val degToSemi = 2_147_483_648.0 / 180.0
        val startFitTs = 1_100_000_000L

        for (i in 0 until 3) {
            data.write(0x00) // Data message local 0
            val buf = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt((startFitTs + i * 10L).toInt())
            buf.putInt(((42.867 - i * 0.001) * degToSemi).toInt())
            buf.putInt(((140.670 + i * 0.001) * degToSemi).toInt())
            buf.putShort(((1200.0 - i * 20.0 + 500.0) * 5.0).toInt().toShort())
            data.write(buf.array())
        }

        val payload = data.toByteArray()
        val header = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
        header.put(14.toByte()) // header size
        header.put(0x20.toByte()) // protocol
        header.putShort(2100) // profile
        header.putInt(payload.size)
        header.put(".FIT".toByteArray(Charsets.US_ASCII))
        header.putShort(0) // header CRC (ignored by parser)

        val fitBytes = header.array() + payload + byteArrayOf(0, 0)
        val parsed = TrackFileImporter.parse(fitBytes, "garmin.fit", "fit1")

        assertEquals(3, parsed.points.size)
        assertEquals(42.867, parsed.points[0].lat, 0.0001)
        assertEquals(140.670, parsed.points[0].lon, 0.0001)
        assertEquals(1200.0, parsed.points[0].rawEleM ?: 0.0, 0.5)
        assertEquals(1160.0, parsed.points[2].rawEleM ?: 0.0, 0.5)
        assertTrue(parsed.points[2].timestampMs - parsed.points[0].timestampMs == 20_000L)
    }
}
