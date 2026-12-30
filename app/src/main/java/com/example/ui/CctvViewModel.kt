package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CameraBrand
import com.example.data.CameraDevice
import com.example.data.CameraRepository
import com.example.data.DiscoveredCamera
import com.example.data.MAX_CAMERAS_LIMIT
import com.example.data.OnvifProbeResult
import com.example.data.PtzPreset
import com.example.data.UserRole
import com.example.data.VmsTab
import com.example.data.WallLayoutMode
import com.example.digitaltwin.DigitalTwinAnalysis
import com.example.digitaltwin.DigitalTwinAnalyzer
import com.example.events.EventSeverity
import com.example.events.EventStore
import com.example.events.VmsEvent
import com.example.events.VmsEventType
import com.example.health.CameraHealthSnapshot
import com.example.health.PredictiveHealthAnalyzer
import com.example.network.DiscoveryUpdate
import com.example.network.LatencyBenchmarkResult
import com.example.network.LocalNetworkHelper
import com.example.network.NetworkDiagnostics
import com.example.network.NetworkTopologySnapshot
import com.example.network.OnvifClient
import com.example.network.OnvifDiscovery
import com.example.security.AuditEntry
import com.example.security.AuditLogStore
import com.example.security.AuditSeverity
import com.example.security.SecureCredentialCipher
import com.example.vision.VisionFrameMetrics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CctvUiState(
    val activeTab: VmsTab = VmsTab.WALL,
    val cameras: List<CameraDevice> = emptyList(),
    val layoutMode: WallLayoutMode = WallLayoutMode.SINGLE,
    val selectedBrandFilter: CameraBrand? = null,
    val selectedGroupFilter: String? = null,
    val searchQuery: String = "",
    val activeCameraId: String? = null,
    val showScanSheet: Boolean = false,
    val showAddDialog: Boolean = false,
    val editingCamera: CameraDevice? = null,
    val prefillDiscovered: DiscoveredCamera? = null,
    val discoveryState: DiscoveryUpdate = DiscoveryUpdate(
        isScanning = false,
        subnetPrefix = "",
        scannedCount = 0,
        totalCount = 0,
        devices = emptyList(),
        hasLocalLan = true,
    ),
    val isProbingOnvif: Boolean = false,
    val probeResult: OnvifProbeResult? = null,
    val ptzStatus: String = "",
    val ptzStatusSuccess: Boolean? = null,
    val presets: List<PtzPreset> = emptyList(),
    val isLoadingPresets: Boolean = false,
    val isPatrolRunning: Boolean = false,
    val hasNetwork: Boolean = true,
    val hasLocalLan: Boolean = true,
    val snackbarMessage: String? = null,
    // Next-Gen VMS state
    val events: List<VmsEvent> = emptyList(),
    val auditLogs: List<AuditEntry> = emptyList(),
    val healthMap: Map<String, CameraHealthSnapshot> = emptyMap(),
    val isBenchmarking: Boolean = false,
    val topology: NetworkTopologySnapshot = NetworkTopologySnapshot("", "", "", "offline", emptyList()),
    val digitalTwinAnalysis: DigitalTwinAnalysis = DigitalTwinAnalysis(0f, 0f, emptyList(), emptyList(), emptyList(), 0),
    val activeRole: UserRole = UserRole.ADMIN,
    val adminPinHash: String = "",
    val keystoreReady: Boolean = false,
    val directorRecommendedCamId: String? = null,
    val directorReason: String = "",
)

private data class RawTelemetryAccumulator(
    var isOnline: Boolean = false,
    var actualFps: Float = 0f,
    var stallCount: Int = 0,
    var recoveryAttempts: Int = 0,
    var totalChecks: Int = 0,
    var okChecks: Int = 0,
    var lastBenchmark: LatencyBenchmarkResult? = null,
    var lastVision: VisionFrameMetrics? = null,
    val rttHistoryMs: MutableList<Long> = mutableListOf(),
)

class CctvViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = CameraRepository(appContext)
    private val eventStore = EventStore(appContext)
    private val auditStore = AuditLogStore(appContext)
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _uiState = MutableStateFlow(
        run {
            val net = LocalNetworkHelper.inspect(appContext)
            CctvUiState(
                hasNetwork = net.hasInternet,
                hasLocalLan = net.hasLocalLan,
                keystoreReady = SecureCredentialCipher.isHardwareBackedReady(),
            )
        },
    )
    val uiState: StateFlow<CctvUiState> = _uiState.asStateFlow()

    private val telemetryMap = mutableMapOf<String, RawTelemetryAccumulator>()
    private val lastVisionEventTime = mutableMapOf<String, Long>()
    private var scanJob: Job? = null
    private var ptzJob: Job? = null
    private var autoHomeJob: Job? = null
    private var patrolJob: Job? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshNetworkStatus()
        }

        override fun onLost(network: Network) {
            refreshNetworkStatus()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            refreshNetworkStatus()
        }
    }

    init {
        viewModelScope.launch {
            repository.migratePlaintextCredentialsIfNeeded()
        }
        viewModelScope.launch {
            repository.camerasFlow.collect { list ->
                _uiState.update { state ->
                    val activeStillExists = list.any { it.id == state.activeCameraId }
                    val twin = DigitalTwinAnalyzer.analyze(list)
                    state.copy(
                        cameras = list,
                        activeCameraId = if (activeStillExists) state.activeCameraId else null,
                        digitalTwinAnalysis = twin,
                        topology = NetworkDiagnostics.getLocalNetworkInfo(list.map { it.host }),
                    )
                }
                refreshDirectorRecommendation()
            }
        }
        viewModelScope.launch {
            repository.layoutFlow.collect { mode ->
                _uiState.update { it.copy(layoutMode = mode) }
            }
        }
        viewModelScope.launch {
            repository.roleFlow.collect { role ->
                _uiState.update { it.copy(activeRole = role) }
            }
        }
        viewModelScope.launch {
            repository.adminPinHashFlow.collect { hash ->
                _uiState.update { it.copy(adminPinHash = hash) }
            }
        }
        viewModelScope.launch {
            eventStore.eventsFlow.collect { events ->
                _uiState.update { it.copy(events = events) }
                refreshDirectorRecommendation()
            }
        }
        viewModelScope.launch {
            auditStore.entriesFlow.collect { logs ->
                _uiState.update { it.copy(auditLogs = logs) }
            }
        }
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
        } catch (_: Exception) {
        }
        refreshNetworkStatus()
    }

    override fun onCleared() {
        scanJob?.cancel()
        patrolJob?.cancel()
        autoHomeJob?.cancel()
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
        super.onCleared()
    }

    fun setTab(tab: VmsTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == VmsTab.HEALTH) {
            refreshTopology()
        }
    }

    fun setLayoutMode(mode: WallLayoutMode) {
        viewModelScope.launch { repository.setLayoutMode(mode) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setBrandFilter(brand: CameraBrand?) {
        _uiState.update { it.copy(selectedBrandFilter = brand) }
    }

    fun setGroupFilter(group: String?) {
        _uiState.update { it.copy(selectedGroupFilter = group) }
    }

    fun openCamera(camera: CameraDevice) {
        stopPatrol()
        autoHomeJob?.cancel()
        _uiState.update {
            it.copy(
                activeCameraId = camera.id,
                ptzStatus = "",
                ptzStatusSuccess = null,
                presets = emptyList(),
            )
        }
        loadPresets(camera)
    }

    fun closeLiveCamera() {
        stopPatrol()
        autoHomeJob?.cancel()
        _uiState.update {
            it.copy(
                activeCameraId = null,
                ptzStatus = "",
                ptzStatusSuccess = null,
            )
        }
    }

    fun openScanSheet() {
        if (!_uiState.value.activeRole.canEdit) {
            showMessage("Chế độ ${_uiState.value.activeRole.label} không có quyền quét/thêm camera.")
            return
        }
        _uiState.update { it.copy(showScanSheet = true) }
        if (!_uiState.value.discoveryState.isScanning) {
            startLanScan()
        }
    }

    fun closeScanSheet() {
        stopLanScan()
        _uiState.update { it.copy(showScanSheet = false) }
    }

    fun startLanScan() {
        scanJob?.cancel()
        viewModelScope.launch {
            auditStore.log(_uiState.value.activeRole.name, "LAN_SCAN", "Bắt đầu quét WS-Discovery & TCP /24")
        }
        scanJob = viewModelScope.launch {
            OnvifDiscovery.scanLan(appContext).collect { update ->
                _uiState.update { it.copy(discoveryState = update) }
            }
        }
    }

    fun stopLanScan() {
        scanJob?.cancel()
        scanJob = null
        _uiState.update { state ->
            state.copy(discoveryState = state.discoveryState.copy(isScanning = false))
        }
    }

    fun openManualAdd(prefill: DiscoveredCamera? = null) {
        if (!_uiState.value.activeRole.canEdit) {
            showMessage("Cần quyền Quản trị (Admin) để thêm camera.")
            return
        }
        _uiState.update {
            it.copy(
                showScanSheet = false,
                showAddDialog = true,
                editingCamera = null,
                prefillDiscovered = prefill,
                probeResult = null,
                isProbingOnvif = false,
            )
        }
    }

    fun openEditCamera(camera: CameraDevice) {
        if (!_uiState.value.activeRole.canEdit) {
            showMessage("Cần quyền Quản trị (Admin) để sửa camera.")
            return
        }
        _uiState.update {
            it.copy(
                showAddDialog = true,
                editingCamera = camera,
                prefillDiscovered = null,
                probeResult = null,
                isProbingOnvif = false,
            )
        }
    }

    fun closeAddDialog() {
        _uiState.update {
            it.copy(
                showAddDialog = false,
                editingCamera = null,
                prefillDiscovered = null,
                probeResult = null,
                isProbingOnvif = false,
            )
        }
    }

    fun saveCamera(camera: CameraDevice) {
        if (!_uiState.value.activeRole.canEdit) {
            showMessage("Không đủ quyền RBAC để lưu thay đổi.")
            return
        }
        viewModelScope.launch {
            val isNew = _uiState.value.cameras.none { it.id == camera.id }
            val ok = repository.saveCamera(camera)
            if (!ok) {
                showMessage("Đã đạt giới hạn tối đa $MAX_CAMERAS_LIMIT camera.")
                return@launch
            }
            auditStore.log(
                actorRole = _uiState.value.activeRole.name,
                action = if (isNew) "CAMERA_ADD" else "CAMERA_UPDATE",
                detail = "${camera.name} (${camera.brand.shortName} · ${camera.host}:${camera.rtspPort})",
            )
            closeAddDialog()
            _uiState.update { it.copy(snackbarMessage = "Đã lưu mã hóa \"${camera.name}\"") }
        }
    }

    fun moveCameraOrder(cameraId: String, direction: Int) {
        if (!_uiState.value.activeRole.canEdit) return
        val list = _uiState.value.cameras.toMutableList()
        val idx = list.indexOfFirst { it.id == cameraId }
        if (idx < 0) return
        val targetIdx = (idx + direction).coerceIn(0, list.lastIndex)
        if (targetIdx == idx) return
        val item = list.removeAt(idx)
        list.add(targetIdx, item)
        viewModelScope.launch {
            repository.reorderCameras(list.map { it.id })
        }
    }

    fun deleteCamera(camera: CameraDevice) {
        if (!_uiState.value.activeRole.canEdit) {
            showMessage("Cần quyền Admin để xóa camera.")
            return
        }
        viewModelScope.launch {
            repository.deleteCamera(camera.id)
            telemetryMap.remove(camera.id)
            auditStore.log(
                actorRole = _uiState.value.activeRole.name,
                action = "CAMERA_DELETE",
                detail = "Xóa ${camera.name} (${camera.host})",
                severity = AuditSeverity.WARNING,
            )
            _uiState.update { it.copy(snackbarMessage = "Đã xóa \"${camera.name}\"") }
        }
    }

    fun toggleCameraTransport(camera: CameraDevice) {
        val updated = camera.copy(useTcpTransport = !camera.useTcpTransport)
        viewModelScope.launch {
            repository.saveCamera(updated)
            _uiState.update {
                it.copy(
                    snackbarMessage = if (updated.useTcpTransport) {
                        "Đã chuyển RTSP sang TCP"
                    } else {
                        "Đã chuyển RTSP sang UDP"
                    },
                )
            }
        }
    }

    fun probeOnvif(draftCamera: CameraDevice) {
        _uiState.update { it.copy(isProbingOnvif = true, probeResult = null) }
        viewModelScope.launch {
            val result = OnvifClient.probeDevice(draftCamera)
            _uiState.update { it.copy(isProbingOnvif = false, probeResult = result) }
        }
    }

    fun updateTwinPlacement(
        camera: CameraDevice,
        twinX: Float,
        twinY: Float,
        headingDeg: Float = camera.twinHeadingDeg,
        fovDeg: Float = camera.twinFovDeg,
        rangeNorm: Float = camera.twinRangeNorm,
    ) {
        if (!_uiState.value.activeRole.canEdit) return
        val updated = camera.copy(
            twinX = twinX.coerceIn(0.03f, 0.97f),
            twinY = twinY.coerceIn(0.03f, 0.97f),
            twinHeadingDeg = ((headingDeg % 360f) + 360f) % 360f,
            twinFovDeg = fovDeg.coerceIn(20f, 160f),
            twinRangeNorm = rangeNorm.coerceIn(0.10f, 0.75f),
        )
        viewModelScope.launch {
            repository.saveCamera(updated)
        }
    }

    // --- Next-Gen PTZ ---
    fun movePtz(camera: CameraDevice, pan: Float, tilt: Float, zoom: Float) {
        if (!_uiState.value.activeRole.canPtz) {
            showMessage("Chế độ Viewer không có quyền điều khiển PTZ.")
            return
        }
        stopPatrol()
        ptzJob?.cancel()
        ptzJob = viewModelScope.launch {
            val result = OnvifClient.ptzContinuousMove(camera, pan, tilt, zoom)
            _uiState.update {
                it.copy(
                    ptzStatus = result.statusText,
                    ptzStatusSuccess = result.success,
                )
            }
            if (result.success) {
                scheduleAutoReturnHome(camera)
            }
        }
    }

    fun stopPtz(camera: CameraDevice) {
        if (!_uiState.value.activeRole.canPtz) return
        ptzJob?.cancel()
        ptzJob = viewModelScope.launch {
            val result = OnvifClient.ptzStop(camera)
            if (result.statusText.isNotBlank()) {
                _uiState.update {
                    it.copy(
                        ptzStatus = result.statusText,
                        ptzStatusSuccess = result.success,
                    )
                }
            }
            scheduleAutoReturnHome(camera)
        }
    }

    fun gotoHome(camera: CameraDevice) {
        if (!_uiState.value.activeRole.canPtz) {
            showMessage("Chế độ Viewer không có quyền PTZ.")
            return
        }
        stopPatrol()
        autoHomeJob?.cancel()
        viewModelScope.launch {
            val result = OnvifClient.ptzGotoHome(camera)
            _uiState.update {
                it.copy(
                    ptzStatus = result.statusText,
                    ptzStatusSuccess = result.success,
                )
            }
            if (result.success) {
                auditStore.log(_uiState.value.activeRole.name, "PTZ_HOME", "${camera.name} → Home")
                eventStore.recordEvent(
                    VmsEvent(
                        cameraId = camera.id,
                        cameraName = camera.name,
                        brandShort = camera.brand.shortName,
                        type = VmsEventType.PTZ,
                        detail = "Về vị trí gốc (Home)",
                    ),
                )
            }
        }
    }

    fun setAutoReturnHome(camera: CameraDevice, seconds: Int) {
        if (!_uiState.value.activeRole.canPtz) return
        val updated = camera.copy(autoReturnHomeSec = seconds)
        viewModelScope.launch {
            repository.saveCamera(updated)
            if (seconds == 0) {
                autoHomeJob?.cancel()
            } else {
                showMessage("Tự động về gốc sau ${seconds}s không thao tác.")
            }
        }
    }

    private fun scheduleAutoReturnHome(camera: CameraDevice) {
        autoHomeJob?.cancel()
        val delaySec = camera.autoReturnHomeSec
        if (delaySec <= 0) return
        autoHomeJob = viewModelScope.launch {
            delay(delaySec * 1000L)
            if (_uiState.value.activeCameraId == camera.id && !_uiState.value.isPatrolRunning) {
                val res = OnvifClient.ptzGotoHome(camera)
                _uiState.update {
                    it.copy(
                        ptzStatus = "Auto-Home: ${res.statusText}",
                        ptzStatusSuccess = res.success,
                    )
                }
            }
        }
    }

    fun toggleSmartPatrol(camera: CameraDevice) {
        if (!_uiState.value.activeRole.canPtz) {
            showMessage("Chế độ Viewer không có quyền PTZ Patrol.")
            return
        }
        if (_uiState.value.isPatrolRunning) {
            stopPatrol()
            return
        }
        val presets = _uiState.value.presets
        if (presets.size < 2) {
            showMessage("Cần tối thiểu 2 Preset đã lưu trên camera để chạy Smart Patrol.")
            return
        }
        autoHomeJob?.cancel()
        _uiState.update { it.copy(isPatrolRunning = true, ptzStatus = "Patrol đang chạy...") }
        patrolJob = viewModelScope.launch {
            var idx = 0
            while (true) {
                val target = presets[idx % presets.size]
                val res = OnvifClient.gotoPreset(camera, target.token)
                _uiState.update {
                    it.copy(
                        ptzStatus = "Patrol → ${target.name}",
                        ptzStatusSuccess = res.success,
                    )
                }
                idx++
                delay(8_000L)
            }
        }
    }

    private fun stopPatrol() {
        patrolJob?.cancel()
        patrolJob = null
        if (_uiState.value.isPatrolRunning) {
            _uiState.update { it.copy(isPatrolRunning = false) }
        }
    }

    fun loadPresets(camera: CameraDevice) {
        _uiState.update { it.copy(isLoadingPresets = true) }
        viewModelScope.launch {
            val list = OnvifClient.getPresets(camera)
            _uiState.update { it.copy(presets = list, isLoadingPresets = false) }
        }
    }

    fun gotoPreset(camera: CameraDevice, preset: PtzPreset) {
        if (!_uiState.value.activeRole.canPtz) return
        stopPatrol()
        viewModelScope.launch {
            val result = OnvifClient.gotoPreset(camera, preset.token)
            _uiState.update {
                it.copy(
                    ptzStatus = result.statusText,
                    ptzStatusSuccess = result.success,
                )
            }
            scheduleAutoReturnHome(camera)
        }
    }

    fun savePreset(camera: CameraDevice, name: String) {
        if (!_uiState.value.activeRole.canPtz) return
        viewModelScope.launch {
            val result = OnvifClient.setPreset(camera, name)
            _uiState.update {
                it.copy(
                    ptzStatus = result.statusText,
                    ptzStatusSuccess = result.success,
                )
            }
            if (result.success) {
                auditStore.log(_uiState.value.activeRole.name, "PTZ_SAVE_PRESET", "${camera.name} · $name")
                loadPresets(camera)
            }
        }
    }

    // --- Real Stream Health, Self-Healing & Edge AI Telemetry ---
    fun reportStreamState(camera: CameraDevice, isOnline: Boolean, stalled: Boolean = false) {
        val acc = telemetryMap.getOrPut(camera.id) { RawTelemetryAccumulator() }
        val wasOnline = acc.isOnline
        acc.isOnline = isOnline
        acc.totalChecks++
        if (isOnline) acc.okChecks++
        if (stalled) acc.stallCount++
        rebuildHealthSnapshot(camera)

        if (!isOnline && wasOnline) {
            viewModelScope.launch {
                eventStore.recordEvent(
                    VmsEvent(
                        cameraId = camera.id,
                        cameraName = camera.name,
                        brandShort = camera.brand.shortName,
                        type = VmsEventType.DISCONNECT,
                        severity = EventSeverity.CRITICAL,
                        detail = "Luồng video bị ngắt kết nối (${camera.host})",
                    ),
                )
            }
        }
    }

    fun reportSelfHealAction(camera: CameraDevice, actionDetail: String) {
        val acc = telemetryMap.getOrPut(camera.id) { RawTelemetryAccumulator() }
        acc.recoveryAttempts++
        rebuildHealthSnapshot(camera)
        viewModelScope.launch {
            auditStore.log(_uiState.value.activeRole.name, "SELF_HEAL", "${camera.name}: $actionDetail")
            eventStore.recordEvent(
                VmsEvent(
                    cameraId = camera.id,
                    cameraName = camera.name,
                    brandShort = camera.brand.shortName,
                    type = VmsEventType.SELF_HEAL,
                    severity = EventSeverity.INFO,
                    detail = actionDetail,
                ),
            )
        }
    }

    fun reportVisionMetrics(camera: CameraDevice, metrics: VisionFrameMetrics) {
        val acc = telemetryMap.getOrPut(camera.id) { RawTelemetryAccumulator() }
        acc.lastVision = metrics
        rebuildHealthSnapshot(camera)

        val now = System.currentTimeMillis()
        val lastEvent = lastVisionEventTime[camera.id] ?: 0L
        if (now - lastEvent < 10_000L) return

        val detected = when {
            metrics.isTamperedOrOccluded -> Triple(
                VmsEventType.TAMPER,
                EventSeverity.CRITICAL,
                "Ống kính có dấu hiệu bị che / tối bất thường (σ=${metrics.lumaStdDev.toInt()})",
            )
            metrics.isBlurred -> Triple(
                VmsEventType.BLUR,
                EventSeverity.WARNING,
                "Phát hiện hình ảnh mờ (Sharpness ${metrics.sharpnessScore.toInt()}/100)",
            )
            metrics.isSceneShifted -> Triple(
                VmsEventType.SCENE_SHIFT,
                EventSeverity.WARNING,
                "Cảnh quay thay đổi đột ngột / nghi lệch góc (${metrics.sceneChangeScore.toInt()}%)",
            )
            metrics.loiteringSeconds >= 10 -> Triple(
                VmsEventType.LOITERING,
                EventSeverity.WARNING,
                "Chuyển động lưu lại ${metrics.loiteringSeconds}s trong vùng giám sát",
            )
            metrics.lineCrossed -> Triple(
                VmsEventType.LINE_CROSSING,
                EventSeverity.WARNING,
                "Vượt qua vạch ảo phân tích chuyển động",
            )
            metrics.intrusionActive && metrics.motionPercent >= 4.0f -> Triple(
                VmsEventType.INTRUSION,
                EventSeverity.WARNING,
                "Xâm nhập vùng giám sát (${String.format("%.1f", metrics.motionPercent)}% khung hình)",
            )
            metrics.motionPercent >= 8.0f -> Triple(
                VmsEventType.MOTION,
                EventSeverity.INFO,
                "Chuyển động đáng chú ý (${String.format("%.1f", metrics.motionPercent)}%)" +
                    if (metrics.dominantColorName.isNotBlank()) " · Màu ${metrics.dominantColorName}" else "",
            )
            else -> null
        }

        if (detected != null) {
            lastVisionEventTime[camera.id] = now
            viewModelScope.launch {
                eventStore.recordEvent(
                    VmsEvent(
                        cameraId = camera.id,
                        cameraName = camera.name,
                        brandShort = camera.brand.shortName,
                        type = detected.first,
                        severity = detected.second,
                        detail = detected.third,
                        dominantColor = metrics.dominantColorName,
                        zoneLabel = if (metrics.intrusionActive) "Vùng A" else "",
                        metricValue = metrics.motionPercent,
                    ),
                )
            }
        }
    }

    fun runHealthBenchmarkAll() {
        val list = _uiState.value.cameras
        if (list.isEmpty()) {
            showMessage("Chưa có camera nào để kiểm tra sức khỏe.")
            return
        }
        _uiState.update { it.copy(isBenchmarking = true) }
        viewModelScope.launch {
            refreshTopology()
            for (cam in list) {
                val res = NetworkDiagnostics.runLatencyBenchmark(cam.host, cam.rtspPort, samples = 4)
                val acc = telemetryMap.getOrPut(cam.id) { RawTelemetryAccumulator() }
                acc.lastBenchmark = res
                acc.totalChecks++
                if (res.samplesSucceeded > 0) {
                    acc.okChecks++
                    acc.isOnline = true
                    acc.rttHistoryMs.add(res.avgRttMs)
                    if (acc.rttHistoryMs.size > 16) acc.rttHistoryMs.removeAt(0)
                } else {
                    acc.isOnline = false
                }
                rebuildHealthSnapshot(cam)
            }
            _uiState.update { it.copy(isBenchmarking = false) }
            auditStore.log(_uiState.value.activeRole.name, "HEALTH_BENCHMARK", "Kiểm tra RTT/Jitter cho ${list.size} camera")
            refreshDirectorRecommendation()
        }
    }

    fun refreshTopology() {
        val hosts = _uiState.value.cameras.map { it.host }
        _uiState.update {
            it.copy(topology = NetworkDiagnostics.getLocalNetworkInfo(hosts))
        }
    }

    private fun rebuildHealthSnapshot(camera: CameraDevice) {
        val acc = telemetryMap[camera.id] ?: return
        val snapshot = PredictiveHealthAnalyzer.analyze(
            cameraId = camera.id,
            cameraName = camera.name,
            isOnline = acc.isOnline,
            actualFps = acc.actualFps,
            stallCount = acc.stallCount,
            recoveryAttempts = acc.recoveryAttempts,
            benchmark = acc.lastBenchmark,
            vision = acc.lastVision,
            rttHistoryMs = acc.rttHistoryMs.toList(),
            totalChecks = acc.totalChecks,
            okChecks = acc.okChecks,
        )
        _uiState.update { state ->
            state.copy(healthMap = state.healthMap + (camera.id to snapshot))
        }
    }

    private fun refreshDirectorRecommendation() {
        val cams = _uiState.value.cameras
        if (cams.isEmpty()) {
            _uiState.update { it.copy(directorRecommendedCamId = null, directorReason = "") }
            return
        }
        val recentWindowMs = System.currentTimeMillis() - 10 * 60_000L
        val recentByCam = _uiState.value.events
            .filter { it.timestampMs >= recentWindowMs && it.type != VmsEventType.PTZ }
            .groupBy { it.cameraId }

        val best = cams.maxByOrNull { cam ->
            val evScore = (recentByCam[cam.id]?.sumOf { ev ->
                when (ev.severity) {
                    EventSeverity.CRITICAL -> 5
                    EventSeverity.WARNING -> 3
                    EventSeverity.INFO -> 1
                }
            } ?: 0)
            val health = _uiState.value.healthMap[cam.id]?.healthScore ?: 60
            evScore * 20 + health / 5
        }
        val count = best?.let { recentByCam[it.id]?.size ?: 0 } ?: 0
        val reason = if (best != null && count > 0) {
            "Ưu tiên ${best.name}: $count sự kiện mới trong 10 phút qua"
        } else if (best != null) {
            "Khuyến nghị ${best.name}: kết nối ổn định nhất hiện tại"
        } else {
            ""
        }
        _uiState.update {
            it.copy(
                directorRecommendedCamId = best?.id,
                directorReason = reason,
            )
        }
    }

    // --- Security / RBAC / Event / Audit actions ---
    fun switchRole(newRole: UserRole, enteredPin: String = ""): Boolean {
        val storedHash = _uiState.value.adminPinHash
        if (newRole == UserRole.ADMIN && storedHash.isNotEmpty()) {
            if (SecureCredentialCipher.hashPin(enteredPin) != storedHash) {
                showMessage("Mã PIN quản trị không đúng.")
                return false
            }
        }
        viewModelScope.launch {
            repository.setRole(newRole)
            auditStore.log(newRole.name, "RBAC_SWITCH", "Chuyển vai trò phiên sang ${newRole.label}")
        }
        showMessage("Đã chuyển sang chế độ ${newRole.label}")
        return true
    }

    fun setAdminPin(newPin: String) {
        if (_uiState.value.activeRole != UserRole.ADMIN) {
            showMessage("Cần quyền Admin để đặt mã PIN.")
            return
        }
        viewModelScope.launch {
            repository.setAdminPin(newPin.trim())
            auditStore.log(
                "ADMIN",
                "PIN_UPDATE",
                if (newPin.isBlank()) "Đã tắt khóa PIN Admin" else "Đã cập nhật khóa PIN Admin",
            )
        }
        showMessage(if (newPin.isBlank()) "Đã tắt khóa PIN Admin." else "Đã lưu mã PIN quản trị (SHA-256).")
    }

    fun clearEvents() {
        if (!_uiState.value.activeRole.canEdit) {
            showMessage("Cần quyền Admin để xóa lịch sử sự kiện.")
            return
        }
        viewModelScope.launch {
            eventStore.clearAll()
            auditStore.log(_uiState.value.activeRole.name, "EVENTS_CLEAR", "Đã xóa nhật ký sự kiện cục bộ", AuditSeverity.WARNING)
        }
    }

    fun clearAuditLogs() {
        if (_uiState.value.activeRole != UserRole.ADMIN) {
            showMessage("Cần quyền Admin để xóa Audit Log.")
            return
        }
        viewModelScope.launch {
            auditStore.clearAll()
        }
    }

    fun logExportReport(count: Int) {
        viewModelScope.launch {
            auditStore.log(_uiState.value.activeRole.name, "FORENSIC_EXPORT", "Xuất báo cáo CSV gồm $count sự kiện")
        }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun refreshNetworkStatus() {
        val status = LocalNetworkHelper.inspect(appContext)
        _uiState.update { state ->
            state.copy(
                hasNetwork = status.hasInternet,
                hasLocalLan = status.hasLocalLan,
                topology = NetworkDiagnostics.getLocalNetworkInfo(state.cameras.map { it.host }),
            )
        }
    }
}
