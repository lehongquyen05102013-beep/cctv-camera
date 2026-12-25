package com.example.events

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.eventsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cctv_events_store",
)

enum class VmsEventType(val label: String) {
    MOTION("Chuyển động"),
    LINE_CROSSING("Vượt vạch"),
    INTRUSION("Xâm nhập vùng"),
    LOITERING("Lảng vảng"),
    TAMPER("Che ống kính"),
    BLUR("Hình ảnh mờ"),
    SCENE_SHIFT("Lệch góc / Đổi cảnh"),
    DISCONNECT("Mất kết nối"),
    SELF_HEAL("Tự khôi phục"),
    PTZ("Điều khiển PTZ"),
}

enum class EventSeverity(val label: String) {
    INFO("Thông tin"),
    WARNING("Cảnh báo"),
    CRITICAL("Nghiêm trọng"),
}

data class VmsEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val cameraId: String,
    val cameraName: String,
    val brandShort: String,
    val type: VmsEventType,
    val severity: EventSeverity = EventSeverity.INFO,
    val detail: String = "",
    val dominantColor: String = "",
    val zoneLabel: String = "",
    val metricValue: Float = 0f,
    val isPredictive: Boolean = false,
)

data class IncidentChain(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val cameraNames: List<String>,
    val events: List<VmsEvent>,
    val summary: String,
)

class EventStore(private val context: Context) {

    private object Keys {
        val EVENTS_JSON = stringPreferencesKey("vms_events_v1")
    }

    val eventsFlow: Flow<List<VmsEvent>> = context.eventsDataStore.data.map { prefs ->
        decode(prefs[Keys.EVENTS_JSON] ?: "[]")
    }

    suspend fun recordEvent(event: VmsEvent) {
        context.eventsDataStore.edit { prefs ->
            val list = decode(prefs[Keys.EVENTS_JSON] ?: "[]").toMutableList()
            list.add(0, event)
            prefs[Keys.EVENTS_JSON] = encode(list.take(600))
        }
    }

    suspend fun clearAll() {
        context.eventsDataStore.edit { prefs ->
            prefs[Keys.EVENTS_JSON] = "[]"
        }
    }

    private fun encode(list: List<VmsEvent>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("ts", e.timestampMs)
                    put("camId", e.cameraId)
                    put("camName", e.cameraName)
                    put("brand", e.brandShort)
                    put("type", e.type.name)
                    put("sev", e.severity.name)
                    put("detail", e.detail)
                    put("color", e.dominantColor)
                    put("zone", e.zoneLabel)
                    put("metric", e.metricValue.toDouble())
                    put("pred", e.isPredictive)
                },
            )
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<VmsEvent> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val t = o.optString("type", VmsEventType.MOTION.name)
                    val s = o.optString("sev", EventSeverity.INFO.name)
                    add(
                        VmsEvent(
                            id = o.optString("id"),
                            timestampMs = o.optLong("ts", 0L),
                            cameraId = o.optString("camId"),
                            cameraName = o.optString("camName"),
                            brandShort = o.optString("brand"),
                            type = VmsEventType.entries.firstOrNull { it.name == t }
                                ?: VmsEventType.MOTION,
                            severity = EventSeverity.entries.firstOrNull { it.name == s }
                                ?: EventSeverity.INFO,
                            detail = o.optString("detail"),
                            dominantColor = o.optString("color"),
                            zoneLabel = o.optString("zone"),
                            metricValue = o.optDouble("metric", 0.0).toFloat(),
                            isPredictive = o.optBoolean("pred", false),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
