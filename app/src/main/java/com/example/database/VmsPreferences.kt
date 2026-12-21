package com.example.database

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vmsDataStore by preferencesDataStore(name = "cctv_vms_prefs")

data class VmsSettings(
    val pinEnabled: Boolean = false,
    val pinHashB64: String = "",
    val pinSaltB64: String = "",
    val autoLockSeconds: Int = 60,
    val lowBandwidthMode: Boolean = false,
    val autoStreamQuality: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val watchdogIntervalSeconds: Int = 30,
    val storageWarnThresholdMb: Int = 512,
    val allowExternalTransmission: Boolean = false,
    val preferredRotationSeconds: Int = 0,
    val preferTcpRtsp: Boolean = true,
    // Autotracking settings
    val autoTrackingEnabled: Boolean = false,
    val autoTrackingMode: String = "AUTO", // AUTO | VAPIX | ONVIF
    val autoTrackingSensitivity: Int = 6,   // 1..10
    val autoTrackingDeadzone: Float = 0.16f,
    val autoTrackingMaxSpeed: Float = 0.65f,
    val autoTrackingCooldownMs: Int = 900,
    val autoTrackingInvertPan: Boolean = false,
    val autoTrackingInvertTilt: Boolean = false,
    val autoTrackingReturnHomeSec: Int = 0, // 0 = off
    val showTrackingOverlay: Boolean = true,
    // PTZ / VAPIX & Live View UX settings
    val defaultPtzProtocol: String = "AUTO", // AUTO | ONVIF | VAPIX
    val ptzPulseMs: Int = 180,
    val keepScreenOnLive: Boolean = true,
    val showTelemetryHud: Boolean = true,
    val autoReconnectOnError: Boolean = true,
    // AI Auto Tracking (On-Device YOLO ONNX + ByteTrack)
    val aiEnabled: Boolean = false,
    val aiPtzAutoTrackEnabled: Boolean = false,
    val aiPtzPermissionGranted: Boolean = false,
    val aiMultiObjectTracking: Boolean = true,
    val aiTargetClassesCsv: String = "PERSON,CAR,MOTORCYCLE,BICYCLE,VEHICLE_OTHER,ANIMAL",
    val aiConfidenceThreshold: Float = 0.45f,
    val aiAnalysisFps: Int = 4,
    val aiInputSize: Int = 320,
    val aiUseNnapi: Boolean = false,
    val aiActiveModelPath: String = "",
    val aiThermalThrottleEnabled: Boolean = true,
    val aiControlZoneMargin: Float = 0.05f
)

class VmsPreferences(private val context: Context) {
    private object Keys {
        val PIN_ENABLED = booleanPreferencesKey("pin_enabled")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val AUTO_LOCK_SEC = intPreferencesKey("auto_lock_sec")
        val LOW_BANDWIDTH = booleanPreferencesKey("low_bandwidth")
        val AUTO_QUALITY = booleanPreferencesKey("auto_quality")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val WATCHDOG_SEC = intPreferencesKey("watchdog_interval_sec")
        val STORAGE_WARN_MB = intPreferencesKey("storage_warn_mb")
        val EXTERNAL_CONSENT = booleanPreferencesKey("external_consent")
        val ROTATION_SEC = intPreferencesKey("rotation_sec")
        val PREFER_TCP_RTSP = booleanPreferencesKey("prefer_tcp_rtsp")

        val AT_ENABLED = booleanPreferencesKey("at_enabled")
        val AT_MODE = stringPreferencesKey("at_mode")
        val AT_SENSITIVITY = intPreferencesKey("at_sensitivity")
        val AT_DEADZONE = floatPreferencesKey("at_deadzone")
        val AT_MAX_SPEED = floatPreferencesKey("at_max_speed")
        val AT_COOLDOWN_MS = intPreferencesKey("at_cooldown_ms")
        val AT_INVERT_PAN = booleanPreferencesKey("at_invert_pan")
        val AT_INVERT_TILT = booleanPreferencesKey("at_invert_tilt")
        val AT_RETURN_HOME_SEC = intPreferencesKey("at_return_home_sec")
        val AT_SHOW_OVERLAY = booleanPreferencesKey("at_show_overlay")

        val DEFAULT_PTZ_PROTO = stringPreferencesKey("default_ptz_protocol")
        val PTZ_PULSE_MS = intPreferencesKey("ptz_pulse_ms")
        val KEEP_SCREEN_ON_LIVE = booleanPreferencesKey("keep_screen_on_live")
        val SHOW_TELEMETRY_HUD = booleanPreferencesKey("show_telemetry_hud")
        val AUTO_RECONNECT_ERROR = booleanPreferencesKey("auto_reconnect_error")

        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val AI_PTZ_AUTO_TRACK = booleanPreferencesKey("ai_ptz_auto_track")
        val AI_PTZ_PERMISSION = booleanPreferencesKey("ai_ptz_permission_granted")
        val AI_MULTI_OBJECT = booleanPreferencesKey("ai_multi_object_tracking")
        val AI_TARGET_CLASSES = stringPreferencesKey("ai_target_classes_csv")
        val AI_CONFIDENCE = floatPreferencesKey("ai_confidence_threshold")
        val AI_FPS = intPreferencesKey("ai_analysis_fps")
        val AI_INPUT_SIZE = intPreferencesKey("ai_input_size")
        val AI_USE_NNAPI = booleanPreferencesKey("ai_use_nnapi")
        val AI_MODEL_PATH = stringPreferencesKey("ai_active_model_path")
        val AI_THERMAL_THROTTLE = booleanPreferencesKey("ai_thermal_throttle")
        val AI_ZONE_MARGIN = floatPreferencesKey("ai_control_zone_margin")
    }

    val settings: Flow<VmsSettings> = context.vmsDataStore.data.map { prefs ->
        VmsSettings(
            pinEnabled = prefs[Keys.PIN_ENABLED] ?: false,
            pinHashB64 = prefs[Keys.PIN_HASH] ?: "",
            pinSaltB64 = prefs[Keys.PIN_SALT] ?: "",
            autoLockSeconds = prefs[Keys.AUTO_LOCK_SEC] ?: 60,
            lowBandwidthMode = prefs[Keys.LOW_BANDWIDTH] ?: false,
            autoStreamQuality = prefs[Keys.AUTO_QUALITY] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            watchdogIntervalSeconds = prefs[Keys.WATCHDOG_SEC] ?: 30,
            storageWarnThresholdMb = prefs[Keys.STORAGE_WARN_MB] ?: 512,
            allowExternalTransmission = prefs[Keys.EXTERNAL_CONSENT] ?: false,
            preferredRotationSeconds = prefs[Keys.ROTATION_SEC] ?: 0,
            preferTcpRtsp = prefs[Keys.PREFER_TCP_RTSP] ?: true,
            autoTrackingEnabled = prefs[Keys.AT_ENABLED] ?: false,
            autoTrackingMode = prefs[Keys.AT_MODE] ?: "AUTO",
            autoTrackingSensitivity = prefs[Keys.AT_SENSITIVITY] ?: 6,
            autoTrackingDeadzone = prefs[Keys.AT_DEADZONE] ?: 0.16f,
            autoTrackingMaxSpeed = prefs[Keys.AT_MAX_SPEED] ?: 0.65f,
            autoTrackingCooldownMs = prefs[Keys.AT_COOLDOWN_MS] ?: 900,
            autoTrackingInvertPan = prefs[Keys.AT_INVERT_PAN] ?: false,
            autoTrackingInvertTilt = prefs[Keys.AT_INVERT_TILT] ?: false,
            autoTrackingReturnHomeSec = prefs[Keys.AT_RETURN_HOME_SEC] ?: 0,
            showTrackingOverlay = prefs[Keys.AT_SHOW_OVERLAY] ?: true,
            defaultPtzProtocol = prefs[Keys.DEFAULT_PTZ_PROTO] ?: "AUTO",
            ptzPulseMs = prefs[Keys.PTZ_PULSE_MS] ?: 180,
            keepScreenOnLive = prefs[Keys.KEEP_SCREEN_ON_LIVE] ?: true,
            showTelemetryHud = prefs[Keys.SHOW_TELEMETRY_HUD] ?: true,
            autoReconnectOnError = prefs[Keys.AUTO_RECONNECT_ERROR] ?: true,
            aiEnabled = prefs[Keys.AI_ENABLED] ?: false,
            aiPtzAutoTrackEnabled = prefs[Keys.AI_PTZ_AUTO_TRACK] ?: false,
            aiPtzPermissionGranted = prefs[Keys.AI_PTZ_PERMISSION] ?: false,
            aiMultiObjectTracking = prefs[Keys.AI_MULTI_OBJECT] ?: true,
            aiTargetClassesCsv = prefs[Keys.AI_TARGET_CLASSES] ?: "PERSON,CAR,MOTORCYCLE,BICYCLE,VEHICLE_OTHER,ANIMAL",
            aiConfidenceThreshold = prefs[Keys.AI_CONFIDENCE] ?: 0.45f,
            aiAnalysisFps = prefs[Keys.AI_FPS] ?: 4,
            aiInputSize = prefs[Keys.AI_INPUT_SIZE] ?: 320,
            aiUseNnapi = prefs[Keys.AI_USE_NNAPI] ?: false,
            aiActiveModelPath = prefs[Keys.AI_MODEL_PATH] ?: "",
            aiThermalThrottleEnabled = prefs[Keys.AI_THERMAL_THROTTLE] ?: true,
            aiControlZoneMargin = prefs[Keys.AI_ZONE_MARGIN] ?: 0.05f
        )
    }

    suspend fun setPin(enabled: Boolean, hashB64: String, saltB64: String) {
        context.vmsDataStore.edit {
            it[Keys.PIN_ENABLED] = enabled
            it[Keys.PIN_HASH] = hashB64
            it[Keys.PIN_SALT] = saltB64
        }
    }

    suspend fun clearPin() {
        context.vmsDataStore.edit {
            it[Keys.PIN_ENABLED] = false
            it[Keys.PIN_HASH] = ""
            it[Keys.PIN_SALT] = ""
        }
    }

    suspend fun updateAutoLock(seconds: Int) = context.vmsDataStore.edit {
        it[Keys.AUTO_LOCK_SEC] = seconds
    }

    suspend fun updateLowBandwidth(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.LOW_BANDWIDTH] = enabled
    }

    suspend fun updateAutoQuality(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AUTO_QUALITY] = enabled
    }

    suspend fun updateNotifications(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.NOTIFICATIONS] = enabled
    }

    suspend fun updateWatchdogInterval(seconds: Int) = context.vmsDataStore.edit {
        it[Keys.WATCHDOG_SEC] = seconds.coerceIn(10, 300)
    }

    suspend fun updateStorageWarnThresholdMb(mb: Int) = context.vmsDataStore.edit {
        it[Keys.STORAGE_WARN_MB] = mb.coerceIn(100, 10_240)
    }

    suspend fun updateExternalConsent(allowed: Boolean) = context.vmsDataStore.edit {
        it[Keys.EXTERNAL_CONSENT] = allowed
    }

    suspend fun updatePreferTcpRtsp(preferTcp: Boolean) = context.vmsDataStore.edit {
        it[Keys.PREFER_TCP_RTSP] = preferTcp
    }

    suspend fun updateAutoTrackingEnabled(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AT_ENABLED] = enabled
    }

    suspend fun updateAutoTrackingMode(mode: String) = context.vmsDataStore.edit {
        it[Keys.AT_MODE] = mode
    }

    suspend fun updateAutoTrackingSensitivity(value: Int) = context.vmsDataStore.edit {
        it[Keys.AT_SENSITIVITY] = value.coerceIn(1, 10)
    }

    suspend fun updateAutoTrackingDeadzone(value: Float) = context.vmsDataStore.edit {
        it[Keys.AT_DEADZONE] = value.coerceIn(0.05f, 0.40f)
    }

    suspend fun updateAutoTrackingMaxSpeed(value: Float) = context.vmsDataStore.edit {
        it[Keys.AT_MAX_SPEED] = value.coerceIn(0.2f, 1.0f)
    }

    suspend fun updateAutoTrackingCooldownMs(ms: Int) = context.vmsDataStore.edit {
        it[Keys.AT_COOLDOWN_MS] = ms.coerceIn(250, 2500)
    }

    suspend fun updateAutoTrackingInvertPan(invert: Boolean) = context.vmsDataStore.edit {
        it[Keys.AT_INVERT_PAN] = invert
    }

    suspend fun updateAutoTrackingInvertTilt(invert: Boolean) = context.vmsDataStore.edit {
        it[Keys.AT_INVERT_TILT] = invert
    }

    suspend fun updateAutoTrackingReturnHomeSec(sec: Int) = context.vmsDataStore.edit {
        it[Keys.AT_RETURN_HOME_SEC] = sec
    }

    suspend fun updateShowTrackingOverlay(show: Boolean) = context.vmsDataStore.edit {
        it[Keys.AT_SHOW_OVERLAY] = show
    }

    suspend fun updateDefaultPtzProtocol(protocol: String) = context.vmsDataStore.edit {
        it[Keys.DEFAULT_PTZ_PROTO] = protocol
    }

    suspend fun updatePtzPulseMs(ms: Int) = context.vmsDataStore.edit {
        it[Keys.PTZ_PULSE_MS] = ms.coerceIn(90, 600)
    }

    suspend fun updateKeepScreenOnLive(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.KEEP_SCREEN_ON_LIVE] = enabled
    }

    suspend fun updateShowTelemetryHud(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.SHOW_TELEMETRY_HUD] = enabled
    }

    suspend fun updateAutoReconnectOnError(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AUTO_RECONNECT_ERROR] = enabled
    }

    suspend fun updateAiEnabled(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AI_ENABLED] = enabled
    }

    suspend fun updateAiPtzAutoTrackEnabled(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AI_PTZ_AUTO_TRACK] = enabled
    }

    suspend fun updateAiPtzPermissionGranted(granted: Boolean) = context.vmsDataStore.edit {
        it[Keys.AI_PTZ_PERMISSION] = granted
        if (!granted) {
            it[Keys.AI_PTZ_AUTO_TRACK] = false
        }
    }

    suspend fun updateAiMultiObjectTracking(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AI_MULTI_OBJECT] = enabled
    }

    suspend fun updateAiTargetClassesCsv(csv: String) = context.vmsDataStore.edit {
        it[Keys.AI_TARGET_CLASSES] = csv
    }

    suspend fun updateAiConfidenceThreshold(value: Float) = context.vmsDataStore.edit {
        it[Keys.AI_CONFIDENCE] = value.coerceIn(0.15f, 0.90f)
    }

    suspend fun updateAiAnalysisFps(fps: Int) = context.vmsDataStore.edit {
        it[Keys.AI_FPS] = fps.coerceIn(1, 15)
    }

    suspend fun updateAiInputSize(size: Int) = context.vmsDataStore.edit {
        it[Keys.AI_INPUT_SIZE] = when (size) {
            416 -> 416
            640 -> 640
            else -> 320
        }
    }

    suspend fun applyAiProfile(
        confidence: Float,
        sensitivity: Int,
        fps: Int,
        inputSize: Int,
        deadzone: Float,
        cooldownMs: Int,
        maxSpeed: Float,
        pulseMs: Int
    ) = context.vmsDataStore.edit {
        it[Keys.AI_CONFIDENCE] = confidence.coerceIn(0.15f, 0.90f)
        it[Keys.AT_SENSITIVITY] = sensitivity.coerceIn(1, 10)
        it[Keys.AI_FPS] = fps.coerceIn(1, 15)
        it[Keys.AI_INPUT_SIZE] = when (inputSize) {
            416 -> 416
            640 -> 640
            else -> 320
        }
        it[Keys.AT_DEADZONE] = deadzone.coerceIn(0.05f, 0.40f)
        it[Keys.AT_COOLDOWN_MS] = cooldownMs.coerceIn(250, 2500)
        it[Keys.AT_MAX_SPEED] = maxSpeed.coerceIn(0.2f, 1.0f)
        it[Keys.PTZ_PULSE_MS] = pulseMs.coerceIn(90, 600)
    }

    suspend fun updateAiUseNnapi(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AI_USE_NNAPI] = enabled
    }

    suspend fun updateAiActiveModelPath(path: String) = context.vmsDataStore.edit {
        it[Keys.AI_MODEL_PATH] = path
    }

    suspend fun updateAiThermalThrottleEnabled(enabled: Boolean) = context.vmsDataStore.edit {
        it[Keys.AI_THERMAL_THROTTLE] = enabled
    }

    suspend fun updateAiControlZoneMargin(margin: Float) = context.vmsDataStore.edit {
        it[Keys.AI_ZONE_MARGIN] = margin.coerceIn(0.0f, 0.25f)
    }
}
