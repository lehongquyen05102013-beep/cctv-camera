package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.SecureCredentialCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.cctvDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cctv_cameras_store",
)

const val MAX_CAMERAS_LIMIT = 120

class CameraRepository(private val context: Context) {

    private object Keys {
        val CAMERAS_JSON = stringPreferencesKey("cameras_json_v1")
        val WALL_LAYOUT = stringPreferencesKey("wall_layout_v1")
        val ACTIVE_ROLE = stringPreferencesKey("active_rbac_role_v1")
        val ADMIN_PIN_HASH = stringPreferencesKey("admin_pin_hash_v1")
    }

    val camerasFlow: Flow<List<CameraDevice>> = context.cctvDataStore.data.map { prefs ->
        decodeCameras(prefs[Keys.CAMERAS_JSON] ?: "[]")
            .sortedBy { it.sortOrder }
    }

    val layoutFlow: Flow<WallLayoutMode> = context.cctvDataStore.data.map { prefs ->
        prefs[Keys.WALL_LAYOUT]?.let { raw ->
            WallLayoutMode.entries.firstOrNull { it.name == raw }
        } ?: WallLayoutMode.SINGLE
    }

    val roleFlow: Flow<UserRole> = context.cctvDataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_ROLE]?.let { raw ->
            UserRole.entries.firstOrNull { it.name == raw }
        } ?: UserRole.ADMIN
    }

    val adminPinHashFlow: Flow<String> = context.cctvDataStore.data.map { prefs ->
        prefs[Keys.ADMIN_PIN_HASH] ?: ""
    }

    suspend fun migratePlaintextCredentialsIfNeeded() {
        context.cctvDataStore.edit { prefs ->
            val raw = prefs[Keys.CAMERAS_JSON] ?: return@edit
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return@edit
            }
            var changed = false
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pwd = obj.optString("password", "")
                if (pwd.isNotEmpty() && !SecureCredentialCipher.isEncrypted(pwd)) {
                    obj.put("password", SecureCredentialCipher.encrypt(pwd))
                    changed = true
                }
            }
            if (changed) {
                prefs[Keys.CAMERAS_JSON] = arr.toString()
            }
        }
    }

    suspend fun saveCamera(device: CameraDevice): Boolean {
        var saved = false
        context.cctvDataStore.edit { prefs ->
            val current = decodeCameras(prefs[Keys.CAMERAS_JSON] ?: "[]").toMutableList()
            val idx = current.indexOfFirst { it.id == device.id }
            if (idx >= 0) {
                current[idx] = device
                saved = true
            } else if (current.size < MAX_CAMERAS_LIMIT) {
                current.add(device.copy(sortOrder = current.size))
                saved = true
            }
            if (saved) {
                prefs[Keys.CAMERAS_JSON] = encodeCameras(current)
            }
        }
        return saved
    }

    suspend fun reorderCameras(orderedIds: List<String>) {
        context.cctvDataStore.edit { prefs ->
            val current = decodeCameras(prefs[Keys.CAMERAS_JSON] ?: "[]")
            val byId = current.associateBy { it.id }
            val reordered = mutableListOf<CameraDevice>()
            orderedIds.forEachIndexed { idx, id ->
                byId[id]?.let { reordered.add(it.copy(sortOrder = idx)) }
            }
            current.filterNot { it.id in orderedIds }.forEach {
                reordered.add(it.copy(sortOrder = reordered.size))
            }
            prefs[Keys.CAMERAS_JSON] = encodeCameras(reordered)
        }
    }

    suspend fun deleteCamera(id: String) {
        context.cctvDataStore.edit { prefs ->
            val current = decodeCameras(prefs[Keys.CAMERAS_JSON] ?: "[]")
                .filterNot { it.id == id }
                .mapIndexed { idx, cam -> cam.copy(sortOrder = idx) }
            prefs[Keys.CAMERAS_JSON] = encodeCameras(current)
        }
    }

    suspend fun setLayoutMode(mode: WallLayoutMode) {
        context.cctvDataStore.edit { prefs ->
            prefs[Keys.WALL_LAYOUT] = mode.name
        }
    }

    suspend fun setRole(role: UserRole) {
        context.cctvDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_ROLE] = role.name
        }
    }

    suspend fun setAdminPin(pin: String) {
        context.cctvDataStore.edit { prefs ->
            prefs[Keys.ADMIN_PIN_HASH] = if (pin.isBlank()) "" else SecureCredentialCipher.hashPin(pin)
        }
    }

    private fun encodeCameras(list: List<CameraDevice>): String {
        val arr = JSONArray()
        list.forEach { cam ->
            val obj = JSONObject().apply {
                put("id", cam.id)
                put("name", cam.name)
                put("groupName", cam.groupName)
                put("brand", cam.brand.name)
                put("host", cam.host)
                put("onvifPort", cam.onvifPort)
                put("rtspPort", cam.rtspPort)
                put("username", cam.username)
                put("password", SecureCredentialCipher.encrypt(cam.password))
                put("channel", cam.channel)
                put("ptzProtocol", cam.ptzProtocol.name)
                put("mainStreamUrl", cam.mainStreamUrl)
                put("subStreamUrl", cam.subStreamUrl)
                put("useTcpTransport", cam.useTcpTransport)
                put("autoHealEnabled", cam.autoHealEnabled)
                put("autoReturnHomeSec", cam.autoReturnHomeSec)
                put("onvifMediaUrl", cam.onvifMediaUrl)
                put("onvifPtzUrl", cam.onvifPtzUrl)
                put("onvifProfileToken", cam.onvifProfileToken)
                put("manufacturerInfo", cam.manufacturerInfo)
                put("modelInfo", cam.modelInfo)
                put("sortOrder", cam.sortOrder)
                put("twinX", cam.twinX.toDouble())
                put("twinY", cam.twinY.toDouble())
                put("twinHeadingDeg", cam.twinHeadingDeg.toDouble())
                put("twinFovDeg", cam.twinFovDeg.toDouble())
                put("twinRangeNorm", cam.twinRangeNorm.toDouble())
                put(
                    "caps",
                    JSONObject().apply {
                        put("res", cam.capabilities.resolution)
                        put("codec", cam.capabilities.codec)
                        put("fps", cam.capabilities.fps)
                        put("audio", cam.capabilities.hasAudio)
                        put("ptz", cam.capabilities.hasPtz)
                        put("analytics", cam.capabilities.hasAnalytics)
                        put("events", cam.capabilities.hasEvents)
                        put("profiles", cam.capabilities.onvifProfiles)
                        put("fw", cam.capabilities.firmware)
                    },
                )
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodeCameras(json: String): List<CameraDevice> {
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val brandName = o.optString("brand", CameraBrand.GENERIC.name)
                    val ptzName = o.optString("ptzProtocol", PtzProtocol.AUTO.name)
                    val c = o.optJSONObject("caps")
                    add(
                        CameraDevice(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            groupName = o.optString("groupName", "Mặc định").ifBlank { "Mặc định" },
                            brand = CameraBrand.entries.firstOrNull { it.name == brandName }
                                ?: CameraBrand.GENERIC,
                            host = o.optString("host"),
                            onvifPort = o.optInt("onvifPort", 80),
                            rtspPort = o.optInt("rtspPort", 554),
                            username = o.optString("username", "admin"),
                            password = SecureCredentialCipher.decrypt(o.optString("password", "")),
                            channel = o.optInt("channel", 1),
                            ptzProtocol = PtzProtocol.entries.firstOrNull { it.name == ptzName }
                                ?: PtzProtocol.AUTO,
                            mainStreamUrl = o.optString("mainStreamUrl", ""),
                            subStreamUrl = o.optString("subStreamUrl", ""),
                            useTcpTransport = o.optBoolean("useTcpTransport", true),
                            autoHealEnabled = o.optBoolean("autoHealEnabled", true),
                            autoReturnHomeSec = o.optInt("autoReturnHomeSec", 0),
                            onvifMediaUrl = o.optString("onvifMediaUrl", ""),
                            onvifPtzUrl = o.optString("onvifPtzUrl", ""),
                            onvifProfileToken = o.optString("onvifProfileToken", ""),
                            manufacturerInfo = o.optString("manufacturerInfo", ""),
                            modelInfo = o.optString("modelInfo", ""),
                            sortOrder = o.optInt("sortOrder", i),
                            twinX = o.optDouble("twinX", -1.0).toFloat(),
                            twinY = o.optDouble("twinY", -1.0).toFloat(),
                            twinHeadingDeg = o.optDouble("twinHeadingDeg", 0.0).toFloat(),
                            twinFovDeg = o.optDouble("twinFovDeg", 75.0).toFloat(),
                            twinRangeNorm = o.optDouble("twinRangeNorm", 0.28).toFloat(),
                            capabilities = if (c != null) {
                                CameraCapabilities(
                                    resolution = c.optString("res"),
                                    codec = c.optString("codec"),
                                    fps = c.optInt("fps"),
                                    hasAudio = c.optBoolean("audio"),
                                    hasPtz = c.optBoolean("ptz"),
                                    hasAnalytics = c.optBoolean("analytics"),
                                    hasEvents = c.optBoolean("events"),
                                    onvifProfiles = c.optInt("profiles"),
                                    firmware = c.optString("fw"),
                                )
                            } else {
                                CameraCapabilities()
                            },
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
