package app.skiresort3d

import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.tracking.TrackStatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackStatsCalculatorTest {

    @Test
    fun skiModeDetectsRunAndSeparatesLiftFromWalkAscent() {
        val baseTime = 1_700_000_000_000L
        val pts = mutableListOf<TrackPointEntity>()
        var t = baseTime
        var lat = 42.860
        val lon = 140.670
        var ele = 500.0

        // 1. Lift riding up: 40s, +120m (3 m/s horizontal, +3 m/s vertical)
        repeat(40) {
            pts += TrackPointEntity(trackId = "t1", timestampMs = t, lat = lat, lon = lon, rawEleM = ele, speedMps = 3.0)
            t += 1000L
            lat += 0.000027 // ~3m north
            ele += 3.0
        }

        // 2. Idle at summit: 20s
        repeat(20) {
            pts += TrackPointEntity(trackId = "t1", timestampMs = t, lat = lat, lon = lon, rawEleM = ele, speedMps = 0.0)
            t += 1000L
        }

        // 3. Ski run descending: 40s, -200m (~10 m/s)
        repeat(40) {
            pts += TrackPointEntity(trackId = "t1", timestampMs = t, lat = lat, lon = lon, rawEleM = ele, speedMps = 10.0)
            t += 1000L
            lat -= 0.000090 // ~10m south
            ele -= 5.0
        }

        // 4. Walk/bootpack up slightly: 25s, +10m (1.0 m/s horizontal, +0.4 m/s vertical -> below lift threshold)
        repeat(25) {
            pts += TrackPointEntity(trackId = "t1", timestampMs = t, lat = lat, lon = lon, rawEleM = ele, speedMps = 1.0)
            t += 1000L
            lat += 0.000009
            ele += 0.4
        }

        val track = TrackEntity(
            id = "t1",
            title = "Synthetic Ski",
            activityType = "ski",
            source = "recorded",
            startedAtMs = baseTime,
        )
        val result = TrackStatsCalculator.compute(track, pts)
        val u = result.updatedTrack

        assertTrue("Expected at least 1 run, got ${u.skiRunCount}", u.skiRunCount >= 1)
        assertTrue("Expected ski vertical drop > 100m, got ${u.skiVerticalDropM}", u.skiVerticalDropM > 100.0)
        assertTrue("Expected lift ascent > 50m, got ${u.liftAscentM}", u.liftAscentM > 50.0)
        assertTrue("Expected walk ascent > 0m, got ${u.walkAscentM}", u.walkAscentM > 0.0)
        assertTrue("Expected max speed ~36 km/h, got ${u.maxSpeedKmh}", u.maxSpeedKmh >= 34.0)
    }

    @Test
    fun hikeModeApplies3mHysteresisAndComputesAscentDescent() {
        val baseTime = 1_700_000_000_000L
        val pts = mutableListOf<TrackPointEntity>()
        var t = baseTime
        var lat = 36.700
        val lon = 137.800

        // Climb 50m over 50s with ±1m jitter
        for (i in 0 until 50) {
            val jitter = if (i % 2 == 0) 0.8 else -0.8
            pts += TrackPointEntity(
                trackId = "h1",
                timestampMs = t,
                lat = lat,
                lon = lon,
                rawEleM = 1000.0 + i + jitter,
                speedMps = 1.2,
            )
            t += 1000L
            lat += 0.0000108
        }

        // Flat section with ±1.5m jitter (should add ~0m thanks to 3m hysteresis!)
        for (i in 0 until 30) {
            val jitter = if (i % 2 == 0) 1.4 else -1.4
            pts += TrackPointEntity(
                trackId = "h1",
                timestampMs = t,
                lat = lat,
                lon = lon,
                rawEleM = 1050.0 + jitter,
                speedMps = 1.0,
            )
            t += 1000L
            lat += 0.000009
        }

        val track = TrackEntity(
            id = "h1",
            title = "Synthetic Hike",
            activityType = "hike",
            source = "recorded",
            startedAtMs = baseTime,
        )
        val result = TrackStatsCalculator.compute(track, pts)
        val u = result.updatedTrack

        assertEquals(0, u.skiRunCount)
        assertEquals(0.0, u.liftAscentM, 0.001)
        assertTrue("Expected hike ascent ~49m, got ${u.hikeAscentM}", u.hikeAscentM in 42.0..58.0)
        assertTrue("Expected movingSec > 60s, got ${u.movingSec}", u.movingSec > 60L)
    }
}
