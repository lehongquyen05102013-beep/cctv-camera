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
        RecordingEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class VmsDatabase : RoomDatabase() {
    abstract fun cameraDao(): CameraDao
    abstract fun layoutDao(): LayoutDao
    abstract fun ptzPresetDao(): PtzPresetDao
    abstract fun eventDao(): EventDao
    abstract fun connectionLogDao(): ConnectionLogDao
    abstract fun recordingDao(): RecordingDao

    companion object {
        @Volatile
        private var INSTANCE: VmsDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cameras ADD COLUMN imagingServiceUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cameras ADD COLUMN videoSourceToken TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): VmsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VmsDatabase::class.java,
                    "cctv_vms_local.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}
