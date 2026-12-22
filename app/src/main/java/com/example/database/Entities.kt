package com.example.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "cameras", indices = [Index(value = ["zone"]), Index(value = ["siteName"])])
data class CameraEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val zone: String = "Mặc định",
    val siteName: String = "Địa điểm chính",
    val host: String,
    val rtspPort: Int = 554,
    val onvifPort: Int = 80,
    val useTls: Boolean = false,
    val connectionType: String = "RTSP",
    val mainStreamUrl: String,
    val subStreamUrl: String = "",
    val onvifServiceUrl: String = "",
    val ptzServiceUrl: String = "",
    val imagingServiceUrl: String = "",
    val ptzProtocol: String = "AUTO",
    val vapixBaseUrl: String = "",
    val vapixChannel: Int = 1,
    val mainProfileToken: String = "",
    val subProfileToken: String = "",
    val videoSourceToken: String = "",
    val username: String = "",
    /** Encrypted via Android Keystore AES-256-GCM. Never plaintext. */
    val encryptedPassword: String = "",
    val certPinSha256: String = "",
    val supportsPtz: Boolean = false,
    val supportsOnvif: Boolean = false,
    val supportsPrivacyMask: Boolean = false,
    val manufacturer: String = "",
    val model: String = "",
    val firmware: String = "",
    val serialNumber: String = "",
    val hardwareId: String = "",
    val serverBanner: String = "",
    val brandId: String = "",
    val modelProfileId: String = "",
    val detectedProtocol: String = "",
    val capabilitiesJson: String = "",
    val status: String = "UNKNOWN",
    val lastLatencyMs: Int = -1,
    val packetLossPct: Float = 0f,
    val lastBitrateKbps: Int = 0,
    val lastFps: Float = 0f,
    val resolution: String = "",
    val autoReconnect: Boolean = true,
    val reconnectAttempts: Int = 0,
    val lastCheckedAt: Long = 0L,
    val lastOnlineAt: Long = 0L,
    val lastError: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "layouts")
data class LayoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val gridSlots: Int,
    /** Comma-separated camera IDs preserving exact slot ordering. */
    val cameraIdsCsv: String,
    val rotationSeconds: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ptz_presets", indices = [Index(value = ["cameraId"])])
data class PtzPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cameraId: Long,
    val token: String,
    val name: String,
    val isHome: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "events", indices = [Index(value = ["cameraId"]), Index(value = ["timestamp"])])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cameraId: Long? = null,
    val cameraName: String = "Hệ thống",
    val type: String,
    val severity: String,
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val acknowledged: Boolean = false
)

@Entity(
    tableName = "connection_logs",
    indices = [Index(value = ["cameraId"]), Index(value = ["timestamp"])]
)
data class ConnectionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cameraId: Long,
    val cameraName: String,
    val status: String,
    val latencyMs: Int,
    val packetLossPct: Float,
    val bitrateKbps: Int,
    val fps: Float,
    val detail: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "recordings",
    indices = [Index(value = ["cameraId"]), Index(value = ["timestamp"])]
)
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cameraId: Long?,
    val cameraName: String,
    val type: String, // "SNAPSHOT" or "VIDEO"
    val filePath: String,
    val mimeType: String,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val resolution: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ai_detection_history",
    indices = [Index(value = ["cameraId"]), Index(value = ["timestamp"]), Index(value = ["categoryGroup"])]
)
data class AiDetectionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cameraId: Long,
    val cameraName: String,
    val trackId: Int,
    val classLabel: String,
    val categoryGroup: String,
    val confidence: Float,
    val source: String, // "YOLO_ONNX" or "MOTION_BLOB"
    val ptzTriggered: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
