package app.skiresort3d.data.repository

import android.content.Context
import app.skiresort3d.data.db.TrackDao
import app.skiresort3d.data.db.TrackEntity
import app.skiresort3d.data.db.TrackPointEntity
import app.skiresort3d.data.db.TrackSegmentEntity
import app.skiresort3d.data.geo.DemElevationSampler
import app.skiresort3d.data.geo.RecordLocationResolver
import app.skiresort3d.data.model.RecordCategory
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

    suspend fun getAllFinishedTracks(): List<TrackEntity> = withContext(Dispatchers.IO) {
        trackDao.getAllFinishedTracks()
    }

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
        context: Context? = null,
        categoryHint: String? = null,
        resortIdHint: String? = null,
        regionNameHint: String? = null,
        locationLabelHint: String? = null,
    ): TrackEntity = withContext(Dispatchers.IO) {
        val coords = points.map { it.lat to it.lon }
        val resolved = if (context != null) {
            RecordLocationResolver.resolveWithGeocoder(
                context = context,
                coords = coords,
                resorts = resorts,
                categoryHint = categoryHint,
                resortIdHint = resortIdHint ?: track.resortId,
                regionNameHint = regionNameHint ?: track.regionName,
                locationLabelHint = locationLabelHint ?: track.locationLabel,
            )
        } else {
            val anchor = RecordLocationResolver.computeCentroid(coords) ?: coords.firstOrNull()
            if (anchor != null) {
                RecordLocationResolver.resolveOffline(
                    lat = anchor.first,
                    lon = anchor.second,
                    resorts = resorts,
                    categoryHint = categoryHint,
                    resortIdHint = resortIdHint ?: track.resortId,
                    regionNameHint = regionNameHint ?: track.regionName,
                    locationLabelHint = locationLabelHint ?: track.locationLabel,
                )
            } else {
                RecordLocationResolver.resolveOffline(
                    lat = Double.NaN,
                    lon = Double.NaN,
                    resorts = resorts,
                    categoryHint = categoryHint,
                    resortIdHint = resortIdHint ?: track.resortId,
                    regionNameHint = regionNameHint ?: track.regionName,
                    locationLabelHint = locationLabelHint ?: track.locationLabel,
                )
            }
        }

        val resolvedActivity = if (track.activityType == "ski" || track.activityType == "hike") {
            track.activityType
        } else if (resolved.category == RecordCategory.RESORT_3D) {
            "ski"
        } else {
            "hike"
        }

        val initial = track.copy(
            activityType = resolvedActivity,
            category = resolved.category,
            resortId = resolved.resortId,
            regionName = resolved.regionName,
            locationLabel = resolved.locationLabel,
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

    suspend fun autoResolveLocationIfMissing(
        trackId: String,
        resorts: List<ResortItem>,
        context: Context? = null,
    ): TrackEntity? = withContext(Dispatchers.IO) {
        val track = trackDao.getTrack(trackId) ?: return@withContext null
        if (!track.locationLabel.isNullOrBlank() && !track.regionName.isNullOrBlank()) {
            return@withContext track
        }
        val points = trackDao.getPoints(trackId)
        val coords = points.map { it.lat to it.lon }
        if (coords.isEmpty() && track.resortId.isNullOrBlank()) return@withContext track

        val explicitExploreHint = if (
            track.category == RecordCategory.EXPLORE &&
            track.resortId.isNullOrBlank() &&
            (!track.locationLabel.isNullOrBlank() || !track.regionName.isNullOrBlank())
        ) {
            RecordCategory.EXPLORE
        } else {
            null
        }
        val resolved = if (context != null) {
            RecordLocationResolver.resolveWithGeocoder(
                context = context,
                coords = coords,
                resorts = resorts,
                categoryHint = explicitExploreHint,
                resortIdHint = track.resortId,
                regionNameHint = track.regionName,
                locationLabelHint = track.locationLabel,
            )
        } else {
            val anchor = RecordLocationResolver.computeCentroid(coords) ?: coords.firstOrNull()
            RecordLocationResolver.resolveOffline(
                lat = anchor?.first ?: Double.NaN,
                lon = anchor?.second ?: Double.NaN,
                resorts = resorts,
                categoryHint = explicitExploreHint,
                resortIdHint = track.resortId,
                regionNameHint = track.regionName,
                locationLabelHint = track.locationLabel,
            )
        }

        val updated = track.copy(
            category = resolved.category,
            resortId = resolved.resortId,
            regionName = resolved.regionName,
            locationLabel = resolved.locationLabel,
        )
        if (updated != track) {
            trackDao.updateTrack(updated)
            return@withContext updated
        }
        track
    }

    suspend fun autoClassifyAllTracks(
        resorts: List<ResortItem>,
        context: Context? = null,
    ): Int = withContext(Dispatchers.IO) {
        val all = trackDao.getAllFinishedTracks()
        var updatedCount = 0
        for (t in all) {
            val needsUpdate = t.locationLabel.isNullOrBlank() ||
                t.regionName.isNullOrBlank() ||
                (t.resortId != null && t.category != RecordCategory.RESORT_3D)
            if (!needsUpdate) continue
            val before = t
            val after = autoResolveLocationIfMissing(t.id, resorts, context)
            if (after != null && after != before) {
                updatedCount++
            }
        }
        updatedCount
    }

    suspend fun renameTrack(trackId: String, title: String) = withContext(Dispatchers.IO) {
        val clean = title.trim()
        if (clean.isNotEmpty()) {
            trackDao.renameTrack(trackId, clean)
        }
    }

    suspend fun updateTrackMeta(
        trackId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
    ) = withContext(Dispatchers.IO) {
        val existing = trackDao.getTrack(trackId) ?: return@withContext
        val cleanTitle = title.trim().ifBlank { existing.title }
        val normalizedCat = RecordCategory.normalize(category, resortId)
        val cleanResortId = if (normalizedCat == RecordCategory.RESORT_3D) resortId?.takeIf { it.isNotBlank() } else null
        trackDao.updateTrackMeta(
            trackId = trackId,
            title = cleanTitle,
            category = normalizedCat,
            resortId = cleanResortId,
            regionName = regionName?.trim()?.takeIf { it.isNotBlank() },
            locationLabel = locationLabel?.trim()?.takeIf { it.isNotBlank() },
            notes = notes?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun setTrackStarred(trackId: String, isStarred: Boolean) = withContext(Dispatchers.IO) {
        trackDao.setTrackStarred(trackId, isStarred)
    }

    suspend fun batchUpdateOrganization(
        trackIds: List<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    ) = withContext(Dispatchers.IO) {
        if (trackIds.isEmpty()) return@withContext
        val normalizedCat = RecordCategory.normalize(category, resortId)
        val cleanResortId = if (normalizedCat == RecordCategory.RESORT_3D) resortId?.takeIf { it.isNotBlank() } else null
        trackDao.batchUpdateTracksOrganization(
            trackIds = trackIds,
            category = normalizedCat,
            resortId = cleanResortId,
            regionName = regionName?.trim()?.takeIf { it.isNotBlank() },
            locationLabel = locationLabel?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun deleteTrack(trackId: String) = withContext(Dispatchers.IO) {
        trackDao.deleteTrack(trackId)
    }

    suspend fun deleteTracks(trackIds: List<String>) = withContext(Dispatchers.IO) {
        if (trackIds.isNotEmpty()) {
            trackDao.deleteTracks(trackIds)
        }
    }
}
