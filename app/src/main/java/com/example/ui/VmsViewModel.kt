package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.view.TextureView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiRuntimeStats
import com.example.ai.DetectionSource
import com.example.ai.SuperAiFusionResult
import com.example.ai.TrackedObject
import com.example.analytics.AnalyticsEngine
import com.example.analytics.VmsAnalyticsSummary
import com.example.camera.AlertSeverity
import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.camera.ConnectionType
import com.example.camera.GridMode
import com.example.camera.PtzProtocol
import com.example.camera.SmartLayoutEngine
import com.example.camera.StreamQuality
import com.example.database.AiDetectionHistoryEntity
import com.example.database.ConnectionLogEntity
import com.example.database.EventEntity
import com.example.database.LayoutEntity
import com.example.database.PtzPresetEntity
import com.example.database.RecordingEntity
import com.example.database.VmsDatabase
import com.example.database.VmsPreferences
import com.example.database.VmsRepository
import com.example.database.VmsSettings
import com.example.device.AdapterRegistry
import com.example.device.AutoModelDetector
import com.example.device.BrandId
import com.example.device.CapabilityReportCodec
import com.example.device.DeviceCapabilityReport
import com.example.device.ModelCapabilityProfile
import com.example.device.ModelProfileStore
import com.example.monitoring.VmsNotificationHelper
import com.example.network.BandwidthManager
import com.example.network.DiscoveredLanHost
import com.example.network.LocalNetworkHelper
import com.example.network.NetworkAnalyzer
import com.example.network.NetworkProbe
import com.example.network.NetworkSnapshot
import com.example.network.ProbeMetrics
import com.example.onvif.DiscoveredOnvifDevice
import com.example.onvif.OnvifDiscoveryClient
import com.example.onvif.OnvifInspectionResult
import com.example.onvif.OnvifSoapClient
import com.example.ptz.OnvifPtzClient
import com.example.ptz.PtzStatusReport
import com.example.ptz.VapixCompatibilityReport
import com.example.ptz.VapixPtzClient
import com.example.recording.LiveClipRecorder
import com.example.recording.LocalRecordingManager
import com.example.recording.StorageStats
import com.example.rtsp.RtspProbeClient
import com.example.rtsp.RtspProbeResult
import com.example.security.PinCrypto
import com.example.security.UrlValidator
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.io.File

enum class VmsRoute(val route: String) {
    DASHBOARD("dashboard"),
    LIVE("live"),
    DEVICES("devices"),
    PTZ("ptz"),
    PLAYBACK("playback"),
    EVENTS("events"),
    NETWORK("network"),
    ANALYTICS("analytics"),
    AI_TRACKING("ai_tracking"),
    STORAGE("storage"),
    SETTINGS("settings"),
    MODEL_PROFILES("model_profiles"),
    MORE("more")
}

class VmsViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val db = VmsDatabase.getInstance(appContext)
    val repository = VmsRepository(db)
    private val prefs = VmsPreferences(appContext)
    private val recorder = LiveClipRecorder(appContext, viewModelScope)

    val cameras: StateFlow<List<CameraDevice>> = repository.cameras
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val layouts: StateFlow<List<LayoutEntity>> = repository.layouts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val events: StateFlow<List<EventEntity>> = repository.events
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val connectionLogs: StateFlow<List<ConnectionLogEntity>> = repository.connectionLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recordings: StateFlow<List<RecordingEntity>> = repository.recordings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val aiHistory: StateFlow<List<AiDetectionHistoryEntity>> = repository.aiHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<VmsSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VmsSettings())

    val profileStore = ModelProfileStore(appContext)
    val modelProfiles: StateFlow<List<ModelCapabilityProfile>> = profileStore.profiles

    private val _lastDetectionReport = MutableStateFlow<DeviceCapabilityReport?>(null)
    val lastDetectionReport: StateFlow<DeviceCapabilityReport?> = _lastDetectionReport.asStateFlow()

    val analytics: StateFlow<VmsAnalyticsSummary> = combine(
        cameras, events, connectionLogs
    ) { cams, evts, logs ->
        AnalyticsEngine.compute(cams, evts, logs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VmsAnalyticsSummary())

    private val _networkSnapshot = MutableStateFlow(NetworkAnalyzer.captureSnapshot(appContext))
    val networkSnapshot: StateFlow<NetworkSnapshot> = _networkSnapshot.asStateFlow()

    private val _storageStats = MutableStateFlow(LocalRecordingManager.getStorageStats(appContext))
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()
    private var lastBackgroundAtMs = 0L
    private var pinInitialized = false

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    // Live view state
    private val _gridMode = MutableStateFlow(GridMode.QUAD)
    val gridMode: StateFlow<GridMode> = _gridMode.asStateFlow()
    private val _streamQuality = MutableStateFlow(StreamQuality.AUTO)
    val streamQuality: StateFlow<StreamQuality> = _streamQuality.asStateFlow()
    private val _orderedCameraIds = MutableStateFlow<List<Long>>(emptyList())
    val orderedCameraIds: StateFlow<List<Long>> = _orderedCameraIds.asStateFlow()
    private val _rotationSeconds = MutableStateFlow(0)
    val rotationSeconds: StateFlow<Int> = _rotationSeconds.asStateFlow()
    private val _rotationPage = MutableStateFlow(0)
    val rotationPage: StateFlow<Int> = _rotationPage.asStateFlow()
    private val _isFullscreen = MutableStateFlow(false)
    val isFullscreen: StateFlow<Boolean> = _isFullscreen.asStateFlow()
    private val _isCompareMode = MutableStateFlow(false)
    val isCompareMode: StateFlow<Boolean> = _isCompareMode.asStateFlow()
    private val _privacyMaskPreview = MutableStateFlow(false)
    val privacyMaskPreview: StateFlow<Boolean> = _privacyMaskPreview.asStateFlow()
    private val _isRecordingCameraId = MutableStateFlow<Long?>(null)
    val isRecordingCameraId: StateFlow<Long?> = _isRecordingCameraId.asStateFlow()

    // Discovery / Network probe states
    private val _isScanningOnvif = MutableStateFlow(false)
    val isScanningOnvif: StateFlow<Boolean> = _isScanningOnvif.asStateFlow()
    private val _onvifDevices = MutableStateFlow<List<DiscoveredOnvifDevice>>(emptyList())
    val onvifDevices: StateFlow<List<DiscoveredOnvifDevice>> = _onvifDevices.asStateFlow()

    private val _isScanningLan = MutableStateFlow(false)
    val isScanningLan: StateFlow<Boolean> = _isScanningLan.asStateFlow()
    private val _lanScanProgress = MutableStateFlow(0f)
    val lanScanProgress: StateFlow<Float> = _lanScanProgress.asStateFlow()
    private val _lanHosts = MutableStateFlow<List<DiscoveredLanHost>>(emptyList())
    val lanHosts: StateFlow<List<DiscoveredLanHost>> = _lanHosts.asStateFlow()

    private val _probeInProgress = MutableStateFlow(false)
    val probeInProgress: StateFlow<Boolean> = _probeInProgress.asStateFlow()
    private val _lastProbeMetrics = MutableStateFlow<ProbeMetrics?>(null)
    val lastProbeMetrics: StateFlow<ProbeMetrics?> = _lastProbeMetrics.asStateFlow()

    // PTZ state
    private val _selectedPtzCameraId = MutableStateFlow<Long?>(null)
    val selectedPtzCameraId: StateFlow<Long?> = _selectedPtzCameraId.asStateFlow()
    private val _ptzStatus = MutableStateFlow(PtzStatusReport())
    val ptzStatus: StateFlow<PtzStatusReport> = _ptzStatus.asStateFlow()
    private val _ptzFeedback = MutableStateFlow<String?>(null)
    val ptzFeedback: StateFlow<String?> = _ptzFeedback.asStateFlow()
    private val _ptzSpeed = MutableStateFlow(0.5f)
    val ptzSpeed: StateFlow<Float> = _ptzSpeed.asStateFlow()
    private var patrolJob: Job? = null
    private var trackingPulseJob: Job? = null
    private val _isPatrolling = MutableStateFlow(false)
    val isPatrolling: StateFlow<Boolean> = _isPatrolling.asStateFlow()
    private val _autoTrackingCameraId = MutableStateFlow<Long?>(null)
    val autoTrackingCameraId: StateFlow<Long?> = _autoTrackingCameraId.asStateFlow()
    private val _trackingStatusText = MutableStateFlow<String?>(null)
    val trackingStatusText: StateFlow<String?> = _trackingStatusText.asStateFlow()
    private val _latestAiStats = MutableStateFlow(AiRuntimeStats())
    val latestAiStats: StateFlow<AiRuntimeStats> = _latestAiStats.asStateFlow()
    private var lastAiPtzCommandAtMs = 0L
    private val lastSuperAiAlertByCam = ConcurrentHashMap<Long, Long>()

    // Watchdog / storage alert cooldown
    private var lastLowStorageAlertAt = 0L
    private var watchdogCursor = 0
    private var watchdogJob: Job? = null
    private var rotationJob: Job? = null

    init {
        VmsNotificationHelper.ensureChannel(appContext)
        viewModelScope.launch {
            settings.collect { s ->
                if (!pinInitialized && s.pinEnabled) {
                    _isLocked.value = true
                    pinInitialized = true
                }
            }
        }
        viewModelScope.launch {
            cameras.collect { list ->
                val currentOrder = _orderedCameraIds.value
                val valid = currentOrder.filter { id -> list.any { it.id == id } }
                val missing = list.map { it.id }.filter { it !in valid }
                _orderedCameraIds.value = valid + missing
                if (_selectedPtzCameraId.value == null && list.isNotEmpty()) {
                    _selectedPtzCameraId.value = list.firstOrNull { it.supportsPtz }?.id ?: list.first().id
                }
            }
        }
        startWatchdogLoop()
    }

    fun showMessage(message: String) {
        _statusBanner.value = message
    }

    fun clearMessage() {
        _statusBanner.value = null
    }

    fun onAppPaused() {
        lastBackgroundAtMs = System.currentTimeMillis()
        // Safety: stop any in-flight auto-tracking pulse when app leaves foreground
        _autoTrackingCameraId.value?.let { camId ->
            trackingPulseJob?.cancel()
            ptzStop(camId)
        }
    }

    fun onAppResumed() {
        refreshSystemStats()
        val s = settings.value
        if (s.pinEnabled && lastBackgroundAtMs > 0L) {
            val elapsedSec = (System.currentTimeMillis() - lastBackgroundAtMs) / 1000L
            if (elapsedSec >= s.autoLockSeconds) {
                _isLocked.value = true
            }
        }
    }

    fun unlockWithPin(pin: String): Boolean {
        val s = settings.value
        val ok = PinCrypto.verifyPin(pin, s.pinHashB64, s.pinSaltB64)
        if (ok) {
            _isLocked.value = false
        }
        return ok
    }

    fun lockNow() {
        if (settings.value.pinEnabled) _isLocked.value = true
    }

    fun refreshSystemStats() {
        _networkSnapshot.value = NetworkAnalyzer.captureSnapshot(appContext)
        _storageStats.value = LocalRecordingManager.getStorageStats(appContext)
    }

    fun bandwidthRecommendation(): BandwidthManager.Recommendation {
        val activeBitrates = cameras.value.filter { it.status == CameraStatus.ONLINE }.map { it.lastBitrateKbps }
        return BandwidthManager.evaluate(
            activeBitratesKbps = activeBitrates,
            availableDownKbps = _networkSnapshot.value.downstreamKbps,
            lowBandwidthEnabled = settings.value.lowBandwidthMode
        )
    }

    // Live view controls
    fun setGridMode(mode: GridMode) {
        _gridMode.value = mode
        _rotationPage.value = 0
        if (mode != GridMode.QUAD) _isCompareMode.value = false
    }

    fun setStreamQuality(quality: StreamQuality) {
        _streamQuality.value = quality
    }

    fun setFullscreen(enabled: Boolean) {
        _isFullscreen.value = enabled
    }

    fun toggleCompareMode() {
        _isCompareMode.value = !_isCompareMode.value
    }

    fun togglePrivacyMaskPreview() {
        _privacyMaskPreview.value = !_privacyMaskPreview.value
    }

    fun applySmartLayout() {
        val sorted = SmartLayoutEngine.arrangeSmart(cameras.value)
        _orderedCameraIds.value = sorted.map { it.id }
        _rotationPage.value = 0
        showMessage("Đã sắp xếp thông minh ${sorted.size} camera theo trạng thái và khu vực.")
    }

    fun swapCameraSlots(fromIndex: Int, toIndex: Int) {
        _orderedCameraIds.value = SmartLayoutEngine.swapSlots(_orderedCameraIds.value, fromIndex, toIndex)
    }

    fun applySavedLayout(layout: LayoutEntity) {
        val mode = GridMode.entries.firstOrNull { it.slots == layout.gridSlots } ?: GridMode.QUAD
        _gridMode.value = mode
        val ids = layout.cameraIdsCsv.split(",").mapNotNull { it.trim().toLongOrNull() }
        val existing = cameras.value.map { it.id }.toSet()
        val ordered = ids.filter { it in existing } + cameras.value.map { it.id }.filter { it !in ids }
        _orderedCameraIds.value = ordered
        setRotationSchedule(layout.rotationSeconds)
        showMessage("Đã áp dụng bố cục: ${layout.name}")
    }

    fun saveCurrentLayout(name: String) {
        viewModelScope.launch {
            repository.saveLayout(
                name = name,
                gridSlots = _gridMode.value.slots,
                cameraIds = _orderedCameraIds.value,
                rotationSeconds = _rotationSeconds.value
            )
            showMessage("Đã lưu bố cục yêu thích.")
        }
    }

    fun deleteLayout(id: Long) {
        viewModelScope.launch { repository.deleteLayout(id) }
    }

    fun setRotationSchedule(seconds: Int) {
        _rotationSeconds.value = seconds
        rotationJob?.cancel()
        if (seconds > 0) {
            rotationJob = viewModelScope.launch {
                while (isActive) {
                    delay(seconds * 1000L)
                    val total = cameras.value.size
                    val perPage = _gridMode.value.slots
                    val pages = ((total + perPage - 1) / perPage).coerceAtLeast(1)
                    if (pages > 1) {
                        _rotationPage.value = (_rotationPage.value + 1) % pages
                    }
                }
            }
        } else {
            _rotationPage.value = 0
        }
    }

    // Camera CRUD & probes
    fun saveCamera(device: CameraDevice, onResult: (Result<Long>) -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.saveCamera(device)
            res.onSuccess { id ->
                showMessage("Đã lưu camera ${device.name}.")
                checkCameraNow(id)
            }.onFailure { err ->
                showMessage(err.message ?: "Không thể lưu camera.")
            }
            onResult(res)
        }
    }

    fun deleteCamera(camera: CameraDevice) {
        viewModelScope.launch {
            repository.deleteCamera(camera)
            showMessage("Đã xóa ${camera.name}.")
        }
    }

    suspend fun getDecryptedCamera(id: Long): CameraDevice? = repository.getCameraDecrypted(id)

    suspend fun probeRtspDraft(
        url: String,
        username: String,
        password: String
    ): RtspProbeResult {
        val authUrl = UrlValidator.buildAuthenticatedRtspUrl(url, username, password)
        return RtspProbeClient.probe(authUrl)
    }

    suspend fun inspectOnvifDraft(
        serviceUrl: String,
        username: String,
        password: String,
        certPin: String?
    ): OnvifInspectionResult {
        return OnvifSoapClient.inspectCamera(serviceUrl, username, password, certPin)
    }

    suspend fun autoDetectCameraDraft(
        host: String,
        rtspPort: Int,
        onvifPort: Int,
        useTls: Boolean,
        username: String,
        password: String,
        existingOnvifUrl: String = "",
        existingMainRtspUrl: String = "",
        existingVapixBaseUrl: String = "",
        certPin: String? = null,
        brandHint: BrandId = BrandId.GENERIC
    ): DeviceCapabilityReport {
        if (LocalNetworkHelper.isLocalHost(host) && !LocalNetworkHelper.hasPermission(appContext)) {
            val msg = LocalNetworkHelper.friendlyErrorMessage(appContext, null, host)
            val report = DeviceCapabilityReport(
                streamCapability = com.example.device.CapabilityEntry(
                    com.example.device.CapabilityStatus.REQUIRES_NETWORK_ACCESS,
                    msg
                ),
                stepsLog = listOf("Chặn do thiếu quyền Mạng cục bộ (ACCESS_LOCAL_NETWORK).")
            )
            _lastDetectionReport.value = report
            return report
        }
        val report = AutoModelDetector.detect(
            host = host,
            rtspPort = rtspPort,
            onvifPort = onvifPort,
            useTls = useTls,
            username = username,
            password = password,
            existingOnvifUrl = existingOnvifUrl,
            existingMainRtspUrl = existingMainRtspUrl,
            existingVapixBaseUrl = existingVapixBaseUrl,
            certPinSha256 = certPin,
            brandHint = brandHint,
            profileStore = profileStore
        )
        _lastDetectionReport.value = report
        return report
    }

    fun redetectSavedCamera(cameraId: Long) {
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(cameraId) ?: return@launch
            showMessage("Đang tự nhận diện đa hãng cho ${cam.name}...")
            val report = autoDetectCameraDraft(
                host = cam.host,
                rtspPort = cam.rtspPort,
                onvifPort = cam.onvifPort,
                useTls = cam.useTls,
                username = cam.username,
                password = cam.passwordPlain,
                existingOnvifUrl = cam.onvifServiceUrl,
                existingMainRtspUrl = cam.mainStreamUrl,
                existingVapixBaseUrl = cam.vapixBaseUrl,
                certPin = cam.certPinSha256
            )
            val capJson = CapabilityReportCodec.encode(report)
            repository.updateDeviceProfileMetadata(
                id = cam.id,
                brandId = report.detectedBrand.id,
                modelProfileId = report.matchedProfile?.modelId.orEmpty(),
                detectedProtocol = report.primaryProtocol.code,
                capabilitiesJson = capJson
            )
            if (report.resolvedOnvifUrl.isNotBlank() || report.detectedModel.isNotBlank() || report.resolvedMainRtspUrl.isNotBlank()) {
                repository.updateOnvifMetadata(
                    id = cam.id,
                    ptzServiceUrl = report.resolvedPtzUrl.ifBlank { cam.ptzServiceUrl },
                    imagingServiceUrl = report.resolvedImagingUrl.ifBlank { cam.imagingServiceUrl },
                    mainProfileToken = report.resolvedMainProfileToken.ifBlank { cam.mainProfileToken },
                    subProfileToken = report.resolvedSubProfileToken.ifBlank { cam.subProfileToken },
                    videoSourceToken = report.resolvedVideoSourceToken.ifBlank { cam.videoSourceToken },
                    mainStreamUrl = report.resolvedMainRtspUrl.ifBlank { cam.mainStreamUrl },
                    subStreamUrl = report.resolvedSubRtspUrl.ifBlank { cam.subStreamUrl },
                    supportsPtz = report.ptzCapability.status.isAvailable,
                    supportsPrivacyMask = report.privacyMaskCapability.status.isAvailable || cam.supportsPrivacyMask,
                    manufacturer = report.detectedBrandRaw.ifBlank { cam.manufacturer },
                    model = report.detectedModel.ifBlank { cam.model },
                    firmware = report.detectedFirmware.ifBlank { cam.firmware },
                    serialNumber = report.serialNumber.ifBlank { cam.serialNumber },
                    hardwareId = report.hardwareId.ifBlank { cam.hardwareId }
                )
            }
            showMessage("${report.detectedBrand.displayName} • ${report.detectedModel.ifBlank { "Chưa rõ model" }} • ${report.primaryProtocol.labelVi}")
        }
    }

    fun saveUserModelProfile(profile: ModelCapabilityProfile, onDone: (Result<ModelCapabilityProfile>) -> Unit = {}) {
        viewModelScope.launch {
            val res = profileStore.saveUserProfile(profile)
            res.onSuccess {
                showMessage("Đã lưu Model Profile cục bộ: ${it.brand.displayName} ${it.modelId}.")
            }.onFailure { err ->
                showMessage("Lỗi schema profile: ${err.message}")
            }
            onDone(res)
        }
    }

    fun deleteUserModelProfile(brandId: String, modelId: String) {
        viewModelScope.launch {
            val ok = profileStore.deleteUserProfile(brandId, modelId)
            showMessage(if (ok) "Đã xóa profile tùy chỉnh $modelId." else "Không thể xóa profile mặc định.")
        }
    }

    fun importModelProfilesJson(jsonText: String) {
        viewModelScope.launch {
            val res = profileStore.importJson(jsonText)
            res.onSuccess { summary ->
                val skipped = if (summary.skippedIssues.isNotEmpty()) {
                    " (bỏ qua ${summary.skippedIssues.size} mục lỗi schema)"
                } else ""
                showMessage("Đã nhập ${summary.importedCount} profile$skipped. Tổng: ${summary.totalProfiles} model.")
            }.onFailure { err ->
                showMessage("Nhập profile thất bại: ${err.message}")
            }
        }
    }

    fun exportModelProfilesJson(includeBuiltIn: Boolean = true): String =
        profileStore.exportJson(includeBuiltIn = includeBuiltIn)

    fun checkCameraNow(cameraId: Long) {
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(cameraId) ?: return@launch
            val prevStatus = cam.status
            repository.updateCameraTelemetry(
                id = cam.id,
                cameraName = cam.name,
                status = CameraStatus.CONNECTING,
                latencyMs = cam.lastLatencyMs,
                packetLossPct = cam.packetLossPct,
                bitrateKbps = cam.lastBitrateKbps,
                fps = cam.lastFps,
                resolution = cam.resolution,
                reconnectAttempts = cam.reconnectAttempts,
                error = "",
                recordLog = false
            )
            val streamUrl = cam.effectiveStreamUrl(_streamQuality.value, settings.value.lowBandwidthMode)
            val authUrl = UrlValidator.buildAuthenticatedRtspUrl(streamUrl, cam.username, cam.passwordPlain)
            val rtspRes = RtspProbeClient.probe(authUrl, timeoutMs = 3000)
            val tcpRes = NetworkProbe.measureHost(cam.host, cam.rtspPort, samples = 3, timeoutMs = 1500)

            val isOnline = rtspRes.reachable || tcpRes.reachable
            val newStatus = if (isOnline) CameraStatus.ONLINE else CameraStatus.OFFLINE
            val latency = when {
                rtspRes.latencyMs > 0 -> rtspRes.latencyMs
                tcpRes.avgLatencyMs > 0 -> tcpRes.avgLatencyMs
                else -> -1
            }
            val attempts = if (isOnline) 0 else cam.reconnectAttempts + 1
            val errorText = if (isOnline) rtspRes.error else (rtspRes.error.ifBlank { tcpRes.error })

            repository.updateCameraTelemetry(
                id = cam.id,
                cameraName = cam.name,
                status = newStatus,
                latencyMs = latency,
                packetLossPct = tcpRes.packetLossPct,
                bitrateKbps = cam.lastBitrateKbps,
                fps = cam.lastFps,
                resolution = cam.resolution,
                reconnectAttempts = attempts,
                error = errorText,
                recordLog = true
            )

            if (prevStatus == CameraStatus.ONLINE && newStatus == CameraStatus.OFFLINE) {
                raiseAlert(
                    cameraId = cam.id,
                    cameraName = cam.name,
                    type = "DISCONNECT",
                    severity = AlertSeverity.CRITICAL,
                    title = "Mất kết nối camera",
                    message = "${cam.name} (${cam.host}:${cam.rtspPort}) không phản hồi: $errorText"
                )
            } else if (prevStatus == CameraStatus.OFFLINE && newStatus == CameraStatus.ONLINE) {
                repository.logEvent(
                    cameraId = cam.id,
                    cameraName = cam.name,
                    type = "RECONNECTED",
                    severity = AlertSeverity.INFO,
                    title = "Đã khôi phục kết nối",
                    message = "${cam.name} trực tuyến trở lại (${latency} ms)."
                )
            } else if (isOnline && (latency > 350 || tcpRes.packetLossPct >= 20f)) {
                raiseAlert(
                    cameraId = cam.id,
                    cameraName = cam.name,
                    type = "WEAK_NETWORK",
                    severity = AlertSeverity.WARNING,
                    title = "Mạng yếu tới camera",
                    message = "${cam.name}: độ trễ ${latency} ms, mất gói ${tcpRes.packetLossPct.toInt()}%."
                )
            }
        }
    }

    fun reportLiveStreamTelemetry(
        cameraId: Long,
        cameraName: String,
        isPlaying: Boolean,
        fps: Float,
        bitrateKbps: Int,
        resolution: String,
        error: String
    ) {
        viewModelScope.launch {
            val existing = cameras.value.firstOrNull { it.id == cameraId } ?: return@launch
            val status = when {
                isPlaying -> CameraStatus.ONLINE
                error.isNotBlank() -> CameraStatus.OFFLINE
                else -> CameraStatus.CONNECTING
            }
            repository.updateCameraTelemetry(
                id = cameraId,
                cameraName = cameraName,
                status = status,
                latencyMs = existing.lastLatencyMs,
                packetLossPct = existing.packetLossPct,
                bitrateKbps = bitrateKbps,
                fps = fps,
                resolution = resolution,
                reconnectAttempts = if (isPlaying) 0 else existing.reconnectAttempts,
                error = error,
                recordLog = error.isNotBlank()
            )
            if (error.isNotBlank()) {
                raiseAlert(
                    cameraId = cameraId,
                    cameraName = cameraName,
                    type = "STREAM_LOST",
                    severity = AlertSeverity.WARNING,
                    title = "Lỗi luồng hình RTSP",
                    message = "$cameraName: $error"
                )
            }
        }
    }

    fun reportStreamAnomaly(cameraId: Long, cameraName: String, kind: String, detail: String) {
        viewModelScope.launch {
            raiseAlert(
                cameraId = cameraId,
                cameraName = cameraName,
                type = kind,
                severity = AlertSeverity.WARNING,
                title = if (kind == "DEAD_STREAM") "Phát hiện luồng hình đứng" else "Phát hiện đóng băng hình",
                message = "$cameraName: $detail"
            )
        }
    }

    // Discovery & Network tools
    fun runOnvifDiscovery() {
        if (_isScanningOnvif.value) return
        viewModelScope.launch {
            _networkSnapshot.value = NetworkAnalyzer.captureSnapshot(appContext)
            if (!LocalNetworkHelper.hasPermission(appContext)) {
                showMessage(LocalNetworkHelper.friendlyErrorMessage(appContext, null))
                return@launch
            }
            _isScanningOnvif.value = true
            _onvifDevices.value = emptyList()
            val result = OnvifDiscoveryClient.discoverWithStatus(appContext, timeoutMs = 4_000)
            _onvifDevices.value = result.devices
            _isScanningOnvif.value = false
            showMessage(
                when {
                    result.devices.isNotEmpty() -> "Phát hiện ${result.devices.size} thiết bị ONVIF."
                    result.error.isNotBlank() -> result.error
                    else -> "Không tìm thấy thiết bị ONVIF qua multicast trên mạng hiện tại."
                }
            )
        }
    }

    fun runLanSubnetScan(customPrefix: String? = null) {
        if (_isScanningLan.value) return
        viewModelScope.launch {
            val snap = NetworkAnalyzer.captureSnapshot(appContext)
            _networkSnapshot.value = snap
            if (!LocalNetworkHelper.hasPermission(appContext)) {
                showMessage(LocalNetworkHelper.friendlyErrorMessage(appContext, null))
                return@launch
            }
            if (snap.isCellularOnly) {
                showMessage("Điện thoại đang chỉ dùng 4G/5G — hãy kết nối Wi-Fi cùng mạng với camera để quét LAN.")
                return@launch
            }
            val prefix = customPrefix?.trim()?.takeIf { it.isNotBlank() } ?: snap.subnetPrefix
            _isScanningLan.value = true
            _lanScanProgress.value = 0f
            _lanHosts.value = emptyList()
            val hosts = NetworkProbe.scanLanSubnet(prefix) { p ->
                _lanScanProgress.value = p
            }
            _lanHosts.value = hosts
            _isScanningLan.value = false
            showMessage(
                if (hosts.isEmpty()) "Không phát hiện cổng camera mở trên dải $prefix.0/24."
                else "Quét LAN hoàn tất: ${hosts.size} địa chỉ có cổng RTSP/ONVIF mở."
            )
        }
    }

    fun addDiscoveredOnvif(device: DiscoveredOnvifDevice) {
        val defaultMain = "rtsp://${device.host}:554/stream1"
        val cam = CameraDevice(
            name = device.displayModel.ifBlank { "ONVIF ${device.host}" },
            host = device.host,
            rtspPort = 554,
            onvifPort = device.port,
            useTls = device.xAddr.startsWith("https://", ignoreCase = true),
            connectionType = ConnectionType.ONVIF,
            mainStreamUrl = defaultMain,
            onvifServiceUrl = device.xAddr,
            supportsOnvif = true
        )
        saveCamera(cam)
    }

    fun addDiscoveredLanHost(host: DiscoveredLanHost) {
        val rtspPort = host.likelyRtspPort
        val cam = CameraDevice(
            name = "IP Camera ${host.ip}",
            host = host.ip,
            rtspPort = rtspPort,
            onvifPort = host.likelyOnvifPort,
            connectionType = if (host.openPorts.contains(8899)) ConnectionType.ONVIF else ConnectionType.IP,
            mainStreamUrl = "rtsp://${host.ip}:$rtspPort/stream1",
            onvifServiceUrl = if (host.openPorts.contains(8899) || host.openPorts.contains(80)) {
                "http://${host.ip}:${host.likelyOnvifPort}/onvif/device_service"
            } else "",
            supportsOnvif = host.openPorts.contains(8899)
        )
        saveCamera(cam)
    }

    fun runNetworkProbe(host: String, port: Int) {
        viewModelScope.launch {
            _probeInProgress.value = true
            _lastProbeMetrics.value = NetworkProbe.measureHost(host, port, samples = 4)
            _probeInProgress.value = false
        }
    }

    // Recording & Snapshots
    fun captureSnapshot(camera: CameraDevice, bitmap: Bitmap?) {
        viewModelScope.launch {
            val res = LocalRecordingManager.captureSnapshot(appContext, camera.name, bitmap)
            res.onSuccess { saved ->
                repository.saveRecording(
                    RecordingEntity(
                        cameraId = camera.id,
                        cameraName = camera.name,
                        type = "SNAPSHOT",
                        filePath = saved.file.absolutePath,
                        mimeType = saved.mimeType,
                        durationMs = 0L,
                        sizeBytes = saved.sizeBytes,
                        resolution = saved.resolution
                    )
                )
                repository.logEvent(
                    cameraId = camera.id,
                    cameraName = camera.name,
                    type = "SNAPSHOT",
                    severity = AlertSeverity.INFO,
                    title = "Đã chụp ảnh màn hình",
                    message = "${camera.name} • ${saved.resolution} (${LocalRecordingManager.formatBytes(saved.sizeBytes)})"
                )
                refreshSystemStats()
                showMessage("Đã lưu ảnh: ${saved.file.name}")
            }.onFailure { err ->
                showMessage(err.message ?: "Không thể chụp ảnh màn hình.")
            }
        }
    }

    fun toggleRecording(camera: CameraDevice, textureViewProvider: () -> TextureView?) {
        if (recorder.isRecording) {
            recorder.stop()
            _isRecordingCameraId.value = null
            return
        }
        recorder.start(
            cameraName = camera.name,
            textureViewProvider = textureViewProvider,
            onStarted = {
                _isRecordingCameraId.value = camera.id
                showMessage("Đang ghi hình ${camera.name}...")
            },
            onFinished = { result ->
                _isRecordingCameraId.value = null
                result.onSuccess { saved ->
                    viewModelScope.launch {
                        repository.saveRecording(
                            RecordingEntity(
                                cameraId = camera.id,
                                cameraName = camera.name,
                                type = "VIDEO",
                                filePath = saved.file.absolutePath,
                                mimeType = saved.mimeType,
                                durationMs = saved.durationMs,
                                sizeBytes = saved.sizeBytes,
                                resolution = saved.resolution
                            )
                        )
                        repository.logEvent(
                            cameraId = camera.id,
                            cameraName = camera.name,
                            type = "RECORDING",
                            severity = AlertSeverity.INFO,
                            title = "Đã lưu video ghi hình",
                            message = "${camera.name} • ${saved.durationMs / 1000}s (${LocalRecordingManager.formatBytes(saved.sizeBytes)})"
                        )
                        refreshSystemStats()
                        showMessage("Đã lưu video: ${saved.file.name}")
                    }
                }.onFailure { err ->
                    showMessage(err.message ?: "Không thể ghi hình video.")
                }
            }
        )
    }

    fun deleteRecording(recording: RecordingEntity) {
        viewModelScope.launch {
            runCatching { File(recording.filePath).delete() }
            repository.deleteRecording(recording)
            refreshSystemStats()
            showMessage("Đã xóa tệp ghi hình.")
        }
    }

    fun shareRecording(recording: RecordingEntity) {
        LocalRecordingManager.shareFile(appContext, File(recording.filePath), recording.mimeType)
    }

    fun clearOldRecordings(olderThanDays: Int) {
        viewModelScope.launch {
            val cutoff = System.currentTimeMillis() - olderThanDays * 24L * 3600L * 1000L
            var removed = 0
            recordings.value.filter { it.timestamp < cutoff }.forEach { rec ->
                runCatching { File(rec.filePath).delete() }
                repository.deleteRecording(rec)
                removed++
            }
            refreshSystemStats()
            showMessage("Đã dọn $removed tệp cũ hơn $olderThanDays ngày.")
        }
    }

    // PTZ Controls (ONVIF + Axis VAPIX dual-protocol)
    fun selectPtzCamera(id: Long) {
        if (_selectedPtzCameraId.value != id) {
            _selectedPtzCameraId.value = id
            _ptzFeedback.value = null
            stopPatrol()
        }
    }

    fun setPtzSpeed(speed: Float) {
        _ptzSpeed.value = speed.coerceIn(0.1f, 1.0f)
    }

    fun observePresets(cameraId: Long) = repository.observePresetsForCamera(cameraId)

    private fun resolveTargetCameraId(cameraId: Long?): Long? = cameraId ?: _selectedPtzCameraId.value

    private fun vapixUrlFor(cam: CameraDevice): String =
        VapixPtzClient.buildBaseUrl(cam.host, cam.onvifPort, cam.useTls, cam.vapixBaseUrl)

    private fun resolvePtzProtocol(cam: CameraDevice): PtzProtocol {
        if (cam.ptzProtocol != PtzProtocol.AUTO) return cam.ptzProtocol
        val global = runCatching { PtzProtocol.valueOf(settings.value.defaultPtzProtocol) }
            .getOrDefault(PtzProtocol.AUTO)
        if (global != PtzProtocol.AUTO) return global
        return if (cam.vapixBaseUrl.isNotBlank() || cam.manufacturer.contains("axis", ignoreCase = true)) {
            PtzProtocol.VAPIX
        } else {
            PtzProtocol.AUTO
        }
    }

    suspend fun probeVapixDraft(
        baseUrl: String,
        username: String,
        password: String,
        certPin: String?
    ): Result<String> = VapixPtzClient.probeVapix(baseUrl, username, password, certPin)

    fun refreshCameraVapix(cameraId: Long) {
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(cameraId) ?: return@launch
            val url = vapixUrlFor(cam)
            _ptzFeedback.value = "Đang kiểm tra VAPIX tại $url..."
            VapixPtzClient.probeVapix(url, cam.username, cam.passwordPlain, cam.certPinSha256)
                .onSuccess { info ->
                    repository.updatePtzConfig(
                        id = cam.id,
                        ptzProtocol = PtzProtocol.VAPIX,
                        vapixBaseUrl = url,
                        vapixChannel = cam.vapixChannel,
                        supportsPtz = true
                    )
                    val msg = "VAPIX OK: $info"
                    _ptzFeedback.value = msg
                    showMessage(msg)
                }
                .onFailure { err ->
                    val msg = err.message ?: "Không kết nối được VAPIX."
                    _ptzFeedback.value = msg
                    showMessage(msg)
                }
        }
    }

    fun setAutoTrackingForCamera(cameraId: Long, enabled: Boolean) {
        if (enabled) {
            _autoTrackingCameraId.value = cameraId
            _selectedPtzCameraId.value = cameraId
            val mode = settings.value.autoTrackingMode
            viewModelScope.launch {
                val cam = repository.getCameraDecrypted(cameraId) ?: return@launch
                val tryVapixHw = mode == "VAPIX" || (mode == "AUTO" && (resolvePtzProtocol(cam) == PtzProtocol.VAPIX || cam.vapixBaseUrl.isNotBlank()))
                if (tryVapixHw) {
                    val res = VapixPtzClient.setHardwareAutotracking(
                        baseUrl = vapixUrlFor(cam),
                        enabled = true,
                        username = cam.username,
                        password = cam.passwordPlain,
                        certPinSha256 = cam.certPinSha256
                    )
                    if (res.isSuccess) {
                        _trackingStatusText.value = "Đang bật Autotracking phần cứng (VAPIX)"
                        _ptzFeedback.value = res.getOrNull()
                        return@launch
                    }
                }
                _trackingStatusText.value = "Đang bám mục tiêu (khung hình → ${if (resolvePtzProtocol(cam) == PtzProtocol.VAPIX) "VAPIX" else "ONVIF/VAPIX"})"
                _ptzFeedback.value = _trackingStatusText.value
            }
        } else {
            val prevId = _autoTrackingCameraId.value ?: cameraId
            _autoTrackingCameraId.value = null
            _trackingStatusText.value = null
            trackingPulseJob?.cancel()
            viewModelScope.launch {
                val cam = repository.getCameraDecrypted(prevId) ?: return@launch
                VapixPtzClient.setHardwareAutotracking(
                    baseUrl = vapixUrlFor(cam),
                    enabled = false,
                    username = cam.username,
                    password = cam.passwordPlain,
                    certPinSha256 = cam.certPinSha256
                )
            }
            ptzStop(prevId)
        }
    }

    fun reportAiStats(stats: AiRuntimeStats) {
        _latestAiStats.value = stats
    }

    fun reportSuperAiFusion(cameraId: Long, cameraName: String, fusion: SuperAiFusionResult) {
        val verified = fusion.verdicts.filter { !it.isFalsePositive }
        val threatLabel = when (fusion.threatLevel) {
            "HIGH" -> "Cảnh báo cao"
            "MEDIUM" -> "Chú ý"
            "LOW" -> "Bình thường"
            else -> ""
        }
        val summaryLine = buildString {
            append("Siêu AI")
            if (threatLabel.isNotBlank()) append(" [$threatLabel]")
            append(": ")
            append(fusion.sceneSummaryVi.ifBlank { "Đã thẩm định ${verified.size} mục tiêu" })
        }
        _trackingStatusText.value = summaryLine

        viewModelScope.launch {
            verified.take(4).forEach { v ->
                repository.logAiDetection(
                    cameraId = cameraId,
                    cameraName = cameraName,
                    trackId = v.trackId,
                    classLabel = v.labelVi,
                    categoryGroup = v.category.code,
                    confidence = v.confidence,
                    source = DetectionSource.SUPER_AI_FUSION.name,
                    ptzTriggered = fusion.priorityTrackId == v.trackId && settings.value.aiPtzAutoTrackEnabled
                )
            }

            if (fusion.threatLevel == "HIGH" || fusion.threatLevel == "MEDIUM") {
                val now = System.currentTimeMillis()
                val last = lastSuperAiAlertByCam[cameraId] ?: 0L
                if (now - last >= 30_000L) {
                    lastSuperAiAlertByCam[cameraId] = now
                    val severity = if (fusion.threatLevel == "HIGH") AlertSeverity.CRITICAL else AlertSeverity.WARNING
                    val topLabel = verified.firstOrNull { it.trackId == fusion.priorityTrackId }?.labelVi
                        ?: verified.firstOrNull()?.labelVi
                        ?: "Mục tiêu"
                    raiseAlert(
                        cameraId = cameraId,
                        cameraName = cameraName,
                        type = "SUPER_AI_DETECT",
                        severity = severity,
                        title = "Siêu AI phát hiện: $topLabel",
                        message = "$cameraName • ${fusion.sceneSummaryVi}"
                    )
                }
            }
        }
    }

    fun recordAiConfirmedDetections(
        cameraId: Long,
        cameraName: String,
        tracks: List<TrackedObject>,
        ptzTriggered: Boolean
    ) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            tracks.take(4).forEach { tr ->
                repository.logAiDetection(
                    cameraId = cameraId,
                    cameraName = cameraName,
                    trackId = tr.trackId,
                    classLabel = tr.labelVi,
                    categoryGroup = tr.category.code,
                    confidence = tr.confidence,
                    source = tr.source.name,
                    ptzTriggered = ptzTriggered && tr.isPrimaryTarget
                )
            }
        }
    }

    fun sendAutoTrackingPulse(cameraId: Long, pan: Float, tilt: Float) {
        val s = settings.value
        val allowByLegacy = _autoTrackingCameraId.value == cameraId && s.autoTrackingEnabled
        val allowByAi = s.aiEnabled && s.aiPtzAutoTrackEnabled && s.aiPtzPermissionGranted
        if (!allowByLegacy && !allowByAi) return

        val now = System.currentTimeMillis()
        val minInterval = s.autoTrackingCooldownMs.toLong().coerceIn(250L, 4_000L)
        if (now - lastAiPtzCommandAtMs < minInterval) return
        lastAiPtzCommandAtMs = now

        trackingPulseJob?.cancel()
        trackingPulseJob = viewModelScope.launch {
            val rawCam = repository.getCameraDecrypted(cameraId) ?: return@launch
            // Never emit PTZ commands to non-PTZ cameras
            if (!rawCam.supportsPtz && rawCam.ptzServiceUrl.isBlank() && rawCam.vapixBaseUrl.isBlank()) {
                _trackingStatusText.value = "Chỉ theo dõi trên hình ảnh (camera không hỗ trợ PTZ)"
                return@launch
            }
            val proto = effectiveTrackingProtocol(rawCam)
            val pulseMs = s.ptzPulseMs.toLong().coerceIn(90L, 600L)
            var didMove = false
            try {
                val moved = executeDualMove(rawCam, pan, tilt, 0f, preferredOverride = proto)
                moved.onSuccess { label ->
                    didMove = true
                    _trackingStatusText.value = "Bám mục tiêu ($label): pan=${"%.2f".format(pan)} tilt=${"%.2f".format(tilt)}"
                    delay(pulseMs)
                }.onFailure { err ->
                    _trackingStatusText.value = "Autotracking lỗi: ${err.message}"
                }
            } finally {
                // Guarantee stop command fires even if coroutine is cancelled mid-pulse
                if (didMove) {
                    withContext(NonCancellable) {
                        executeDualStop(rawCam, preferredOverride = proto)
                    }
                }
            }
        }
    }

    fun emergencyStopAllPtz() {
        trackingPulseJob?.cancel()
        stopPatrol()
        val prevTrackId = _autoTrackingCameraId.value
        _autoTrackingCameraId.value = null
        _trackingStatusText.value = "ĐÃ DỪNG KHẨN CẤP PTZ & AI TRACKING"
        _ptzFeedback.value = "Dừng khẩn cấp PTZ!"
        viewModelScope.launch {
            prefs.updateAiPtzAutoTrackEnabled(false)
            val targetIds = buildSet {
                prevTrackId?.let { add(it) }
                _selectedPtzCameraId.value?.let { add(it) }
                cameras.value.filter { it.supportsPtz }.forEach { add(it.id) }
            }
            targetIds.forEach { id ->
                val cam = repository.getCameraDecrypted(id) ?: return@forEach
                val proto = resolvePtzProtocol(cam)
                if (proto == PtzProtocol.VAPIX || cam.vapixBaseUrl.isNotBlank() || cam.manufacturer.contains("axis", ignoreCase = true)) {
                    VapixPtzClient.emergencyStop(vapixUrlFor(cam), cam.vapixChannel, cam.username, cam.passwordPlain, cam.certPinSha256)
                }
                if (cam.ptzServiceUrl.isNotBlank()) {
                    val token = cam.mainProfileToken.ifBlank { "Profile_1" }
                    OnvifPtzClient.stop(cam.ptzServiceUrl, token, cam.username, cam.passwordPlain, cam.certPinSha256)
                }
            }
            showMessage("Đã gửi lệnh DỪNG khẩn cấp tới tất cả camera PTZ.")
        }
    }

    suspend fun checkCameraAxisCompatibility(cameraId: Long): VapixCompatibilityReport {
        val cam = repository.getCameraDecrypted(cameraId)
            ?: return VapixCompatibilityReport(summary = "Không tìm thấy camera.")
        val url = vapixUrlFor(cam)
        val report = VapixPtzClient.checkCompatibility(
            baseUrl = url,
            channel = cam.vapixChannel,
            username = cam.username,
            password = cam.passwordPlain,
            certPinSha256 = cam.certPinSha256
        )
        if (report.reachable && report.supportsPtz) {
            repository.updatePtzConfig(
                id = cam.id,
                ptzProtocol = PtzProtocol.VAPIX,
                vapixBaseUrl = url,
                vapixChannel = cam.vapixChannel,
                supportsPtz = true
            )
        }
        return report
    }

    private fun effectiveTrackingProtocol(cam: CameraDevice): PtzProtocol {
        return when (settings.value.autoTrackingMode.uppercase()) {
            "VAPIX" -> PtzProtocol.VAPIX
            "ONVIF" -> PtzProtocol.ONVIF
            else -> resolvePtzProtocol(cam)
        }
    }

    private suspend fun inspectAndPersistOnvif(cam: CameraDevice): Pair<CameraDevice, String> {
        val scheme = if (cam.useTls) "https" else "http"
        val url = cam.onvifServiceUrl.ifBlank {
            "$scheme://${cam.host}:${cam.onvifPort}/onvif/device_service"
        }
        val res = OnvifSoapClient.inspectCamera(url, cam.username, cam.passwordPlain, cam.certPinSha256)
        if (res.error.isNotBlank()) {
            return cam to res.error
        }
        val ptzUrl = res.capabilities?.ptzServiceUrl.orEmpty()
        val imagingUrl = res.capabilities?.imagingServiceUrl.orEmpty()
        val ptzToken = res.ptzProfileToken.ifBlank { res.profiles.firstOrNull()?.token.orEmpty() }
        val subToken = res.profiles.firstOrNull { it.token != ptzToken }?.token.orEmpty()
        val vSourceToken = res.videoSourceToken
        val mainStream = res.mainStreamUri.ifBlank { cam.mainStreamUrl }
        val subStream = res.subStreamUri.ifBlank { cam.subStreamUrl }
        val devInfo = res.deviceInfo
        repository.updateOnvifMetadata(
            id = cam.id,
            ptzServiceUrl = ptzUrl,
            imagingServiceUrl = imagingUrl,
            mainProfileToken = ptzToken,
            subProfileToken = subToken,
            videoSourceToken = vSourceToken,
            mainStreamUrl = mainStream,
            subStreamUrl = subStream,
            supportsPtz = ptzUrl.isNotBlank() || res.profiles.any { it.hasPtz },
            supportsPrivacyMask = res.capabilities?.supportsPrivacyMask ?: cam.supportsPrivacyMask,
            manufacturer = devInfo?.manufacturer.orEmpty(),
            model = devInfo?.model.orEmpty(),
            firmware = devInfo?.firmware.orEmpty(),
            serialNumber = devInfo?.serialNumber.orEmpty(),
            hardwareId = devInfo?.hardwareId.orEmpty()
        )
        val updated = cam.copy(
            ptzServiceUrl = ptzUrl,
            imagingServiceUrl = imagingUrl,
            mainProfileToken = ptzToken.ifBlank { cam.mainProfileToken },
            subProfileToken = subToken.ifBlank { cam.subProfileToken },
            videoSourceToken = vSourceToken.ifBlank { cam.videoSourceToken },
            mainStreamUrl = mainStream,
            subStreamUrl = subStream,
            supportsPtz = ptzUrl.isNotBlank() || res.profiles.any { it.hasPtz },
            supportsOnvif = true
        )
        return updated to res.diagnosticSummary
    }

    private suspend fun ensurePtzEndpoint(cam: CameraDevice): Pair<CameraDevice?, String?> {
        if (cam.ptzServiceUrl.isNotBlank()) return cam to null
        if (cam.onvifServiceUrl.isBlank() && !cam.supportsOnvif && cam.host.isBlank()) {
            return null to "Camera chưa cấu hình ONVIF."
        }
        _ptzFeedback.value = "Đang tự dò ONVIF PTZ..."
        val (updated, info) = inspectAndPersistOnvif(cam)
        return if (updated.ptzServiceUrl.isNotBlank()) {
            updated to null
        } else {
            null to (info.ifBlank { "Camera không trả về dịch vụ ONVIF PTZ." })
        }
    }

    private suspend fun executeDualMove(
        cam: CameraDevice,
        pan: Float,
        tilt: Float,
        zoom: Float,
        preferredOverride: PtzProtocol? = null
    ): Result<String> {
        val proto = preferredOverride ?: resolvePtzProtocol(cam)
        val adapter = AdapterRegistry.resolveForDevice(cam)
        if (proto == PtzProtocol.AUTO &&
            adapter.brandId in setOf(BrandId.XIAOMI, BrandId.EZVIZ)
        ) {
            return Result.failure(
                UnsupportedOperationException("${adapter.adapterName}: PTZ yêu cầu SDK chính hãng.")
            )
        }
        val vapixUrl = vapixUrlFor(cam)
        if (proto == PtzProtocol.VAPIX) {
            return VapixPtzClient.continuousMove(
                baseUrl = vapixUrl,
                channel = cam.vapixChannel,
                pan = pan,
                tilt = tilt,
                zoom = zoom,
                username = cam.username,
                password = cam.passwordPlain,
                certPinSha256 = cam.certPinSha256
            ).map { "VAPIX" }
        }

        // For dedicated native-API brands (Hikvision ISAPI, Dahua/KBVISION CGI), try adapter first in AUTO mode.
        if (proto == PtzProtocol.AUTO &&
            adapter.brandId in setOf(BrandId.HIKVISION, BrandId.DAHUA, BrandId.KBVISION)
        ) {
            val nativeRes = adapter.movePtz(cam, pan, tilt, zoom)
            if (nativeRes.isSuccess) return nativeRes
        }

        // Try ONVIF next (if ONVIF mode or AUTO)
        val (onvifCam, onvifErr) = ensurePtzEndpoint(cam)
        if (onvifCam != null) {
            val token = onvifCam.mainProfileToken.ifBlank { "Profile_1" }
            val onvifRes = OnvifPtzClient.continuousMove(
                ptzServiceUrl = onvifCam.ptzServiceUrl,
                profileToken = token,
                username = onvifCam.username,
                password = onvifCam.passwordPlain,
                pan = pan,
                tilt = tilt,
                zoom = zoom,
                certPinSha256 = onvifCam.certPinSha256
            )
            if (onvifRes.isSuccess) return Result.success("ONVIF")
            if (proto == PtzProtocol.ONVIF) return Result.failure(onvifRes.exceptionOrNull() ?: IllegalStateException("Lỗi ONVIF PTZ"))
            // AUTO fallback to VAPIX only for Axis or explicitly configured VAPIX base URL
            val allowVapixFallback = cam.vapixBaseUrl.isNotBlank() ||
                cam.manufacturer.contains("axis", ignoreCase = true) ||
                cam.brandId.equals("axis", ignoreCase = true)
            if (!allowVapixFallback) {
                return Result.failure(onvifRes.exceptionOrNull() ?: IllegalStateException("Lỗi ONVIF PTZ"))
            }
            val vapixFallback = VapixPtzClient.continuousMove(
                baseUrl = vapixUrl,
                channel = cam.vapixChannel,
                pan = pan,
                tilt = tilt,
                zoom = zoom,
                username = cam.username,
                password = cam.passwordPlain,
                certPinSha256 = cam.certPinSha256
            )
            return if (vapixFallback.isSuccess) {
                repository.updatePtzConfig(cam.id, PtzProtocol.AUTO, vapixUrl, cam.vapixChannel, true)
                Result.success("VAPIX")
            } else {
                Result.failure(
                    IllegalStateException(
                        "ONVIF: ${onvifRes.exceptionOrNull()?.message} | VAPIX: ${vapixFallback.exceptionOrNull()?.message}"
                    )
                )
            }
        }

        if (proto == PtzProtocol.ONVIF) {
            return Result.failure(IllegalStateException(onvifErr ?: "Camera chưa có ONVIF PTZ URL."))
        }

        // ONVIF unavailable in AUTO mode -> try Axis VAPIX only when device is Axis or has VAPIX URL configured
        val vapixRes = VapixPtzClient.continuousMove(
            baseUrl = vapixUrl,
            channel = cam.vapixChannel,
            pan = pan,
            tilt = tilt,
            zoom = zoom,
            username = cam.username,
            password = cam.passwordPlain,
            certPinSha256 = cam.certPinSha256
        )
        return if (vapixRes.isSuccess) {
            repository.updatePtzConfig(cam.id, PtzProtocol.VAPIX, vapixUrl, cam.vapixChannel, true)
            Result.success("VAPIX")
        } else {
            Result.failure(
                IllegalStateException(
                    "ONVIF: ${onvifErr ?: "Không có PTZ URL"} | VAPIX: ${vapixRes.exceptionOrNull()?.message}"
                )
            )
        }
    }

    private suspend fun executeDualStop(
        cam: CameraDevice,
        preferredOverride: PtzProtocol? = null
    ): Result<Unit> {
        val proto = preferredOverride ?: resolvePtzProtocol(cam)
        val adapter = AdapterRegistry.resolveForDevice(cam)
        if (proto == PtzProtocol.AUTO &&
            adapter.brandId in setOf(BrandId.XIAOMI, BrandId.EZVIZ)
        ) {
            return Result.failure(UnsupportedOperationException("${adapter.adapterName}: cần SDK chính hãng."))
        }
        if (proto == PtzProtocol.VAPIX) {
            return VapixPtzClient.stop(
                baseUrl = vapixUrlFor(cam),
                channel = cam.vapixChannel,
                username = cam.username,
                password = cam.passwordPlain,
                certPinSha256 = cam.certPinSha256
            )
        }
        if (proto == PtzProtocol.AUTO &&
            adapter.brandId in setOf(BrandId.HIKVISION, BrandId.DAHUA, BrandId.KBVISION)
        ) {
            val stopRes = adapter.stopPtz(cam)
            if (stopRes.isSuccess) return Result.success(Unit)
        }
        if (cam.ptzServiceUrl.isNotBlank()) {
            val token = cam.mainProfileToken.ifBlank { "Profile_1" }
            val r = OnvifPtzClient.stop(cam.ptzServiceUrl, token, cam.username, cam.passwordPlain, cam.certPinSha256)
            if (r.isSuccess || proto == PtzProtocol.ONVIF) return r
        }
        return VapixPtzClient.stop(
            baseUrl = vapixUrlFor(cam),
            channel = cam.vapixChannel,
            username = cam.username,
            password = cam.passwordPlain,
            certPinSha256 = cam.certPinSha256
        )
    }

    fun refreshCameraOnvif(cameraId: Long) {
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(cameraId) ?: return@launch
            _ptzFeedback.value = "Đang đọc thông tin ONVIF..."
            val (updated, summary) = inspectAndPersistOnvif(cam)
            val msg = if (updated.ptzServiceUrl.isNotBlank()) {
                "ONVIF OK: $summary"
            } else {
                "Đã đọc ONVIF: $summary"
            }
            _ptzFeedback.value = msg
            showMessage(msg)
        }
    }

    fun ptzMove(pan: Float, tilt: Float, zoom: Float, cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        _selectedPtzCameraId.value = camId
        viewModelScope.launch {
            val rawCam = repository.getCameraDecrypted(camId) ?: return@launch
            val spd = _ptzSpeed.value
            executeDualMove(rawCam, pan * spd, tilt * spd, zoom * spd)
                .onSuccess { protoLabel ->
                    val action = when {
                        zoom > 0f -> "Zoom +"
                        zoom < 0f -> "Zoom -"
                        else -> "Xoay PTZ"
                    }
                    _ptzFeedback.value = "$action [$protoLabel] (${(spd * 100).toInt()}%)"
                }
                .onFailure { err ->
                    _ptzFeedback.value = err.message ?: "Lỗi PTZ."
                }
        }
    }

    fun ptzStop(cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(camId) ?: return@launch
            executeDualStop(cam)
                .onSuccess { _ptzFeedback.value = "Đã dừng PTZ." }
                .onFailure { _ptzFeedback.value = it.message }
        }
    }

    fun ptzHome(saveAsHome: Boolean = false, cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        _selectedPtzCameraId.value = camId
        viewModelScope.launch {
            val rawCam = repository.getCameraDecrypted(camId) ?: return@launch
            val proto = resolvePtzProtocol(rawCam)
            if (proto == PtzProtocol.VAPIX) {
                val url = vapixUrlFor(rawCam)
                val res = if (saveAsHome) {
                    VapixPtzClient.setHome(url, rawCam.vapixChannel, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                } else {
                    VapixPtzClient.gotoHome(url, rawCam.vapixChannel, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                }
                res.onSuccess {
                    _ptzFeedback.value = if (saveAsHome) "Đã lưu Home [VAPIX]." else "Về vị trí Home [VAPIX]."
                }.onFailure { _ptzFeedback.value = it.message }
                return@launch
            }
            val (cam, errMsg) = ensurePtzEndpoint(rawCam)
            if (cam == null) {
                if (proto == PtzProtocol.AUTO) {
                    val url = vapixUrlFor(rawCam)
                    val res = if (saveAsHome) {
                        VapixPtzClient.setHome(url, rawCam.vapixChannel, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                    } else {
                        VapixPtzClient.gotoHome(url, rawCam.vapixChannel, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                    }
                    res.onSuccess {
                        _ptzFeedback.value = if (saveAsHome) "Đã lưu Home [VAPIX]." else "Về vị trí Home [VAPIX]."
                    }.onFailure { _ptzFeedback.value = errMsg ?: it.message }
                } else {
                    _ptzFeedback.value = errMsg ?: "Camera chưa hỗ trợ ONVIF PTZ."
                }
                return@launch
            }
            val token = cam.mainProfileToken.ifBlank { "Profile_1" }
            val res = if (saveAsHome) {
                OnvifPtzClient.setHome(cam.ptzServiceUrl, token, cam.username, cam.passwordPlain, cam.certPinSha256)
            } else {
                OnvifPtzClient.gotoHome(cam.ptzServiceUrl, token, cam.username, cam.passwordPlain, cam.certPinSha256)
            }
            res.onSuccess {
                _ptzFeedback.value = if (saveAsHome) "Đã lưu vị trí Home [ONVIF]." else "Đang quay về Home [ONVIF]."
            }.onFailure { _ptzFeedback.value = it.message }
        }
    }

    fun ptzSavePreset(name: String, cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        _selectedPtzCameraId.value = camId
        viewModelScope.launch {
            val rawCam = repository.getCameraDecrypted(camId) ?: return@launch
            if (resolvePtzProtocol(rawCam) == PtzProtocol.VAPIX) {
                VapixPtzClient.setPreset(vapixUrlFor(rawCam), rawCam.vapixChannel, name, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                    .onSuccess { tok ->
                        repository.savePreset(rawCam.id, tok, name)
                        _ptzFeedback.value = "Đã lưu Preset [VAPIX]: $name"
                    }
                    .onFailure { _ptzFeedback.value = it.message }
                return@launch
            }
            val (cam, errMsg) = ensurePtzEndpoint(rawCam)
            if (cam == null) {
                _ptzFeedback.value = errMsg ?: "Camera chưa có PTZ URL."
                return@launch
            }
            val token = cam.mainProfileToken.ifBlank { "Profile_1" }
            OnvifPtzClient.setPreset(cam.ptzServiceUrl, token, name, cam.username, cam.passwordPlain, cam.certPinSha256)
                .onSuccess { presetToken ->
                    repository.savePreset(cam.id, presetToken, name)
                    _ptzFeedback.value = "Đã lưu Preset [ONVIF]: $name"
                }
                .onFailure { _ptzFeedback.value = it.message }
        }
    }

    fun ptzGotoPreset(preset: PtzPresetEntity, cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId ?: preset.cameraId) ?: return
        viewModelScope.launch {
            val rawCam = repository.getCameraDecrypted(camId) ?: return@launch
            if (resolvePtzProtocol(rawCam) == PtzProtocol.VAPIX) {
                VapixPtzClient.gotoPreset(vapixUrlFor(rawCam), rawCam.vapixChannel, preset.token, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                    .onSuccess { _ptzFeedback.value = "Đang chuyển tới Preset [VAPIX]: ${preset.name}" }
                    .onFailure { _ptzFeedback.value = it.message }
                return@launch
            }
            val (cam, errMsg) = ensurePtzEndpoint(rawCam)
            if (cam == null) {
                _ptzFeedback.value = errMsg ?: "Camera chưa có PTZ URL."
                return@launch
            }
            val token = cam.mainProfileToken.ifBlank { "Profile_1" }
            OnvifPtzClient.gotoPreset(cam.ptzServiceUrl, token, preset.token, cam.username, cam.passwordPlain, cam.certPinSha256)
                .onSuccess { _ptzFeedback.value = "Đang di chuyển tới Preset [ONVIF]: ${preset.name}" }
                .onFailure { _ptzFeedback.value = it.message }
        }
    }

    fun ptzDeletePreset(preset: PtzPresetEntity, cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId ?: preset.cameraId) ?: return
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(camId) ?: return@launch
            if (resolvePtzProtocol(cam) == PtzProtocol.VAPIX) {
                VapixPtzClient.removePreset(vapixUrlFor(cam), cam.vapixChannel, preset.token, cam.username, cam.passwordPlain, cam.certPinSha256)
            } else if (cam.ptzServiceUrl.isNotBlank()) {
                val token = cam.mainProfileToken.ifBlank { "Profile_1" }
                OnvifPtzClient.removePreset(cam.ptzServiceUrl, token, preset.token, cam.username, cam.passwordPlain, cam.certPinSha256)
            }
            repository.deletePreset(cam.id, preset.token)
            _ptzFeedback.value = "Đã xóa Preset ${preset.name}."
        }
    }

    fun ptzRefreshStatus(cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        _selectedPtzCameraId.value = camId
        viewModelScope.launch {
            val rawCam = repository.getCameraDecrypted(camId) ?: return@launch
            if (resolvePtzProtocol(rawCam) == PtzProtocol.VAPIX) {
                VapixPtzClient.getStatus(vapixUrlFor(rawCam), rawCam.vapixChannel, rawCam.username, rawCam.passwordPlain, rawCam.certPinSha256)
                    .onSuccess {
                        _ptzStatus.value = it
                        _ptzFeedback.value = "Cập nhật trạng thái PTZ [VAPIX] OK."
                    }
                    .onFailure { _ptzFeedback.value = it.message }
                return@launch
            }
            val (cam, errMsg) = ensurePtzEndpoint(rawCam)
            if (cam == null) {
                _ptzStatus.value = PtzStatusReport(moveStatus = "Không hỗ trợ PTZ")
                _ptzFeedback.value = errMsg
                return@launch
            }
            val token = cam.mainProfileToken.ifBlank { "Profile_1" }
            OnvifPtzClient.getStatus(cam.ptzServiceUrl, token, cam.username, cam.passwordPlain, cam.certPinSha256)
                .onSuccess {
                    _ptzStatus.value = it
                    _ptzFeedback.value = "Cập nhật trạng thái PTZ [ONVIF] OK."
                }
                .onFailure { _ptzFeedback.value = it.message }
        }
    }

    fun ptzFocus(speed: Float, cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        _selectedPtzCameraId.value = camId
        viewModelScope.launch {
            var cam = repository.getCameraDecrypted(camId) ?: return@launch
            if (resolvePtzProtocol(cam) == PtzProtocol.VAPIX) {
                VapixPtzClient.moveFocus(vapixUrlFor(cam), cam.vapixChannel, speed, cam.username, cam.passwordPlain, cam.certPinSha256)
                    .onSuccess { _ptzFeedback.value = if (speed > 0) "Lấy nét xa [VAPIX]" else "Lấy nét gần [VAPIX]" }
                    .onFailure { _ptzFeedback.value = it.message }
                return@launch
            }
            if (cam.imagingServiceUrl.isBlank() && (cam.onvifServiceUrl.isNotBlank() || cam.supportsOnvif)) {
                cam = inspectAndPersistOnvif(cam).first
            }
            val imagingUrl = cam.imagingServiceUrl.ifBlank {
                if (cam.onvifServiceUrl.isNotBlank()) {
                    cam.onvifServiceUrl.replace("device_service", "imaging_service")
                } else ""
            }
            if (imagingUrl.isBlank()) {
                _ptzFeedback.value = "Lấy nét yêu cầu dịch vụ ONVIF Imaging hoặc VAPIX."
                return@launch
            }
            val token = cam.videoSourceToken.ifBlank { cam.mainProfileToken.ifBlank { "VideoSource_1" } }
            OnvifPtzClient.moveFocus(imagingUrl, token, speed, cam.username, cam.passwordPlain, cam.certPinSha256)
                .onSuccess { _ptzFeedback.value = if (speed > 0) "Lấy nét xa [ONVIF]" else "Lấy nét gần [ONVIF]" }
                .onFailure { _ptzFeedback.value = it.message }
        }
    }

    fun ptzFocusStop(cameraId: Long? = null) {
        val camId = resolveTargetCameraId(cameraId) ?: return
        viewModelScope.launch {
            val cam = repository.getCameraDecrypted(camId) ?: return@launch
            if (resolvePtzProtocol(cam) == PtzProtocol.VAPIX) {
                VapixPtzClient.stopFocus(vapixUrlFor(cam), cam.vapixChannel, cam.username, cam.passwordPlain, cam.certPinSha256)
                return@launch
            }
            val imagingUrl = cam.imagingServiceUrl.ifBlank {
                if (cam.onvifServiceUrl.isNotBlank()) {
                    cam.onvifServiceUrl.replace("device_service", "imaging_service")
                } else ""
            }
            if (imagingUrl.isBlank()) return@launch
            val token = cam.videoSourceToken.ifBlank { cam.mainProfileToken.ifBlank { "VideoSource_1" } }
            OnvifPtzClient.stopFocus(imagingUrl, token, cam.username, cam.passwordPlain, cam.certPinSha256)
        }
    }

    fun startPatrol(presets: List<PtzPresetEntity>, intervalSeconds: Int = 6) {
        if (presets.size < 2) {
            _ptzFeedback.value = "Cần tối thiểu 2 Preset để chạy Patrol/Tour."
            return
        }
        stopPatrol()
        _isPatrolling.value = true
        patrolJob = viewModelScope.launch {
            var idx = 0
            while (isActive && _isPatrolling.value) {
                ptzGotoPreset(presets[idx % presets.size])
                idx++
                delay(intervalSeconds * 1000L)
            }
        }
    }

    fun stopPatrol() {
        _isPatrolling.value = false
        patrolJob?.cancel()
        patrolJob = null
    }

    // Events
    fun acknowledgeEvent(id: Long) {
        viewModelScope.launch { repository.acknowledgeEvent(id) }
    }

    fun acknowledgeAllEvents() {
        viewModelScope.launch { repository.acknowledgeAllEvents() }
    }

    fun clearAllEvents() {
        viewModelScope.launch { repository.clearEvents() }
    }

    // Settings & Security
    fun enablePin(newPin: String) {
        viewModelScope.launch {
            val hashed = PinCrypto.hashPin(newPin)
            prefs.setPin(true, hashed.hashB64, hashed.saltB64)
            showMessage("Đã bật khóa ứng dụng bằng mã PIN.")
        }
    }

    fun disablePin() {
        viewModelScope.launch {
            prefs.clearPin()
            _isLocked.value = false
            showMessage("Đã tắt khóa mã PIN.")
        }
    }

    fun updateAutoLock(seconds: Int) = viewModelScope.launch { prefs.updateAutoLock(seconds) }
    fun updateLowBandwidth(enabled: Boolean) = viewModelScope.launch { prefs.updateLowBandwidth(enabled) }
    fun updateAutoQuality(enabled: Boolean) = viewModelScope.launch { prefs.updateAutoQuality(enabled) }
    fun updateNotifications(enabled: Boolean) = viewModelScope.launch { prefs.updateNotifications(enabled) }
    fun updateWatchdogInterval(sec: Int) = viewModelScope.launch { prefs.updateWatchdogInterval(sec) }
    fun updateStorageWarnMb(mb: Int) = viewModelScope.launch { prefs.updateStorageWarnThresholdMb(mb) }
    fun updateExternalConsent(allowed: Boolean) = viewModelScope.launch { prefs.updateExternalConsent(allowed) }
    fun updatePreferTcpRtsp(preferTcp: Boolean) = viewModelScope.launch { prefs.updatePreferTcpRtsp(preferTcp) }

    fun updateAutoTrackingEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.updateAutoTrackingEnabled(enabled)
        if (!enabled) {
            _autoTrackingCameraId.value = null
            _trackingStatusText.value = null
            trackingPulseJob?.cancel()
        }
    }
    fun updateAutoTrackingMode(mode: String) = viewModelScope.launch { prefs.updateAutoTrackingMode(mode) }
    fun updateAutoTrackingSensitivity(value: Int) = viewModelScope.launch { prefs.updateAutoTrackingSensitivity(value) }
    fun updateAutoTrackingDeadzone(value: Float) = viewModelScope.launch { prefs.updateAutoTrackingDeadzone(value) }
    fun updateAutoTrackingMaxSpeed(value: Float) = viewModelScope.launch { prefs.updateAutoTrackingMaxSpeed(value) }
    fun updateAutoTrackingCooldownMs(ms: Int) = viewModelScope.launch { prefs.updateAutoTrackingCooldownMs(ms) }
    fun updateAutoTrackingInvertPan(invert: Boolean) = viewModelScope.launch { prefs.updateAutoTrackingInvertPan(invert) }
    fun updateAutoTrackingInvertTilt(invert: Boolean) = viewModelScope.launch { prefs.updateAutoTrackingInvertTilt(invert) }
    fun updateAutoTrackingReturnHomeSec(sec: Int) = viewModelScope.launch { prefs.updateAutoTrackingReturnHomeSec(sec) }
    fun updateShowTrackingOverlay(show: Boolean) = viewModelScope.launch { prefs.updateShowTrackingOverlay(show) }
    fun updateDefaultPtzProtocol(protocol: String) = viewModelScope.launch { prefs.updateDefaultPtzProtocol(protocol) }
    fun updatePtzPulseMs(ms: Int) = viewModelScope.launch { prefs.updatePtzPulseMs(ms) }
    fun updateKeepScreenOnLive(enabled: Boolean) = viewModelScope.launch { prefs.updateKeepScreenOnLive(enabled) }
    fun updateShowTelemetryHud(enabled: Boolean) = viewModelScope.launch { prefs.updateShowTelemetryHud(enabled) }
    fun updateAutoReconnectOnError(enabled: Boolean) = viewModelScope.launch { prefs.updateAutoReconnectOnError(enabled) }

    fun updateAiEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.updateAiEnabled(enabled)
        if (!enabled) {
            trackingPulseJob?.cancel()
            _latestAiStats.value = AiRuntimeStats()
        }
    }
    fun updateAiPtzAutoTrackEnabled(enabled: Boolean) = viewModelScope.launch { prefs.updateAiPtzAutoTrackEnabled(enabled) }
    fun updateAiPtzPermissionGranted(granted: Boolean) = viewModelScope.launch { prefs.updateAiPtzPermissionGranted(granted) }
    fun updateAiMultiObjectTracking(enabled: Boolean) = viewModelScope.launch { prefs.updateAiMultiObjectTracking(enabled) }
    fun updateAiTargetClassesCsv(csv: String) = viewModelScope.launch { prefs.updateAiTargetClassesCsv(csv) }
    fun updateAiConfidenceThreshold(value: Float) = viewModelScope.launch { prefs.updateAiConfidenceThreshold(value) }
    fun updateAiAnalysisFps(fps: Int) = viewModelScope.launch { prefs.updateAiAnalysisFps(fps) }
    fun updateAiInputSize(size: Int) = viewModelScope.launch { prefs.updateAiInputSize(size) }
    fun updateAiUseNnapi(enabled: Boolean) = viewModelScope.launch { prefs.updateAiUseNnapi(enabled) }
    fun updateAiActiveModelPath(path: String) = viewModelScope.launch { prefs.updateAiActiveModelPath(path) }
    fun updateAiThermalThrottleEnabled(enabled: Boolean) = viewModelScope.launch { prefs.updateAiThermalThrottleEnabled(enabled) }
    fun updateAiControlZoneMargin(margin: Float) = viewModelScope.launch { prefs.updateAiControlZoneMargin(margin) }
    fun applyAiPreset(profile: String) = viewModelScope.launch {
        when (profile) {
            "TURBO" -> {
                prefs.applyAiProfile(
                    confidence = 0.28f,
                    sensitivity = 9,
                    fps = 10,
                    inputSize = 640,
                    deadzone = 0.08f,
                    cooldownMs = 400,
                    maxSpeed = 0.85f,
                    pulseMs = 150
                )
                showMessage("Đã bật chế độ Siêu nhạy (bắt xa, bám nhanh).")
            }
            "LOW_FP" -> {
                prefs.applyAiProfile(
                    confidence = 0.58f,
                    sensitivity = 4,
                    fps = 4,
                    inputSize = 416,
                    deadzone = 0.18f,
                    cooldownMs = 1000,
                    maxSpeed = 0.55f,
                    pulseMs = 180
                )
                showMessage("Đã bật chế độ Ít báo giả.")
            }
            else -> {
                prefs.applyAiProfile(
                    confidence = 0.40f,
                    sensitivity = 6,
                    fps = 6,
                    inputSize = 416,
                    deadzone = 0.14f,
                    cooldownMs = 700,
                    maxSpeed = 0.65f,
                    pulseMs = 160
                )
                showMessage("Đã bật chế độ Cân bằng.")
            }
        }
    }
    fun clearAiHistory() = viewModelScope.launch {
        repository.clearAiHistory()
        showMessage("Đã xóa lịch sử nhận diện AI.")
    }

    suspend fun exportBackupJson(): String = repository.exportCamerasJson()

    fun importBackupJson(json: String) {
        viewModelScope.launch {
            repository.importCamerasJson(json)
                .onSuccess { count -> showMessage("Đã nhập $count camera từ tệp sao lưu.") }
                .onFailure { err -> showMessage("Lỗi nhập JSON: ${err.message}") }
        }
    }

    private suspend fun raiseAlert(
        cameraId: Long?,
        cameraName: String,
        type: String,
        severity: AlertSeverity,
        title: String,
        message: String
    ) {
        repository.logEvent(cameraId, cameraName, type, severity, title, message)
        if (settings.value.notificationsEnabled) {
            VmsNotificationHelper.postAlert(
                appContext,
                id = ((cameraId ?: 9000L) * 31 + type.hashCode()).toInt(),
                title = title,
                message = message
            )
        }
    }

    private fun startWatchdogLoop() {
        watchdogJob?.cancel()
        watchdogJob = viewModelScope.launch {
            delay(4_000L)
            while (isActive) {
                refreshSystemStats()
                val s = settings.value
                val freeMb = _storageStats.value.freeMb
                val now = System.currentTimeMillis()
                if (freeMb in 1 until s.storageWarnThresholdMb &&
                    now - lastLowStorageAlertAt > 15 * 60 * 1000L
                ) {
                    lastLowStorageAlertAt = now
                    raiseAlert(
                        cameraId = null,
                        cameraName = "Bộ nhớ",
                        type = "LOW_STORAGE",
                        severity = AlertSeverity.WARNING,
                        title = "Dung lượng lưu trữ thấp",
                        message = "Chỉ còn $freeMb MB trống (ngưỡng cảnh báo ${s.storageWarnThresholdMb} MB)."
                    )
                }
                val reconnectable = repository.getAllCamerasOnce().filter { it.autoReconnect }
                if (reconnectable.isNotEmpty()) {
                    val batchSize = minOf(12, reconnectable.size)
                    val start = watchdogCursor % reconnectable.size
                    for (offset in 0 until batchSize) {
                        val cam = reconnectable[(start + offset) % reconnectable.size]
                        checkCameraNow(cam.id)
                    }
                    watchdogCursor = (start + batchSize) % reconnectable.size
                }
                delay(s.watchdogIntervalSeconds.coerceIn(10, 300) * 1000L)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        recorder.stop()
        watchdogJob?.cancel()
        rotationJob?.cancel()
        patrolJob?.cancel()
        trackingPulseJob?.cancel()
    }
}
