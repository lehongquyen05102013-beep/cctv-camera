package com.example.camera

/**
 * Core domain models for CCTV VMS camera management, health telemetry, and grid layouts.
 */
enum class CameraStatus(val labelVi: String) {
    ONLINE("Trực tuyến"),
    CONNECTING("Đang kết nối"),
    OFFLINE("Ngoại tuyến"),
    UNKNOWN("Chưa kiểm tra")
}

enum class StreamQuality(val labelVi: String) {
    MAIN("Luồng chính"),
    SUB("Luồng phụ"),
    AUTO("Tự động")
}

enum class GridMode(val slots: Int, val columns: Int, val label: String) {
    SINGLE(1, 1, "1"),
    QUAD(4, 2, "4"),
    NINE(9, 3, "9"),
    SIXTEEN(16, 4, "16")
}

enum class AlertSeverity(val labelVi: String) {
    INFO("Thông tin"),
    WARNING("Cảnh báo"),
    CRITICAL("Nghiêm trọng")
}

enum class ConnectionType(val labelVi: String) {
    RTSP("RTSP"),
    ONVIF("ONVIF"),
    IP("IP / TCP"),
    DDNS("DDNS")
}

enum class PtzProtocol(val labelVi: String) {
    AUTO("Tự động (ONVIF / VAPIX)"),
    ONVIF("ONVIF PTZ"),
    VAPIX("Axis VAPIX")
}

data class CameraDevice(
    val id: Long = 0,
    val name: String,
    val zone: String = "Mặc định",
    val siteName: String = "Địa điểm chính",
    val host: String,
    val rtspPort: Int = 554,
    val onvifPort: Int = 80,
    val useTls: Boolean = false,
    val connectionType: ConnectionType = ConnectionType.RTSP,
    val mainStreamUrl: String,
    val subStreamUrl: String = "",
    val onvifServiceUrl: String = "",
    val ptzServiceUrl: String = "",
    val imagingServiceUrl: String = "",
    val ptzProtocol: PtzProtocol = PtzProtocol.AUTO,
    val vapixBaseUrl: String = "",
    val vapixChannel: Int = 1,
    val mainProfileToken: String = "",
    val subProfileToken: String = "",
    val videoSourceToken: String = "",
    val username: String = "",
    val passwordPlain: String = "",
    val hasEncryptedPassword: Boolean = false,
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
    val status: CameraStatus = CameraStatus.UNKNOWN,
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
) {
    val activeHealthScore: Int
        get() = CameraHealthEvaluator.computeScore(
            status = status,
            latencyMs = lastLatencyMs,
            packetLossPct = packetLossPct,
            fps = lastFps,
            reconnectAttempts = reconnectAttempts
        )

    val signalQualityLabel: String
        get() = CameraHealthEvaluator.signalQualityLabel(status, lastLatencyMs, packetLossPct)

    fun effectiveStreamUrl(quality: StreamQuality, lowBandwidth: Boolean): String {
        val chosen = when {
            lowBandwidth && subStreamUrl.isNotBlank() -> subStreamUrl
            quality == StreamQuality.SUB && subStreamUrl.isNotBlank() -> subStreamUrl
            else -> mainStreamUrl
        }
        return chosen.ifBlank { mainStreamUrl }
    }
}

object CameraHealthEvaluator {
    fun computeScore(
        status: CameraStatus,
        latencyMs: Int,
        packetLossPct: Float,
        fps: Float,
        reconnectAttempts: Int
    ): Int {
        if (status == CameraStatus.OFFLINE) return 0
        if (status == CameraStatus.UNKNOWN) return 0
        var score = 100
        if (status == CameraStatus.CONNECTING) score -= 45
        when {
            latencyMs < 0 -> score -= 10
            latencyMs > 500 -> score -= 35
            latencyMs > 200 -> score -= 20
            latencyMs > 80 -> score -= 8
        }
        score -= (packetLossPct * 1.5f).toInt().coerceAtMost(40)
        if (fps > 0f && fps < 8f) score -= 15
        score -= (reconnectAttempts * 5).coerceAtMost(20)
        return score.coerceIn(0, 100)
    }

    fun signalQualityLabel(
        status: CameraStatus,
        latencyMs: Int,
        packetLossPct: Float
    ): String = when {
        status == CameraStatus.OFFLINE -> "Mất tín hiệu"
        status == CameraStatus.UNKNOWN -> "Chưa đo"
        status == CameraStatus.CONNECTING -> "Đang kết nối"
        latencyMs in 0..60 && packetLossPct < 1f -> "Xuất sắc"
        latencyMs in 0..150 && packetLossPct < 5f -> "Tốt"
        latencyMs in 0..350 && packetLossPct < 15f -> "Trung bình"
        else -> "Yếu"
    }
}

object SmartLayoutEngine {
    /**
     * Orders cameras prioritizing Online status, then Connecting, then Alerts/Offline,
     * grouped nicely by site and zone.
     */
    fun arrangeSmart(cameras: List<CameraDevice>): List<CameraDevice> {
        return cameras.sortedWith(
            compareBy<CameraDevice> {
                when (it.status) {
                    CameraStatus.ONLINE -> 0
                    CameraStatus.CONNECTING -> 1
                    CameraStatus.UNKNOWN -> 2
                    CameraStatus.OFFLINE -> 3
                }
            }
                .thenBy { it.siteName.lowercase() }
                .thenBy { it.zone.lowercase() }
                .thenBy { it.name.lowercase() }
        )
    }

    fun swapSlots(list: List<Long>, fromIndex: Int, toIndex: Int): List<Long> {
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return list
        val mutable = list.toMutableList()
        val temp = mutable[fromIndex]
        mutable[fromIndex] = mutable[toIndex]
        mutable[toIndex] = temp
        return mutable
    }
}
