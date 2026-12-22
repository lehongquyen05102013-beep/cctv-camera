package com.example.database

import com.example.camera.AlertSeverity
import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.camera.ConnectionType
import com.example.camera.PtzProtocol
import com.example.security.KeystoreCrypto
import com.example.security.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class VmsRepository(private val db: VmsDatabase) {
    companion object {
        const val MAX_CAMERAS = 120
    }

    val cameras: Flow<List<CameraDevice>> = db.cameraDao().observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val layouts: Flow<List<LayoutEntity>> = db.layoutDao().observeAll()
    val events: Flow<List<EventEntity>> = db.eventDao().observeRecent()
    val connectionLogs: Flow<List<ConnectionLogEntity>> = db.connectionLogDao().observeRecent()
    val recordings: Flow<List<RecordingEntity>> = db.recordingDao().observeAll()
    val aiHistory: Flow<List<AiDetectionHistoryEntity>> = db.aiDetectionHistoryDao().observeRecent()

    fun observePresetsForCamera(cameraId: Long): Flow<List<PtzPresetEntity>> =
        db.ptzPresetDao().observeForCamera(cameraId)

    fun observeLogsForCamera(cameraId: Long): Flow<List<ConnectionLogEntity>> =
        db.connectionLogDao().observeForCamera(cameraId)

    suspend fun saveCamera(device: CameraDevice): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val currentCount = db.cameraDao().count()
            if (device.id == 0L && currentCount >= MAX_CAMERAS) {
                throw IllegalStateException("Đã đạt giới hạn tối đa $MAX_CAMERAS camera.")
            }
            if (!UrlValidator.isValidHost(device.host)) {
                throw IllegalArgumentException("Địa chỉ IP hoặc tên miền DDNS không hợp lệ.")
            }
            if (!UrlValidator.isValidPort(device.rtspPort)) {
                throw IllegalArgumentException("Cổng RTSP phải từ 1 đến 65535.")
            }
            if (!UrlValidator.isValidStreamUrl(device.mainStreamUrl)) {
                throw IllegalArgumentException("URL luồng chính phải bắt đầu bằng rtsp:// hoặc rtsps://")
            }
            if (device.subStreamUrl.isNotBlank() && !UrlValidator.isValidStreamUrl(device.subStreamUrl)) {
                throw IllegalArgumentException("URL luồng phụ phải bắt đầu bằng rtsp:// hoặc rtsps://")
            }
            val existingEncrypted = if (device.id != 0L && device.passwordPlain.isEmpty()) {
                db.cameraDao().getById(device.id)?.encryptedPassword.orEmpty()
            } else {
                ""
            }
            val encryptedPass = if (device.passwordPlain.isNotEmpty()) {
                KeystoreCrypto.encrypt(device.passwordPlain)
            } else {
                existingEncrypted
            }
            val entity = device.toEntity(encryptedPass)
            if (device.id == 0L) {
                val id = db.cameraDao().insert(entity)
                logEvent(
                    cameraId = id,
                    cameraName = device.name,
                    type = "CAMERA_ADDED",
                    severity = AlertSeverity.INFO,
                    title = "Đã thêm camera",
                    message = "${device.name} (${device.host}:${device.rtspPort}) • ${device.zone}"
                )
                id
            } else {
                db.cameraDao().update(entity)
                device.id
            }
        }
    }

    suspend fun deleteCamera(camera: CameraDevice) = withContext(Dispatchers.IO) {
        db.ptzPresetDao().deleteAllForCamera(camera.id)
        db.cameraDao().deleteById(camera.id)
        logEvent(
            cameraId = null,
            cameraName = camera.name,
            type = "CAMERA_REMOVED",
            severity = AlertSeverity.INFO,
            title = "Đã xóa camera",
            message = "${camera.name} đã bị gỡ khỏi hệ thống."
        )
    }

    suspend fun getCameraDecrypted(id: Long): CameraDevice? = withContext(Dispatchers.IO) {
        db.cameraDao().getById(id)?.let { entity ->
            entity.toDomain().copy(
                passwordPlain = KeystoreCrypto.decrypt(entity.encryptedPassword)
            )
        }
    }

    suspend fun getAllCamerasOnce(): List<CameraDevice> = withContext(Dispatchers.IO) {
        db.cameraDao().getAllOnce().map { it.toDomain() }
    }

    suspend fun updateCameraTelemetry(
        id: Long,
        cameraName: String,
        status: CameraStatus,
        latencyMs: Int,
        packetLossPct: Float,
        bitrateKbps: Int,
        fps: Float,
        resolution: String,
        reconnectAttempts: Int,
        error: String,
        recordLog: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.cameraDao().updateTelemetry(
            id = id,
            status = status.name,
            latencyMs = latencyMs,
            packetLossPct = packetLossPct,
            bitrateKbps = bitrateKbps,
            fps = fps,
            resolution = resolution,
            reconnectAttempts = reconnectAttempts,
            checkedAt = now,
            error = error
        )
        if (recordLog) {
            db.connectionLogDao().insert(
                ConnectionLogEntity(
                    cameraId = id,
                    cameraName = cameraName,
                    status = status.name,
                    latencyMs = latencyMs,
                    packetLossPct = packetLossPct,
                    bitrateKbps = bitrateKbps,
                    fps = fps,
                    detail = error,
                    timestamp = now
                )
            )
        }
    }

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
    ) = withContext(Dispatchers.IO) {
        db.cameraDao().updateOnvifMetadata(
            id = id,
            ptzServiceUrl = ptzServiceUrl.trim(),
            imagingServiceUrl = imagingServiceUrl.trim(),
            mainProfileToken = mainProfileToken.trim(),
            subProfileToken = subProfileToken.trim(),
            videoSourceToken = videoSourceToken.trim(),
            mainStreamUrl = mainStreamUrl.trim(),
            subStreamUrl = subStreamUrl.trim(),
            supportsPtz = supportsPtz,
            supportsPrivacyMask = supportsPrivacyMask,
            manufacturer = manufacturer.trim(),
            model = model.trim(),
            firmware = firmware.trim(),
            serialNumber = serialNumber.trim(),
            hardwareId = hardwareId.trim()
        )
    }

    suspend fun updatePtzConfig(
        id: Long,
        ptzProtocol: PtzProtocol,
        vapixBaseUrl: String,
        vapixChannel: Int,
        supportsPtz: Boolean = true
    ) = withContext(Dispatchers.IO) {
        db.cameraDao().updatePtzConfig(
            id = id,
            ptzProtocol = ptzProtocol.name,
            vapixBaseUrl = vapixBaseUrl.trim(),
            vapixChannel = vapixChannel.coerceAtLeast(1),
            supportsPtz = supportsPtz
        )
    }

    suspend fun updateDeviceProfileMetadata(
        id: Long,
        brandId: String,
        modelProfileId: String,
        detectedProtocol: String,
        capabilitiesJson: String
    ) = withContext(Dispatchers.IO) {
        db.cameraDao().updateDeviceProfileMetadata(
            id = id,
            brandId = brandId.trim().lowercase(),
            modelProfileId = modelProfileId.trim(),
            detectedProtocol = detectedProtocol.trim(),
            capabilitiesJson = capabilitiesJson
        )
    }

    suspend fun saveLayout(name: String, gridSlots: Int, cameraIds: List<Long>, rotationSeconds: Int) =
        withContext(Dispatchers.IO) {
            db.layoutDao().insert(
                LayoutEntity(
                    name = name.trim().ifEmpty { "Bố cục ${gridSlots} cam" },
                    gridSlots = gridSlots,
                    cameraIdsCsv = cameraIds.joinToString(","),
                    rotationSeconds = rotationSeconds
                )
            )
        }

    suspend fun deleteLayout(id: Long) = withContext(Dispatchers.IO) {
        db.layoutDao().deleteById(id)
    }

    suspend fun savePreset(cameraId: Long, token: String, name: String, isHome: Boolean = false) =
        withContext(Dispatchers.IO) {
            db.ptzPresetDao().insert(
                PtzPresetEntity(cameraId = cameraId, token = token, name = name, isHome = isHome)
            )
        }

    suspend fun deletePreset(cameraId: Long, token: String) = withContext(Dispatchers.IO) {
        db.ptzPresetDao().deleteByToken(cameraId, token)
    }

    suspend fun logEvent(
        cameraId: Long?,
        cameraName: String,
        type: String,
        severity: AlertSeverity,
        title: String,
        message: String
    ) = withContext(Dispatchers.IO) {
        db.eventDao().insert(
            EventEntity(
                cameraId = cameraId,
                cameraName = cameraName,
                type = type,
                severity = severity.name,
                title = title,
                message = message
            )
        )
    }

    suspend fun acknowledgeEvent(id: Long) = withContext(Dispatchers.IO) {
        db.eventDao().acknowledge(id)
    }

    suspend fun acknowledgeAllEvents() = withContext(Dispatchers.IO) {
        db.eventDao().acknowledgeAll()
    }

    suspend fun clearEvents() = withContext(Dispatchers.IO) {
        db.eventDao().clearAll()
    }

    suspend fun saveRecording(entity: RecordingEntity): Long = withContext(Dispatchers.IO) {
        db.recordingDao().insert(entity)
    }

    suspend fun deleteRecording(entity: RecordingEntity) = withContext(Dispatchers.IO) {
        db.recordingDao().delete(entity)
    }

    suspend fun logAiDetection(
        cameraId: Long,
        cameraName: String,
        trackId: Int,
        classLabel: String,
        categoryGroup: String,
        confidence: Float,
        source: String,
        ptzTriggered: Boolean
    ) = withContext(Dispatchers.IO) {
        db.aiDetectionHistoryDao().insert(
            AiDetectionHistoryEntity(
                cameraId = cameraId,
                cameraName = cameraName,
                trackId = trackId,
                classLabel = classLabel,
                categoryGroup = categoryGroup,
                confidence = confidence,
                source = source,
                ptzTriggered = ptzTriggered
            )
        )
    }

    suspend fun clearAiHistory() = withContext(Dispatchers.IO) {
        db.aiDetectionHistoryDao().clearAll()
    }

    /**
     * Exports camera configuration to JSON (credentials are intentionally excluded by default
     * so exported files do not expose secrets).
     */
    suspend fun exportCamerasJson(): String = withContext(Dispatchers.IO) {
        val list = db.cameraDao().getAllOnce()
        val arr = JSONArray()
        list.forEach { cam ->
            arr.put(
                JSONObject().apply {
                    put("name", cam.name)
                    put("zone", cam.zone)
                    put("siteName", cam.siteName)
                    put("host", cam.host)
                    put("rtspPort", cam.rtspPort)
                    put("onvifPort", cam.onvifPort)
                    put("useTls", cam.useTls)
                    put("connectionType", cam.connectionType)
                    put("mainStreamUrl", UrlValidator.maskCredentials(cam.mainStreamUrl))
                    put("subStreamUrl", UrlValidator.maskCredentials(cam.subStreamUrl))
                    put("onvifServiceUrl", cam.onvifServiceUrl)
                    put("ptzServiceUrl", cam.ptzServiceUrl)
                    put("imagingServiceUrl", cam.imagingServiceUrl)
                    put("ptzProtocol", cam.ptzProtocol)
                    put("vapixBaseUrl", cam.vapixBaseUrl)
                    put("vapixChannel", cam.vapixChannel)
                    put("mainProfileToken", cam.mainProfileToken)
                    put("subProfileToken", cam.subProfileToken)
                    put("videoSourceToken", cam.videoSourceToken)
                    put("supportsPtz", cam.supportsPtz)
                    put("supportsOnvif", cam.supportsOnvif)
                    put("supportsPrivacyMask", cam.supportsPrivacyMask)
                    put("manufacturer", cam.manufacturer)
                    put("model", cam.model)
                    put("firmware", cam.firmware)
                    put("brandId", cam.brandId)
                    put("modelProfileId", cam.modelProfileId)
                    put("detectedProtocol", cam.detectedProtocol)
                    put("capabilitiesJson", cam.capabilitiesJson)
                    put("autoReconnect", cam.autoReconnect)
                    put("username", cam.username)
                }
            )
        }
        JSONObject().apply {
            put("format", "cctv_camera_vms_backup")
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("credentialsIncluded", false)
            put("cameras", arr)
        }.toString(2)
    }

    suspend fun importCamerasJson(jsonText: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(jsonText)
            val arr = root.getJSONArray("cameras")
            var imported = 0
            for (i in 0 until arr.length()) {
                if (db.cameraDao().count() >= MAX_CAMERAS) break
                val obj = arr.getJSONObject(i)
                val host = obj.optString("host").trim()
                val rawMain = obj.optString("mainStreamUrl").trim().replace("***:***@", "")
                if (!UrlValidator.isValidHost(host) || !UrlValidator.isValidStreamUrl(rawMain)) continue
                val entity = CameraEntity(
                    name = obj.optString("name", "Camera $host").take(64),
                    zone = obj.optString("zone", "Mặc định").take(40),
                    siteName = obj.optString("siteName", "Địa điểm chính").take(40),
                    host = host,
                    rtspPort = obj.optInt("rtspPort", 554).coerceIn(1, 65535),
                    onvifPort = obj.optInt("onvifPort", 80).coerceIn(1, 65535),
                    useTls = obj.optBoolean("useTls", false),
                    connectionType = obj.optString("connectionType", "RTSP"),
                    mainStreamUrl = rawMain,
                    subStreamUrl = obj.optString("subStreamUrl").trim().replace("***:***@", ""),
                    onvifServiceUrl = obj.optString("onvifServiceUrl"),
                    ptzServiceUrl = obj.optString("ptzServiceUrl"),
                    imagingServiceUrl = obj.optString("imagingServiceUrl"),
                    ptzProtocol = obj.optString("ptzProtocol", "AUTO"),
                    vapixBaseUrl = obj.optString("vapixBaseUrl"),
                    vapixChannel = obj.optInt("vapixChannel", 1).coerceAtLeast(1),
                    mainProfileToken = obj.optString("mainProfileToken"),
                    subProfileToken = obj.optString("subProfileToken"),
                    videoSourceToken = obj.optString("videoSourceToken"),
                    supportsPtz = obj.optBoolean("supportsPtz", false),
                    supportsOnvif = obj.optBoolean("supportsOnvif", false),
                    supportsPrivacyMask = obj.optBoolean("supportsPrivacyMask", false),
                    manufacturer = obj.optString("manufacturer"),
                    model = obj.optString("model"),
                    firmware = obj.optString("firmware"),
                    brandId = obj.optString("brandId"),
                    modelProfileId = obj.optString("modelProfileId"),
                    detectedProtocol = obj.optString("detectedProtocol"),
                    capabilitiesJson = obj.optString("capabilitiesJson"),
                    autoReconnect = obj.optBoolean("autoReconnect", true),
                    username = obj.optString("username"),
                    encryptedPassword = ""
                )
                db.cameraDao().insert(entity)
                imported++
            }
            if (imported > 0) {
                logEvent(
                    cameraId = null,
                    cameraName = "Hệ thống",
                    type = "IMPORT",
                    severity = AlertSeverity.INFO,
                    title = "Đã nhập danh sách camera",
                    message = "Nhập thành công $imported thiết bị. Vui lòng cập nhật lại mật khẩu nếu camera yêu cầu xác thực."
                )
            }
            imported
        }
    }

    private fun CameraEntity.toDomain(): CameraDevice = CameraDevice(
        id = id,
        name = name,
        zone = zone,
        siteName = siteName,
        host = host,
        rtspPort = rtspPort,
        onvifPort = onvifPort,
        useTls = useTls,
        connectionType = runCatching { ConnectionType.valueOf(connectionType) }
            .getOrDefault(ConnectionType.RTSP),
        mainStreamUrl = mainStreamUrl,
        subStreamUrl = subStreamUrl,
        onvifServiceUrl = onvifServiceUrl,
        ptzServiceUrl = ptzServiceUrl,
        imagingServiceUrl = imagingServiceUrl,
        ptzProtocol = runCatching { PtzProtocol.valueOf(ptzProtocol) }.getOrDefault(PtzProtocol.AUTO),
        vapixBaseUrl = vapixBaseUrl,
        vapixChannel = vapixChannel.coerceAtLeast(1),
        mainProfileToken = mainProfileToken,
        subProfileToken = subProfileToken,
        videoSourceToken = videoSourceToken,
        username = username,
        passwordPlain = "",
        hasEncryptedPassword = encryptedPassword.isNotEmpty(),
        certPinSha256 = certPinSha256,
        supportsPtz = supportsPtz,
        supportsOnvif = supportsOnvif,
        supportsPrivacyMask = supportsPrivacyMask,
        manufacturer = manufacturer,
        model = model,
        firmware = firmware,
        serialNumber = serialNumber,
        hardwareId = hardwareId,
        serverBanner = serverBanner,
        brandId = brandId,
        modelProfileId = modelProfileId,
        detectedProtocol = detectedProtocol,
        capabilitiesJson = capabilitiesJson,
        status = runCatching { CameraStatus.valueOf(status) }.getOrDefault(CameraStatus.UNKNOWN),
        lastLatencyMs = lastLatencyMs,
        packetLossPct = packetLossPct,
        lastBitrateKbps = lastBitrateKbps,
        lastFps = lastFps,
        resolution = resolution,
        autoReconnect = autoReconnect,
        reconnectAttempts = reconnectAttempts,
        lastCheckedAt = lastCheckedAt,
        lastOnlineAt = lastOnlineAt,
        lastError = lastError,
        sortOrder = sortOrder,
        createdAt = createdAt
    )

    private fun CameraDevice.toEntity(encryptedPassword: String): CameraEntity = CameraEntity(
        id = id,
        name = name.trim(),
        zone = zone.trim().ifEmpty { "Mặc định" },
        siteName = siteName.trim().ifEmpty { "Địa điểm chính" },
        host = host.trim(),
        rtspPort = rtspPort,
        onvifPort = onvifPort,
        useTls = useTls,
        connectionType = connectionType.name,
        mainStreamUrl = mainStreamUrl.trim(),
        subStreamUrl = subStreamUrl.trim(),
        onvifServiceUrl = onvifServiceUrl.trim(),
        ptzServiceUrl = ptzServiceUrl.trim(),
        imagingServiceUrl = imagingServiceUrl.trim(),
        ptzProtocol = ptzProtocol.name,
        vapixBaseUrl = vapixBaseUrl.trim(),
        vapixChannel = vapixChannel.coerceAtLeast(1),
        mainProfileToken = mainProfileToken.trim(),
        subProfileToken = subProfileToken.trim(),
        videoSourceToken = videoSourceToken.trim(),
        username = username.trim(),
        encryptedPassword = encryptedPassword,
        certPinSha256 = certPinSha256.trim(),
        supportsPtz = supportsPtz,
        supportsOnvif = supportsOnvif,
        supportsPrivacyMask = supportsPrivacyMask,
        manufacturer = manufacturer,
        model = model,
        firmware = firmware,
        serialNumber = serialNumber,
        hardwareId = hardwareId,
        serverBanner = serverBanner,
        brandId = brandId,
        modelProfileId = modelProfileId,
        detectedProtocol = detectedProtocol,
        capabilitiesJson = capabilitiesJson,
        status = status.name,
        lastLatencyMs = lastLatencyMs,
        packetLossPct = packetLossPct,
        lastBitrateKbps = lastBitrateKbps,
        lastFps = lastFps,
        resolution = resolution,
        autoReconnect = autoReconnect,
        reconnectAttempts = reconnectAttempts,
        lastCheckedAt = lastCheckedAt,
        lastOnlineAt = lastOnlineAt,
        lastError = lastError,
        sortOrder = sortOrder,
        createdAt = createdAt
    )
}
