package com.example.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CameraEntity::class,
        LayoutEntity::class,
        PtzPresetEntity::class,
        EventEntity::class,
        ConnectionLogEntity::class,
        RecordingEntity::class,
        AiDetectionHistoryEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class VmsDatabase : RoomDatabase() {
    abstract fun cameraDao(): CameraDao
    abstract fun layoutDao(): LayoutDao
    abstract fun ptzPresetDao(): PtzPresetDao
    abstract fun eventDao(): EventDao
    abstract fun connectionLogDao(): ConnectionLogDao
    abstract fun recordingDao(): RecordingDao
    abstract fun aiDetectionHistoryDao(): AiDetectionHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: VmsDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cameras ADD COLUMN imagingServiceUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cameras ADD COLUMN videoSourceToken TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cameras ADD COLUMN ptzProtocol TEXT NOT NULL DEFAULT 'AUTO'")
                db.execSQL("ALTER TABLE cameras ADD COLUMN vapixBaseUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cameras ADD COLUMN vapixChannel INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_detection_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `cameraId` INTEGER NOT NULL,
                        `cameraName` TEXT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `classLabel` TEXT NOT NULL,
                        `categoryGroup` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `ptzTriggered` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_detection_history_cameraId` ON `ai_detection_history` (`cameraId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_detection_history_timestamp` ON `ai_detection_history` (`timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_detection_history_categoryGroup` ON `ai_detection_history` (`categoryGroup`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cameras ADD COLUMN brandId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cameras ADD COLUMN modelProfileId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cameras ADD COLUMN detectedProtocol TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cameras ADD COLUMN capabilitiesJson TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): VmsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VmsDatabase::class.java,
                    "cctv_vms_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build().also { INSTANCE = it }
            }
        }
    }
}
