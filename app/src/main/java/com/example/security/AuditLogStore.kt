package com.example.security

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

private val Context.auditDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cctv_audit_log_store",
)

enum class AuditSeverity {
    INFO,
    WARNING,
    CRITICAL,
}

data class AuditEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val actorRole: String,
    val action: String,
    val detail: String,
    val severity: AuditSeverity = AuditSeverity.INFO,
)

class AuditLogStore(private val context: Context) {

    private object Keys {
        val ENTRIES = stringPreferencesKey("audit_entries_v1")
    }

    val entriesFlow: Flow<List<AuditEntry>> = context.auditDataStore.data.map { prefs ->
        decode(prefs[Keys.ENTRIES] ?: "[]")
    }

    suspend fun log(
        actorRole: String,
        action: String,
        detail: String,
        severity: AuditSeverity = AuditSeverity.INFO,
    ) {
        val sanitizedDetail = detail
            .replace(Regex(""":[^/@\s]+@"""), ":***@")
            .take(240)
        val entry = AuditEntry(
            actorRole = actorRole,
            action = action,
            detail = sanitizedDetail,
            severity = severity,
        )
        context.auditDataStore.edit { prefs ->
            val current = decode(prefs[Keys.ENTRIES] ?: "[]").toMutableList()
            current.add(0, entry)
            val trimmed = current.take(400)
            prefs[Keys.ENTRIES] = encode(trimmed)
        }
    }

    suspend fun clearAll() {
        context.auditDataStore.edit { prefs ->
            prefs[Keys.ENTRIES] = "[]"
        }
    }

    private fun encode(entries: List<AuditEntry>): String {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("ts", e.timestampMs)
                    put("role", e.actorRole)
                    put("action", e.action)
                    put("detail", e.detail)
                    put("sev", e.severity.name)
                },
            )
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<AuditEntry> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sev = o.optString("sev", AuditSeverity.INFO.name)
                    add(
                        AuditEntry(
                            id = o.optString("id"),
                            timestampMs = o.optLong("ts", 0L),
                            actorRole = o.optString("role", "ADMIN"),
                            action = o.optString("action"),
                            detail = o.optString("detail"),
                            severity = AuditSeverity.entries.firstOrNull { it.name == sev }
                                ?: AuditSeverity.INFO,
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
