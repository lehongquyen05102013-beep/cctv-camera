package com.example.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CameraDao {
    @Query("SELECT * FROM cameras ORDER BY sortOrder ASC, createdAt DESC")
    fun observeAll(): Flow<List<CameraEntity>>

    @Query("SELECT * FROM cameras ORDER BY sortOrder ASC, createdAt DESC")
    suspend fun getAllOnce(): List<CameraEntity>

    @Query("SELECT COUNT(*) FROM cameras")
    suspend fun count(): Int

    @Query("SELECT * FROM cameras WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CameraEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CameraEntity): Long

    @Update
    suspend fun update(entity: CameraEntity)

    @Query("DELETE FROM cameras WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        """
        UPDATE cameras
        SET status = :status,
            lastLatencyMs = :latencyMs,
            packetLossPct = :packetLossPct,
            lastBitrateKbps = :bitrateKbps,
            lastFps = :fps,
            resolution = CASE WHEN :resolution != '' THEN :resolution ELSE resolution END,
            reconnectAttempts = :reconnectAttempts,
            lastCheckedAt = :checkedAt,
            lastOnlineAt = CASE WHEN :status = 'ONLINE' THEN :checkedAt ELSE lastOnlineAt END,
            lastError = :error
        WHERE id = :id
        """
    )
    suspend fun updateTelemetry(
        id: Long,
        status: String,
        latencyMs: Int,
        packetLossPct: Float,
        bitrateKbps: Int,
        fps: Float,
        resolution: String,
        reconnectAttempts: Int,
        checkedAt: Long,
        error: String
    )

    @Query(
        """
        UPDATE cameras
        SET ptzServiceUrl = :ptzServiceUrl,
            imagingServiceUrl = :imagingServiceUrl,
            mainProfileToken = :mainProfileToken,
            subProfileToken = CASE WHEN :subProfileToken != '' THEN :subProfileToken ELSE subProfileToken END,
            videoSourceToken = CASE WHEN :videoSourceToken != '' THEN :videoSourceToken ELSE videoSourceToken END,
            mainStreamUrl = CASE WHEN :mainStreamUrl != '' THEN :mainStreamUrl ELSE mainStreamUrl END,
            subStreamUrl = CASE WHEN :subStreamUrl != '' THEN :subStreamUrl ELSE subStreamUrl END,
            supportsPtz = :supportsPtz,
            supportsOnvif = 1,
            supportsPrivacyMask = :supportsPrivacyMask,
            manufacturer = CASE WHEN :manufacturer != '' THEN :manufacturer ELSE manufacturer END,
            model = CASE WHEN :model != '' THEN :model ELSE model END,
            firmware = CASE WHEN :firmware != '' THEN :firmware ELSE firmware END,
            serialNumber = CASE WHEN :serialNumber != '' THEN :serialNumber ELSE serialNumber END,
            hardwareId = CASE WHEN :hardwareId != '' THEN :hardwareId ELSE hardwareId END
        WHERE id = :id
        """
    )
    suspend fun updateOnvifMetadata(
        id: Long,
        ptzServiceUrl: String,
        imagingServiceUrl: String,
        mainProfileToken: String,
        subProfileToken: String,
        videoSourceToken: String,
        mainStreamUrl: String,
        subStreamUrl: String,
        supportsPtz: Boolean,
        supportsPrivacyMask: Boolean,
        manufacturer: String,
        model: String,
        firmware: String,
        serialNumber: String,
        hardwareId: String
    )

    @Query(
        """
        UPDATE cameras
        SET ptzProtocol = :ptzProtocol,
            vapixBaseUrl = :vapixBaseUrl,
            vapixChannel = :vapixChannel,
            supportsPtz = CASE WHEN :supportsPtz THEN 1 ELSE supportsPtz END
        WHERE id = :id
        """
    )
    suspend fun updatePtzConfig(
        id: Long,
        ptzProtocol: String,
        vapixBaseUrl: String,
        vapixChannel: Int,
        supportsPtz: Boolean
    )

    @Query(
        """
        UPDATE cameras
        SET brandId = :brandId,
            modelProfileId = :modelProfileId,
            detectedProtocol = :detectedProtocol,
            capabilitiesJson = :capabilitiesJson
        WHERE id = :id
        """
    )
    suspend fun updateDeviceProfileMetadata(
        id: Long,
        brandId: String,
        modelProfileId: String,
        detectedProtocol: String,
        capabilitiesJson: String
    )
}

@Dao
interface LayoutDao {
    @Query("SELECT * FROM layouts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<LayoutEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LayoutEntity): Long

    @Query("DELETE FROM layouts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PtzPresetDao {
    @Query("SELECT * FROM ptz_presets WHERE cameraId = :cameraId ORDER BY isHome DESC, name ASC")
    fun observeForCamera(cameraId: Long): Flow<List<PtzPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PtzPresetEntity): Long

    @Query("DELETE FROM ptz_presets WHERE cameraId = :cameraId AND token = :token")
    suspend fun deleteByToken(cameraId: Long, token: String)

    @Query("DELETE FROM ptz_presets WHERE cameraId = :cameraId")
    suspend fun deleteAllForCamera(cameraId: Long)
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events ORDER BY timestamp DESC LIMIT 500")
    fun observeRecent(): Flow<List<EventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: EventEntity): Long

    @Query("UPDATE events SET acknowledged = 1 WHERE id = :id")
    suspend fun acknowledge(id: Long)

    @Query("UPDATE events SET acknowledged = 1")
    suspend fun acknowledgeAll()

    @Query("DELETE FROM events")
    suspend fun clearAll()
}

@Dao
interface ConnectionLogDao {
    @Query("SELECT * FROM connection_logs ORDER BY timestamp DESC LIMIT 600")
    fun observeRecent(): Flow<List<ConnectionLogEntity>>

    @Query("SELECT * FROM connection_logs WHERE cameraId = :cameraId ORDER BY timestamp DESC LIMIT 120")
    fun observeForCamera(cameraId: Long): Flow<List<ConnectionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConnectionLogEntity): Long

    @Query("DELETE FROM connection_logs WHERE timestamp < :olderThan")
    suspend fun pruneOlderThan(olderThan: Long)
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<RecordingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RecordingEntity): Long

    @Delete
    suspend fun delete(entity: RecordingEntity)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AiDetectionHistoryDao {
    @Query("SELECT * FROM ai_detection_history ORDER BY timestamp DESC LIMIT 400")
    fun observeRecent(): Flow<List<AiDetectionHistoryEntity>>

    @Query("SELECT * FROM ai_detection_history WHERE cameraId = :cameraId ORDER BY timestamp DESC LIMIT 200")
    fun observeForCamera(cameraId: Long): Flow<List<AiDetectionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AiDetectionHistoryEntity): Long

    @Query("DELETE FROM ai_detection_history WHERE timestamp < :olderThan")
    suspend fun pruneOlderThan(olderThan: Long)

    @Query("DELETE FROM ai_detection_history")
    suspend fun clearAll()
}
