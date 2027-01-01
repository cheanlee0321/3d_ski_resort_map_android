package app.skiresort3d.data.db

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface ReliveProjectDao {
    @Upsert
    suspend fun upsert(project: ReliveProjectEntity)

    @Query("SELECT * FROM relive_projects ORDER BY updatedAtMs DESC")
    suspend fun getAll(): List<ReliveProjectEntity>

    @Query("SELECT * FROM relive_projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ReliveProjectEntity?

    @Query("DELETE FROM relive_projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

fun takePersistableReadPermission(context: Context, uri: Uri): Boolean {
    return try {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        true
    } catch (_: SecurityException) {
        false
    } catch (_: UnsupportedOperationException) {
        false
    }
}
