package app.skiresort3d

import app.skiresort3d.data.db.TrackDao
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.db.TrackSegmentEntity
import app.skiresort3d.data.team.FirebaseTeamBackend
import app.skiresort3d.data.tracking.TrackStatsCalculator
import app.skiresort3d.export.ReliveExportBridge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SecurityAndPathTraversalRegressionTest {

    @Test
    fun firebaseSessionCacheIdAndPathsRejectTraversalAndOversizedIds() {
        val tempRoot = Files.createTempDirectory("ski3d-cache-test").toFile()
        try {
            val badIds = listOf(
                "",
                ".",
                "..",
                "../shared_prefs",
                "team/sub",
                "team\\sub",
                "team..id",
                "id with spaces",
                "id\u0000null",
                "a".repeat(129),
            )
            for (bad in badIds) {
                assertFalse("Should reject bad ID: '$bad'", FirebaseTeamBackend.isSafeCacheId(bad))
                assertNull(
                    "Team cache dir must reject '$bad'",
                    FirebaseTeamBackend.resolveSafeSessionTeamCacheDir(tempRoot, bad),
                )
                assertNull(
                    "Session cache dir must reject teamId='$bad'",
                    FirebaseTeamBackend.resolveSafeSessionCacheDir(tempRoot, bad, "sess_1"),
                )
                assertNull(
                    "Session cache dir must reject sessionId='$bad'",
                    FirebaseTeamBackend.resolveSafeSessionCacheDir(tempRoot, "team_1", bad),
                )
            }

            val validTeam = "team_niseko-2026_A1"
            val validSession = "sess_01-abc_99"
            assertTrue(FirebaseTeamBackend.isSafeCacheId(validTeam))
            assertTrue(FirebaseTeamBackend.isSafeCacheId("a".repeat(128)))

            val teamDir = FirebaseTeamBackend.resolveSafeSessionTeamCacheDir(tempRoot, validTeam)
            assertNotNull(teamDir)
            assertEquals(File(tempRoot, "team_sessions").canonicalFile, teamDir!!.parentFile)

            val sessDir = FirebaseTeamBackend.resolveSafeSessionCacheDir(tempRoot, validTeam, validSession)
            assertNotNull(sessDir)
            assertEquals(teamDir, sessDir!!.parentFile)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun reliveExportFilenameSanitizerNeutralizesTraversalAndControlChars() {
        assertEquals("evil.mp4", ReliveExportBridge.sanitizeFileName("../../evil.mp4", "replay.mp4"))
        assertEquals("evil.mp4", ReliveExportBridge.sanitizeFileName("..\\..\\evil.mp4", "replay.mp4"))
        assertEquals("hidden", ReliveExportBridge.sanitizeFileName("...hidden...", "replay.mp4"))
        assertEquals("replay.mp4", ReliveExportBridge.sanitizeFileName("...", "replay.mp4"))
        assertEquals("replay.mp4", ReliveExportBridge.sanitizeFileName("", "replay.mp4"))
        assertEquals("My_Ski_Day_2026.mp4", ReliveExportBridge.sanitizeFileName("My Ski Day:2026.mp4", "replay.mp4"))

        val longName = "${"a".repeat(120)}.mp4"
        val sanitized = ReliveExportBridge.sanitizeFileName(longName, "replay.mp4")
        assertTrue(sanitized.length <= 80)
    }

    @Test
    fun fakeTrackDaoSaveRecomputedStatsPreservesPointsAndRejectsDeletedTrack() = runTest {
        val dao = InMemoryTrackDao()
        val track = TrackEntity(
            id = "trk-1",
            title = "Morning Run",
            activityType = "ski",
            source = "recorded",
            startedAtMs = 1_700_000_000_000L,
            isFinished = false,
        )
        val points = (0..19).map { i ->
            TrackPointEntity(
                id = (i + 1).toLong(),
                trackId = track.id,
                timestampMs = track.startedAtMs + i * 5_000L,
                lat = 42.860 - i * 0.0005,
                lon = 140.700 + i * 0.0003,
                rawEleM = 1100.0 - i * 15.0,
                speedMps = 12.0,
                accuracyM = 4.0f,
            )
        }

        dao.insertTrackWithPoints(track, points)
        assertEquals(20, dao.getPoints(track.id).size)

        val computed = TrackStatsCalculator.compute(track.copy(isFinished = true), points, null)
        val saved = dao.saveRecomputedStatsIfPresent(
            trackId = track.id,
            updatedTrack = computed.updatedTrack,
            updatedPoints = points,
            segments = computed.segments,
        )
        assertTrue(saved)
        // Updating track stats must NEVER wipe persisted points (mirrors iOS SQLite cascade regression)
        assertEquals(20, dao.getPoints(track.id).size)
        assertTrue(dao.getTrack(track.id)!!.isFinished)
        assertTrue(dao.getTrack(track.id)!!.totalDistanceM > 500.0)

        // Deleting track removes points/segments and prevents stale recomputation from resurrecting it
        dao.deleteTrack(track.id)
        assertNull(dao.getTrack(track.id))
        assertTrue(dao.getPoints(track.id).isEmpty())
        val savedAfterDelete = dao.saveRecomputedStatsIfPresent(
            trackId = track.id,
            updatedTrack = computed.updatedTrack,
            updatedPoints = points,
            segments = computed.segments,
        )
        assertFalse(savedAfterDelete)
        assertNull(dao.getTrack(track.id))
    }

    private class InMemoryTrackDao : TrackDao {
        private val tracks = linkedMapOf<String, TrackEntity>()
        private val points = linkedMapOf<String, MutableList<TrackPointEntity>>()
        private val segments = linkedMapOf<String, MutableList<TrackSegmentEntity>>()
        private val tracksFlow = MutableStateFlow<List<TrackEntity>>(emptyList())

        private fun publish() {
            tracksFlow.value = tracks.values.sortedByDescending { it.startedAtMs }
        }

        override suspend fun insertTrack(track: TrackEntity) {
            tracks[track.id] = track
            publish()
        }

        override suspend fun updateTrack(track: TrackEntity) {
            if (tracks.containsKey(track.id)) {
                tracks[track.id] = track
                publish()
            }
        }

        override suspend fun insertPoint(point: TrackPointEntity): Long {
            val list = points.getOrPut(point.trackId) { mutableListOf() }
            list.add(point)
            return list.size.toLong()
        }

        override suspend fun insertPoints(points: List<TrackPointEntity>) {
            points.forEach { insertPoint(it) }
        }

        override suspend fun updatePoints(points: List<TrackPointEntity>) {
            val byTrack = points.groupBy { it.trackId }
            for ((tid, updates) in byTrack) {
                val existing = this.points[tid] ?: continue
                val map = updates.associateBy { it.id }
                for (i in existing.indices) {
                    map[existing[i].id]?.let { existing[i] = it }
                }
            }
        }

        override suspend fun deleteSegmentsForTrack(trackId: String) {
            segments.remove(trackId)
        }

        override suspend fun insertSegments(segments: List<TrackSegmentEntity>) {
            for (seg in segments) {
                this.segments.getOrPut(seg.trackId) { mutableListOf() }.add(seg)
            }
        }

        override fun observeFinishedTracks(): Flow<List<TrackEntity>> =
            tracksFlow.map { list -> list.filter { it.isFinished } }

        override suspend fun getAllFinishedTracks(): List<TrackEntity> =
            tracks.values.filter { it.isFinished }.sortedByDescending { it.startedAtMs }

        override fun observeAllTracks(): Flow<List<TrackEntity>> = tracksFlow

        override fun observeTrack(trackId: String): Flow<TrackEntity?> =
            tracksFlow.map { list -> list.firstOrNull { it.id == trackId } }

        override suspend fun getTrack(trackId: String): TrackEntity? = tracks[trackId]

        override suspend fun findLatestUnfinishedTrack(): TrackEntity? =
            tracks.values.filter { !it.isFinished }.maxByOrNull { it.startedAtMs }

        override suspend fun getPoints(trackId: String): List<TrackPointEntity> =
            points[trackId]?.sortedWith(compareBy({ it.timestampMs }, { it.id })) ?: emptyList()

        override suspend fun getSegments(trackId: String): List<TrackSegmentEntity> =
            segments[trackId]?.sortedBy { it.segmentIndex } ?: emptyList()

        override suspend fun renameTrack(trackId: String, title: String) {
            tracks[trackId]?.let {
                tracks[trackId] = it.copy(title = title)
                publish()
            }
        }

        override suspend fun updateTrackMeta(
            trackId: String,
            title: String,
            category: String,
            resortId: String?,
            regionName: String?,
            locationLabel: String?,
            notes: String?,
        ) {
            tracks[trackId]?.let {
                tracks[trackId] = it.copy(
                    title = title,
                    category = category,
                    resortId = resortId,
                    regionName = regionName,
                    locationLabel = locationLabel,
                    notes = notes,
                )
                publish()
            }
        }

        override suspend fun setTrackStarred(trackId: String, isStarred: Boolean) {
            tracks[trackId]?.let {
                tracks[trackId] = it.copy(isStarred = isStarred)
                publish()
            }
        }

        override suspend fun batchUpdateTracksOrganization(
            trackIds: List<String>,
            category: String,
            resortId: String?,
            regionName: String?,
            locationLabel: String?,
        ) {
            for (id in trackIds) {
                tracks[id]?.let {
                    tracks[id] = it.copy(
                        category = category,
                        resortId = resortId,
                        regionName = regionName,
                        locationLabel = locationLabel,
                    )
                }
            }
            publish()
        }

        override suspend fun deleteTrack(trackId: String) {
            tracks.remove(trackId)
            points.remove(trackId)
            segments.remove(trackId)
            publish()
        }

        override suspend fun deleteTracks(trackIds: List<String>) {
            trackIds.forEach { deleteTrack(it) }
        }
    }
}
