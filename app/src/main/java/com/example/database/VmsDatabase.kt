package com.example.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CameraEntity::class,
        LayoutEntity::class,
        PtzPresetEntity::class,
        EventEntity::class,
        ConnectionLogEntity::class,
        RecordingEntity::class
    ],
    version = 1,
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

        fun getInstance(context: Context): VmsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VmsDatabase::class.java,
                    "cctv_vms_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
