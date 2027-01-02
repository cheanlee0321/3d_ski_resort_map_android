package app.skiresort3d.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.skiresort3d.data.model.RecordCategory

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val activityType: String, // "ski" | "hike"
    val source: String, // "recorded" | "imported"
    val resortId: String? = null,
    val locationLabel: String? = null,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val isFinished: Boolean = false,
    val totalDistanceM: Double = 0.0,
    val skiDescentDistanceM: Double = 0.0,
    val skiVerticalDropM: Double = 0.0,
    val skiRunCount: Int = 0,
    val liftAscentM: Double = 0.0,
    val walkAscentM: Double = 0.0,
    val hikeAscentM: Double = 0.0,
    val hikeDescentM: Double = 0.0,
    val durationSec: Long = 0L,
    val movingSec: Long = 0L,
    val maxSpeedKmh: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val minEleM: Double? = null,
    val maxEleM: Double? = null,
    val demCorrected: Boolean = false,
    val pointCount: Int = 0,
    val category: String = if (!resortId.isNullOrBlank()) RecordCategory.RESORT_3D else RecordCategory.EXPLORE,
    val regionName: String? = null,
    val notes: String? = null,
    val isStarred: Boolean = false,
)

@Entity(
    tableName = "track_points",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["trackId", "timestampMs"]),
    ],
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val rawEleM: Double? = null,
    val filteredEleM: Double? = null,
    val pressureHpa: Double? = null,
    val speedMps: Double? = null,
    val accuracyM: Float? = null,
    val isPauseResumeBreak: Boolean = false,
)

@Entity(
    tableName = "track_segments",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["trackId", "segmentIndex"]),
    ],
)
data class TrackSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val segmentIndex: Int,
    val kind: String, // ski: "run"|"lift"|"walk"|"idle" ; hike: "moving"|"rest"
    val startIndex: Int,
    val endIndex: Int,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val distanceM: Double,
    val eleGainM: Double,
    val eleLossM: Double,
    val maxSpeedKmh: Double,
    val avgSpeedKmh: Double,
)
