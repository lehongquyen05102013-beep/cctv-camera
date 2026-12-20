package com.example.database

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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
    val preferTcpRtsp: Boolean = true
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
            preferTcpRtsp = prefs[Keys.PREFER_TCP_RTSP] ?: true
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
}
