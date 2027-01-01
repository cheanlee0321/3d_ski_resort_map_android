package app.skiresort3d.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "relive_projects")
data class ReliveProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val engineHint: String,
    val resortId: String?,
    val projectJson: String,
    val mediaUrisJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)
