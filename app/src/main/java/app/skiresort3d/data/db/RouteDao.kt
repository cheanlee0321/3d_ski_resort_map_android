package app.skiresort3d.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RouteDao {
    @Query("SELECT * FROM routes ORDER BY updatedAtMs DESC")
    fun observeAllRoutes(): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes ORDER BY updatedAtMs DESC")
    suspend fun getAllRoutes(): List<RouteEntity>

    @Query("SELECT * FROM routes WHERE resortId = :resortId ORDER BY updatedAtMs DESC")
    fun observeRoutesForResort(resortId: String): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes WHERE id = :routeId")
    suspend fun getRoute(routeId: String): RouteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoute(route: RouteEntity)

    @Query(
        """
        UPDATE routes
        SET title = :title,
            category = :category,
            resortId = :resortId,
            regionName = :regionName,
            locationLabel = :locationLabel,
            notes = :notes,
            updatedAtMs = :updatedAtMs
        WHERE id = :routeId
        """,
    )
    suspend fun updateRouteMeta(
        routeId: String,
        title: String,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
        notes: String?,
        updatedAtMs: Long,
    )

    @Query("UPDATE routes SET isStarred = :isStarred WHERE id = :routeId")
    suspend fun setRouteStarred(routeId: String, isStarred: Boolean)

    @Query(
        """
        UPDATE routes
        SET category = :category,
            resortId = :resortId,
            regionName = :regionName,
            locationLabel = :locationLabel
        WHERE id IN (:routeIds)
        """,
    )
    suspend fun batchUpdateRoutesOrganization(
        routeIds: List<String>,
        category: String,
        resortId: String?,
        regionName: String?,
        locationLabel: String?,
    )

    @Query("DELETE FROM routes WHERE id = :routeId")
    suspend fun deleteRoute(routeId: String)

    @Query("DELETE FROM routes WHERE id IN (:routeIds)")
    suspend fun deleteRoutes(routeIds: List<String>)
}
