package app.skiresort3d.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(track: TrackEntity)

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoint(point: TrackPointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<TrackPointEntity>)

    @Update
    suspend fun updatePoints(points: List<TrackPointEntity>)

    @Query("DELETE FROM track_segments WHERE trackId = :trackId")
    suspend fun deleteSegmentsForTrack(trackId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<TrackSegmentEntity>)

    @Transaction
    suspend fun replaceSegments(trackId: String, segments: List<TrackSegmentEntity>) {
        deleteSegmentsForTrack(trackId)
        if (segments.isNotEmpty()) {
            insertSegments(segments)
        }
    }

    @Transaction
    suspend fun insertTrackWithPoints(track: TrackEntity, points: List<TrackPointEntity>) {
        insertTrack(track)
        if (points.isNotEmpty()) {
            insertPoints(points)
        }
    }

    @Transaction
    suspend fun saveRecomputedStatsIfPresent(
        trackId: String,
        updatedTrack: TrackEntity,
        updatedPoints: List<TrackPointEntity>,
        segments: List<TrackSegmentEntity>,
    ): Boolean {
        if (getTrack(trackId) == null) return false
        if (updatedPoints.isNotEmpty()) {
            updatePoints(updatedPoints)
        }
        updateTrack(updatedTrack)
        replaceSegments(trackId, segments)
        return true
    }

    @Query("SELECT * FROM tracks WHERE isFinished = 1 ORDER BY startedAtMs DESC")
    fun observeFinishedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFinished = 1 ORDER BY startedAtMs DESC")
    suspend fun getAllFinishedTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks ORDER BY startedAtMs DESC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    fun observeTrack(trackId: String): Flow<TrackEntity?>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getTrack(trackId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE isFinished = 0 ORDER BY startedAtMs DESC LIMIT 1")
    suspend fun findLatestUnfinishedTrack(): TrackEntity?

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY timestampMs ASC, id ASC")
    suspend fun getPoints(trackId: String): List<TrackPointEntity>

    @Query("SELECT * FROM track_segments WHERE trackId = :trackId ORDER BY segmentIndex ASC")
    suspend fun getSegments(trackId: String): List<TrackSegmentEntity>

    @Query("UPDATE tracks SET title = :title WHERE id = :trackId")
    suspend fun renameTrack(trackId: String, title: String)

    @Query(
        """
        UPDATE tracks
        SET title = :title,
            category = :category,
            resortId = :resortId,
            regionName = :regionName,
            locationLabel = :locationLabel,
            notes = :notes
        WHERE id = :trackId
        """,
    )
    suspend fun updateTrackMeta(
        trackId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
    )

    @Query("UPDATE tracks SET isStarred = :isStarred WHERE id = :trackId")
    suspend fun setTrackStarred(trackId: String, isStarred: Boolean)

    @Query(
        """
        UPDATE tracks
        SET category = :category,
            resortId = :resortId,
            regionName = :regionName,
            locationLabel = :locationLabel
        WHERE id IN (:trackIds)
        """,
    )
    suspend fun batchUpdateTracksOrganization(
        trackIds: List<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    )

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrack(trackId: String)

    @Query("DELETE FROM tracks WHERE id IN (:trackIds)")
    suspend fun deleteTracks(trackIds: List<String>)
}
