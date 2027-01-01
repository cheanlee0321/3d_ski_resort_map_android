package app.skiresort3d.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "routes")
data class RouteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val activityType: String, // "ski" | "hike"
    val resortId: String? = null,
    val locationLabel: String? = null,
    val waypointsJson: String,
    val totalDistanceM: Double = 0.0,
    val totalAscentM: Double = 0.0,
    val totalDescentM: Double = 0.0,
    val estimatedDurationSec: Long = 0L,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)
