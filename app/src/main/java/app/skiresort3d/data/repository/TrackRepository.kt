package app.skiresort3d.data.repository

import app.skiresort3d.data.db.TrackDao
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.db.TrackSegmentEntity
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.model.ResortItem
import app.skiresort3d.data.tracking.TrackStatsCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class TrackRepository(
    private val trackDao: TrackDao,
    private val demSampler: DemElevationSampler,
) {
    fun observeFinishedTracks(): Flow<List<TrackEntity>> = trackDao.observeFinishedTracks()

    fun observeAllTracks(): Flow<List<TrackEntity>> = trackDao.observeAllTracks()

    fun observeTrack(trackId: String): Flow<TrackEntity?> = trackDao.observeTrack(trackId)

    suspend fun getTrack(trackId: String): TrackEntity? = withContext(Dispatchers.IO) {
        trackDao.getTrack(trackId)
    }

    suspend fun getPoints(trackId: String): List<TrackPointEntity> = withContext(Dispatchers.IO) {
        trackDao.getPoints(trackId)
    }

    suspend fun getSegments(trackId: String): List<TrackSegmentEntity> = withContext(Dispatchers.IO) {
        trackDao.getSegments(trackId)
    }

    suspend fun findLatestUnfinishedTrack(): TrackEntity? = withContext(Dispatchers.IO) {
        trackDao.findLatestUnfinishedTrack()
    }

    suspend fun insertTrack(track: TrackEntity) = withContext(Dispatchers.IO) {
        trackDao.insertTrack(track)
    }

    suspend fun insertPoint(point: TrackPointEntity) = withContext(Dispatchers.IO) {
        trackDao.insertPoint(point)
    }

    suspend fun insertImportedTrack(
        track: TrackEntity,
        points: List<TrackPointEntity>,
        resorts: List<ResortItem>,
    ): TrackEntity = withContext(Dispatchers.IO) {
        val first = points.firstOrNull()
        val matchedResort = if (first != null && track.resortId == null) {
            DemElevationSampler.findContainingResort(first.lat, first.lon, resorts)
        } else {
            track.resortId?.let { id -> resorts.firstOrNull { it.id == id } }
        }
        val resolvedActivity = if (track.activityType == "ski" || track.activityType == "hike") {
            track.activityType
        } else if (matchedResort != null) {
            "ski"
        } else {
            "hike"
        }

        val initial = track.copy(
            activityType = resolvedActivity,
            resortId = matchedResort?.id ?: track.resortId,
            locationLabel = track.locationLabel ?: matchedResort?.nameZh,
            isFinished = true,
            pointCount = points.size,
        )
        trackDao.insertTrackWithPoints(initial, points.map { it.copy(trackId = initial.id) })
        recomputeAndSaveStats(initial.id, activityTypeOverride = resolvedActivity) ?: initial
    }

    suspend fun recomputeAndSaveStats(
        trackId: String,
        activityTypeOverride: String? = null,
        markFinished: Boolean = true,
    ): TrackEntity? = withContext(Dispatchers.IO) {
        val track = trackDao.getTrack(trackId) ?: return@withContext null
        val points = trackDao.getPoints(trackId)
        val effectiveTrack = track.copy(
            activityType = activityTypeOverride ?: track.activityType,
            isFinished = if (markFinished) true else track.isFinished,
        )
        val demGrid = effectiveTrack.resortId?.let { demSampler.loadGrid(it) }
        val computed = TrackStatsCalculator.compute(effectiveTrack, points, demGrid)

        // Persist filtered elevations back to points for fast charting & GPX export
        val updatedPoints = points.mapIndexedNotNull { idx, pt ->
            val ele = computed.filteredElevations.getOrNull(idx)
            if (ele != null && ele != pt.filteredEleM) pt.copy(filteredEleM = ele) else null
        }
        val saved = trackDao.saveRecomputedStatsIfPresent(
            trackId = trackId,
            updatedTrack = computed.updatedTrack,
            updatedPoints = updatedPoints,
            segments = computed.segments,
        )
        if (saved) computed.updatedTrack else null
    }

    suspend fun renameTrack(trackId: String, title: String) = withContext(Dispatchers.IO) {
        val clean = title.trim()
        if (clean.isNotEmpty()) {
            trackDao.renameTrack(trackId, clean)
        }
    }

    suspend fun deleteTrack(trackId: String) = withContext(Dispatchers.IO) {
        trackDao.deleteTrack(trackId)
    }
}
