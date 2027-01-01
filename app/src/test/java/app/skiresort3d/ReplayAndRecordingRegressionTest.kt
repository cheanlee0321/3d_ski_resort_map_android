package app.skiresort3d

import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.db.TrackSegmentEntity
import app.skiresort3d.data.geo.HeightGrid
import app.skiresort3d.data.geo.ResortDemGrid
import app.skiresort3d.data.tracking.ReplayJsonBuilder
import app.skiresort3d.data.tracking.TrackStatsCalculator
import app.skiresort3d.service.RecordingController
import app.skiresort3d.service.RecordingStatus
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayAndRecordingRegressionTest {

    @After
    fun tearDown() {
        RecordingController.reset()
    }

    @Test
    fun replayJsonBuilderReturnsNullForEmptyPoints() {
        val track = TrackEntity(
            id = "t-empty",
            title = "Empty",
            activityType = "ski",
            source = "recorded",
            startedAtMs = 1_700_000_000_000L,
        )
        assertNull(ReplayJsonBuilder.buildJson(track, emptyList(), emptyList()))
    }

    @Test
    fun replayJsonBuilderEnforcesMonotonicTimestampsSegmentMappingAndClamping() {
        val base = 1_700_000_000_000L
        val track = TrackEntity(
            id = "t-replay",
            title = "Replay Test",
            activityType = "ski",
            resortId = "niseko-united",
            source = "recorded",
            startedAtMs = base,
        )
        val points = listOf(
            TrackPointEntity(trackId = track.id, timestampMs = base + 5_000L, lat = 42.867, lon = 140.670),
            TrackPointEntity(trackId = track.id, timestampMs = base + 5_000L, lat = 42.866, lon = 140.671), // duplicate ts
            TrackPointEntity(trackId = track.id, timestampMs = base + 2_000L, lat = 42.865, lon = 140.672), // backwards ts
            TrackPointEntity(trackId = track.id, timestampMs = base + 9_000L, lat = 42.864, lon = 140.673),
        )
        val segments = listOf(
            TrackSegmentEntity(
                trackId = track.id, segmentIndex = 0, kind = "lift",
                startIndex = -5, endIndex = 1,
                startTimeMs = base + 5_000L, endTimeMs = base + 10_000L,
                distanceM = 100.0, eleGainM = 50.0, eleLossM = 0.0,
                maxSpeedKmh = 12.0, avgSpeedKmh = 10.0,
            ),
            TrackSegmentEntity(
                trackId = track.id, segmentIndex = 1, kind = "walk",
                startIndex = 2, endIndex = 99,
                startTimeMs = base + 2_000L, endTimeMs = base + 6_000L,
                distanceM = 50.0, eleGainM = 10.0, eleLossM = 0.0,
                maxSpeedKmh = 5.0, avgSpeedKmh = 4.0,
            ),
            TrackSegmentEntity(
                trackId = track.id, segmentIndex = 2, kind = "moving",
                startIndex = 0, endIndex = 3,
                startTimeMs = base + 5_000L, endTimeMs = base + 9_000L,
                distanceM = 200.0, eleGainM = 0.0, eleLossM = 60.0,
                maxSpeedKmh = 35.0, avgSpeedKmh = 25.0,
            ),
        )

        val raw = ReplayJsonBuilder.buildJson(track, points, segments, timezone = "Asia/Tokyo")
        assertNotNull(raw)
        val root = JSONObject(raw!!)
        assertEquals("ride-replay-v1", root.getString("contract"))
        assertEquals("Asia/Tokyo", root.getString("timezone"))
        assertEquals("niseko-united", root.getJSONArray("resortSlugs").getString(0))
        assertEquals(0, root.getJSONArray("media").length())

        val pts = root.getJSONArray("points")
        assertEquals(4, pts.length())
        var prevT = Long.MIN_VALUE
        for (i in 0 until pts.length()) {
            val t = pts.getJSONArray(i).getLong(0)
            assertTrue("Timestamp must strictly increase at index $i: $t <= $prevT", t > prevT)
            prevT = t
        }

        val segs = root.getJSONArray("segments")
        assertEquals(3, segs.length())
        assertEquals("lift", segs.getJSONObject(0).getString("kind"))
        assertEquals(0, segs.getJSONObject(0).getInt("start"))
        assertEquals(1, segs.getJSONObject(0).getInt("end"))
        assertEquals("run", segs.getJSONObject(1).getString("kind"))
        assertEquals("intermediate", segs.getJSONObject(1).getString("difficulty"))
        assertEquals(3, segs.getJSONObject(1).getInt("end"))
        assertEquals("run", segs.getJSONObject(2).getString("kind"))
    }

    @Test
    fun replayJsonBuilderGeneratesDefaultSegmentAndOmitsBlankResortSlug() {
        val base = 1_700_000_000_000L
        val track = TrackEntity(
            id = "t-default-seg",
            title = "Backcountry",
            activityType = "hike",
            resortId = "   ",
            source = "recorded",
            startedAtMs = base,
        )
        val points = listOf(
            TrackPointEntity(trackId = track.id, timestampMs = base, lat = 36.7, lon = 137.8),
            TrackPointEntity(trackId = track.id, timestampMs = base + 10_000L, lat = 36.71, lon = 137.81),
        )
        val root = JSONObject(ReplayJsonBuilder.buildJson(track, points, emptyList())!!)
        assertEquals(0, root.getJSONArray("resortSlugs").length())
        val segs = root.getJSONArray("segments")
        assertEquals(1, segs.length())
        assertEquals("run", segs.getJSONObject(0).getString("kind"))
        assertEquals(0, segs.getJSONObject(0).getInt("start"))
        assertEquals(1, segs.getJSONObject(0).getInt("end"))
    }

    @Test
    fun recordingControllerTransitionsAndResetsCleanly() {
        assertEquals(RecordingStatus.IDLE, RecordingController.state.value.status)

        RecordingController.update {
            it.copy(
                status = RecordingStatus.RECORDING,
                trackId = "trk-1",
                activityType = "ski",
                pointCount = 12,
                distanceM = 450.0,
            )
        }
        assertEquals(RecordingStatus.RECORDING, RecordingController.state.value.status)
        assertEquals("trk-1", RecordingController.state.value.trackId)

        RecordingController.update { it.copy(status = RecordingStatus.PAUSED) }
        assertEquals(RecordingStatus.PAUSED, RecordingController.state.value.status)

        RecordingController.update { it.copy(status = RecordingStatus.RECORDING, pointCount = 20) }
        assertEquals(20, RecordingController.state.value.pointCount)

        RecordingController.reset()
        assertEquals(RecordingStatus.IDLE, RecordingController.state.value.status)
        assertNull(RecordingController.state.value.trackId)
        assertEquals(0, RecordingController.state.value.pointCount)
        assertEquals(0.0, RecordingController.state.value.distanceM, 0.001)
    }

    @Test
    fun trackStatsHandlesEmptyAndSinglePointTracks() {
        val base = 1_700_000_000_000L
        val track = TrackEntity(id = "t-edge", title = "Edge", activityType = "ski", source = "recorded", startedAtMs = base)

        val emptyStats = TrackStatsCalculator.compute(track, emptyList())
        assertEquals(0, emptyStats.updatedTrack.pointCount)
        assertEquals(0.0, emptyStats.updatedTrack.totalDistanceM, 0.001)
        assertTrue(emptyStats.segments.isEmpty())

        val single = listOf(TrackPointEntity(trackId = track.id, timestampMs = base, lat = 42.86, lon = 140.67, rawEleM = 1000.0))
        val singleStats = TrackStatsCalculator.compute(track, single)
        assertEquals(1, singleStats.updatedTrack.pointCount)
        assertTrue(singleStats.updatedTrack.totalDistanceM.isFinite())
        assertEquals(0, singleStats.updatedTrack.skiRunCount)
    }

    @Test
    fun trackStatsDetectsMultipleSkiRunsAndBlendsDemOnlyInsideNearGrid() {
        val base = 1_700_000_000_000L
        val pts = mutableListOf<TrackPointEntity>()
        var t = base
        var lat = 42.860
        var ele = 500.0

        repeat(2) {
            // Lift up: 35s, +105m
            repeat(35) {
                pts += TrackPointEntity(trackId = "t-multi", timestampMs = t, lat = lat, lon = 140.670, rawEleM = ele, speedMps = 3.0)
                t += 1000L
                lat += 0.000027
                ele += 3.0
            }
            // Brief summit pause: 10s
            repeat(10) {
                pts += TrackPointEntity(trackId = "t-multi", timestampMs = t, lat = lat, lon = 140.670, rawEleM = ele, speedMps = 0.0)
                t += 1000L
            }
            // Ski down: 35s, -175m
            repeat(35) {
                pts += TrackPointEntity(trackId = "t-multi", timestampMs = t, lat = lat, lon = 140.670, rawEleM = ele, speedMps = 10.0)
                t += 1000L
                lat -= 0.000090
                ele -= 5.0
            }
            // Base pause: 10s
            repeat(10) {
                pts += TrackPointEntity(trackId = "t-multi", timestampMs = t, lat = lat, lon = 140.670, rawEleM = ele, speedMps = 0.0)
                t += 1000L
            }
        }

        val track = TrackEntity(id = "t-multi", title = "Two Runs", activityType = "ski", source = "recorded", startedAtMs = base)
        val multiRes = TrackStatsCalculator.compute(track, pts)
        assertTrue("Expected >= 2 runs, got ${multiRes.updatedTrack.skiRunCount}", multiRes.updatedTrack.skiRunCount >= 2)
        assertTrue("Expected lift ascent > 100m, got ${multiRes.updatedTrack.liftAscentM}", multiRes.updatedTrack.liftAscentM > 100.0)
        assertTrue("Expected vertical drop > 250m, got ${multiRes.updatedTrack.skiVerticalDropM}", multiRes.updatedTrack.skiVerticalDropM > 250.0)

        // Synthetic DEM at 1000.0m (10000 * 0.1) around (42.86, 140.67)
        val flatDem = HeightGrid(ShortArray(4) { 10000.toShort() }, 2, 2, -500.0, 500.0, -500.0, 500.0)
        val dem = ResortDemGrid("test", 42.86, 140.67, flatDem)
        val mixedPts = listOf(
            TrackPointEntity(trackId = "t-dem", timestampMs = base, lat = 42.86, lon = 140.67, rawEleM = 600.0), // inside DEM -> 1000m
            TrackPointEntity(trackId = "t-dem", timestampMs = base + 1000L, lat = 42.86, lon = 140.75, rawEleM = 420.0), // outside DEM -> raw 420m
        )
        val demRes = TrackStatsCalculator.compute(track.copy(id = "t-dem"), mixedPts, dem)
        assertTrue(demRes.updatedTrack.demCorrected)
        // TrackStatsCalculator applies a 3-point moving average over DEM + raw fallback elevations: (1000 + 420) / 2 = 710
        assertEquals(710.0, demRes.filteredElevations[0]!!, 1.0)
        assertEquals(710.0, demRes.filteredElevations[1]!!, 1.0)

        val outsideOnly = TrackStatsCalculator.compute(track.copy(id = "t-out"), listOf(mixedPts[1]), dem)
        assertFalse(outsideOnly.updatedTrack.demCorrected)
    }
}
