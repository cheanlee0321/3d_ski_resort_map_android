package app.skiresort3d.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        TrackPointEntity::class,
        TrackSegmentEntity::class,
        RouteEntity::class,
        ReliveProjectEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class SkiResortDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun routeDao(): RouteDao
    abstract fun reliveProjectDao(): ReliveProjectDao

    companion object {
        @Volatile
        private var INSTANCE: SkiResortDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `routes` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `activityType` TEXT NOT NULL,
                        `resortId` TEXT,
                        `locationLabel` TEXT,
                        `waypointsJson` TEXT NOT NULL,
                        `totalDistanceM` REAL NOT NULL,
                        `totalAscentM` REAL NOT NULL,
                        `totalDescentM` REAL NOT NULL,
                        `estimatedDurationSec` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `relive_projects` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `engineHint` TEXT NOT NULL,
                        `resortId` TEXT,
                        `projectJson` TEXT NOT NULL,
                        `mediaUrisJson` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'explore'")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `regionName` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `notes` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `isStarred` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `tracks` SET `category` = 'resort3d' WHERE `resortId` IS NOT NULL AND `resortId` != ''")

                db.execSQL("ALTER TABLE `routes` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'explore'")
                db.execSQL("ALTER TABLE `routes` ADD COLUMN `regionName` TEXT")
                db.execSQL("ALTER TABLE `routes` ADD COLUMN `notes` TEXT")
                db.execSQL("ALTER TABLE `routes` ADD COLUMN `isStarred` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `routes` SET `category` = 'resort3d' WHERE `resortId` IS NOT NULL AND `resortId` != ''")
            }
        }

        fun getInstance(context: Context): SkiResortDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SkiResortDatabase::class.java,
                    "ski_resort_3d.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
