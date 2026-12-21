package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiControlZone
import com.example.ai.AiFrameOutput
import com.example.ai.AiTrackingConfig
import com.example.ai.AiTrackingController
import com.example.ai.TargetCategory
import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.camera.GridMode
import com.example.camera.StreamQuality
import com.example.database.LayoutEntity
import com.example.monitoring.FreezeAndDeadStreamDetector
import com.example.ptz.AutoTrackingConfig
import com.example.ptz.AutoTrackingEngine
import com.example.ptz.TrackingResult
import com.example.rtsp.RtspStreamController
import com.example.security.UrlValidator
import com.example.ui.VmsViewModel
import com.example.ui.components.AiTrackingOverlay
import com.example.ui.components.EmptyCamerasHero
import com.example.ui.components.LivePtzDock
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LiveViewScreen(
    viewModel: VmsViewModel,
    cameras: List<CameraDevice>,
    layouts: List<LayoutEntity>,
    gridMode: GridMode,
    streamQuality: StreamQuality,
    orderedIds: List<Long>,
    rotationPage: Int,
    rotationSeconds: Int,
    isFullscreen: Boolean,
    isCompareMode: Boolean,
    privacyMaskPreview: Boolean,
    lowBandwidth: Boolean,
    preferTcpRtsp: Boolean,
    recordingCameraId: Long?,
    onOpenAddCamera: () -> Unit,
    onNavigateNetwork: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var swapFirstIndex by remember { mutableStateOf<Int?>(null) }
    var showSaveLayoutDialog by remember { mutableStateOf(false) }
    var layoutNameInput by remember { mutableStateOf("") }
    var nowClock by remember { mutableStateOf(currentClockString()) }
    var isLandscape by remember { mutableStateOf(false) }
    var showPtzDock by remember { mutableStateOf(false) }
    var selectedCameraId by remember { mutableStateOf<Long?>(null) }

    val ptzSpeed by viewModel.ptzSpeed.collectAsStateWithLifecycle()
    val ptzFeedback by viewModel.ptzFeedback.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val autoTrackingCameraId by viewModel.autoTrackingCameraId.collectAsStateWithLifecycle()
    val trackingStatus by viewModel.trackingStatusText.collectAsStateWithLifecycle()
    val hostView = LocalView.current

    val trackingConfig = remember(settings) {
        AutoTrackingConfig(
            sensitivity = settings.autoTrackingSensitivity,
            deadzone = settings.autoTrackingDeadzone,
            maxSpeed = settings.autoTrackingMaxSpeed,
            cooldownMs = settings.autoTrackingCooldownMs.toLong(),
            invertPan = settings.autoTrackingInvertPan,
            invertTilt = settings.autoTrackingInvertTilt,
            returnHomeSeconds = settings.autoTrackingReturnHomeSec
        )
    }
    val aiConfig = remember(settings) {
        val m = settings.aiControlZoneMargin.coerceIn(0f, 0.25f)
        AiTrackingConfig(
            enabled = settings.aiEnabled,
            ptzAutoTrackEnabled = settings.aiPtzAutoTrackEnabled,
            ptzPermissionGranted = settings.aiPtzPermissionGranted,
            multiObjectTracking = settings.aiMultiObjectTracking,
            allowedCategories = TargetCategory.fromCsv(settings.aiTargetClassesCsv),
            confidenceThreshold = settings.aiConfidenceThreshold,
            sensitivity = settings.autoTrackingSensitivity,
            analysisFps = settings.aiAnalysisFps,
            inputSize = settings.aiInputSize,
            useNnapi = settings.aiUseNnapi,
            activeModelPath = settings.aiActiveModelPath,
            thermalThrottleEnabled = settings.aiThermalThrottleEnabled,
            deadzone = settings.autoTrackingDeadzone,
            maxSpeed = settings.autoTrackingMaxSpeed,
            cooldownMs = settings.autoTrackingCooldownMs.toLong(),
            invertPan = settings.autoTrackingInvertPan,
            invertTilt = settings.autoTrackingInvertTilt,
            returnHomeSeconds = settings.autoTrackingReturnHomeSec,
            controlZone = AiControlZone(left = m, top = m, right = 1f - m, bottom = 1f - m),
            showOverlay = settings.showTrackingOverlay
        )
    }

    LaunchedEffect(Unit) {
        while (true) {
            nowClock = currentClockString()
            delay(1_000L)
        }
    }

    DisposableEffect(settings.keepScreenOnLive, hostView) {
        val prev = hostView.keepScreenOn
        hostView.keepScreenOn = settings.keepScreenOnLive
        onDispose {
            hostView.keepScreenOn = prev
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val orderedCameras = remember(cameras, orderedIds) {
        val byId = cameras.associateBy { it.id }
        val sorted = orderedIds.mapNotNull { byId[it] }
        val remaining = cameras.filter { it.id !in orderedIds }
        sorted + remaining
    }

    val effectiveSlots = if (isCompareMode) 2 else gridMode.slots
    val effectiveCols = if (isCompareMode) 2 else gridMode.columns
    val startIdx = if (orderedCameras.isEmpty()) 0 else (rotationPage * effectiveSlots) % orderedCameras.size
    val pageCameras = remember(orderedCameras, startIdx, effectiveSlots) {
        if (orderedCameras.isEmpty()) emptyList()
        else orderedCameras.drop(startIdx).take(effectiveSlots)
    }

    val activePtzCamera = remember(selectedCameraId, pageCameras, orderedCameras) {
        pageCameras.firstOrNull { it.id == selectedCameraId }
            ?: orderedCameras.firstOrNull { it.id == selectedCameraId }
            ?: pageCameras.firstOrNull { it.supportsPtz }
            ?: pageCameras.firstOrNull()
    }
    val activePresetsFlow = remember(activePtzCamera?.id) {
        activePtzCamera?.let { viewModel.observePresets(it.id) }
    }
    val activePresets by (activePresetsFlow?.collectAsStateWithLifecycle(initialValue = emptyList())
        ?: remember { mutableStateOf(emptyList()) })

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top live toolbar (compact when fullscreen)
        if (!isFullscreen) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GridMode.entries.forEach { mode ->
                            FilterChip(
                                selected = !isCompareMode && gridMode == mode,
                                onClick = { viewModel.setGridMode(mode) },
                                label = { Text("${mode.label} cam") },
                                modifier = Modifier.testTag("grid_mode_${mode.label}")
                            )
                        }
                        FilterChip(
                            selected = isCompareMode,
                            onClick = { viewModel.toggleCompareMode() },
                            leadingIcon = { Icon(Icons.Default.Compare, null, Modifier.size(16.dp)) },
                            label = { Text("So sánh 2") }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StreamQuality.entries.forEach { q ->
                            FilterChip(
                                selected = streamQuality == q,
                                onClick = { viewModel.setStreamQuality(q) },
                                label = { Text(q.labelVi) }
                            )
                        }
                        FilterChip(
                            selected = rotationSeconds > 0,
                            onClick = {
                                val next = when (rotationSeconds) {
                                    0 -> 10
                                    10 -> 30
                                    else -> 0
                                }
                                viewModel.setRotationSchedule(next)
                            },
                            label = {
                                Text(if (rotationSeconds == 0) "Luân phiên: Tắt" else "Xoay ${rotationSeconds}s")
                            }
                        )
                        IconButton(onClick = { viewModel.applySmartLayout() }) {
                            Icon(Icons.Default.AutoAwesomeMosaic, "Sắp xếp thông minh")
                        }
                        IconButton(onClick = { showSaveLayoutDialog = true }) {
                            Icon(Icons.Default.BookmarkAdd, "Lưu bố cục yêu thích")
                        }
                        IconButton(onClick = { viewModel.togglePrivacyMaskPreview() }) {
                            Icon(
                                Icons.Default.VisibilityOff,
                                "Xem trước vùng riêng tư",
                                tint = if (privacyMaskPreview) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            isLandscape = !isLandscape
                            activity?.requestedOrientation = if (isLandscape) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            }
                        }) {
                            Icon(Icons.Default.ScreenRotation, "Xoay ngang tự động")
                        }
                        FilterChip(
                            selected = settings.aiEnabled,
                            onClick = { viewModel.updateAiEnabled(!settings.aiEnabled) },
                            leadingIcon = { Icon(Icons.Default.TrackChanges, null, Modifier.size(16.dp)) },
                            label = { Text(if (settings.aiEnabled) "AI: BẬT" else "AI Tracking") },
                            modifier = Modifier.testTag("live_ai_tracking_toggle")
                        )
                        if (settings.aiPtzAutoTrackEnabled || autoTrackingCameraId != null) {
                            FilterChip(
                                selected = true,
                                onClick = { viewModel.emergencyStopAllPtz() },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AlertCrimson.copy(alpha = 0.28f),
                                    selectedLabelColor = AlertCrimson
                                ),
                                leadingIcon = { Icon(Icons.Default.StopCircle, null, Modifier.size(16.dp), tint = AlertCrimson) },
                                label = { Text("DỪNG PTZ") },
                                modifier = Modifier.testTag("live_emergency_stop_btn")
                            )
                        }
                        FilterChip(
                            selected = showPtzDock,
                            onClick = {
                                if (!showPtzDock && activePtzCamera != null) {
                                    selectedCameraId = activePtzCamera.id
                                    viewModel.selectPtzCamera(activePtzCamera.id)
                                }
                                showPtzDock = !showPtzDock
                            },
                            leadingIcon = { Icon(Icons.Default.ControlCamera, null, Modifier.size(16.dp)) },
                            label = { Text("PTZ") },
                            modifier = Modifier.testTag("live_ptz_toggle")
                        )
                        IconButton(
                            onClick = { viewModel.setFullscreen(!isFullscreen) },
                            modifier = Modifier.testTag("live_fullscreen_button")
                        ) {
                            Icon(Icons.Default.Fullscreen, "Toàn màn hình")
                        }
                    }

                    if (layouts.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            layouts.forEach { layout ->
                                FilterChip(
                                    selected = false,
                                    onClick = { viewModel.applySavedLayout(layout) },
                                    label = { Text("${layout.name} (${layout.gridSlots})") }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIVE • $nowClock",
                    style = MaterialTheme.typography.labelMedium,
                    color = SignalEmerald
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { viewModel.updateAiEnabled(!settings.aiEnabled) },
                        modifier = Modifier.testTag("live_fullscreen_ai_toggle")
                    ) {
                        Icon(
                            Icons.Default.TrackChanges,
                            contentDescription = "Bật/tắt AI Tracking",
                            tint = if (settings.aiEnabled) SignalEmerald else Color.White
                        )
                    }
                    if (settings.aiPtzAutoTrackEnabled || autoTrackingCameraId != null) {
                        IconButton(
                            onClick = { viewModel.emergencyStopAllPtz() },
                            modifier = Modifier.testTag("live_fullscreen_emergency_stop")
                        ) {
                            Icon(
                                Icons.Default.StopCircle,
                                contentDescription = "Dừng PTZ khẩn cấp",
                                tint = AlertCrimson
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (!showPtzDock && activePtzCamera != null) {
                                selectedCameraId = activePtzCamera.id
                                viewModel.selectPtzCamera(activePtzCamera.id)
                            }
                            showPtzDock = !showPtzDock
                        },
                        modifier = Modifier.testTag("live_fullscreen_ptz_toggle")
                    ) {
                        Icon(
                            Icons.Default.ControlCamera,
                            contentDescription = "Bật/tắt bảng PTZ",
                            tint = if (showPtzDock) TelemetryCyan else Color.White
                        )
                    }
                    IconButton(onClick = { viewModel.setFullscreen(false) }) {
                        Icon(Icons.Default.FullscreenExit, "Thoát toàn màn hình", tint = Color.White)
                    }
                }
            }
        }

        if (swapFirstIndex != null) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Chọn camera thứ 2 để hoán đổi vị trí với ô #${swapFirstIndex!! + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = { swapFirstIndex = null }) {
                        Text("Hủy")
                    }
                }
            }
        }

        if (cameras.isEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp)
            ) {
                item {
                    EmptyCamerasHero(
                        onAddCamera = onOpenAddCamera,
                        onScanLan = onNavigateNetwork
                    )
                }
            }
        } else {
            // Live Camera Grid + Docked PTZ Panel
            val rows = (0 until effectiveSlots).chunked(effectiveCols)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(rows.size) { rowIndex ->
                            val rowSlots = rows[rowIndex]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowSlots.forEach { slotIndex ->
                                    val cam = pageCameras.getOrNull(slotIndex)
                                    val globalIdx = startIdx + slotIndex
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(if (effectiveCols == 1) 16f / 10f else 16f / 11f)
                                    ) {
                                        if (cam != null) {
                                            LiveCameraTile(
                                                camera = cam,
                                                slotIndex = slotIndex,
                                                clockText = nowClock,
                                                streamQuality = streamQuality,
                                                lowBandwidth = lowBandwidth,
                                                preferTcpRtsp = preferTcpRtsp,
                                                privacyMaskPreview = privacyMaskPreview,
                                                showTelemetryHud = settings.showTelemetryHud,
                                                autoReconnectOnError = settings.autoReconnectOnError,
                                                isAutoTracking = settings.autoTrackingEnabled && autoTrackingCameraId == cam.id,
                                                showTrackingOverlay = settings.showTrackingOverlay,
                                                trackingConfig = trackingConfig,
                                                aiConfig = aiConfig,
                                                isSelected = activePtzCamera?.id == cam.id && showPtzDock,
                                                isSwapSelected = swapFirstIndex == globalIdx,
                                                isRecording = recordingCameraId == cam.id,
                                                viewModel = viewModel,
                                                onSelect = {
                                                    selectedCameraId = cam.id
                                                    viewModel.selectPtzCamera(cam.id)
                                                },
                                                onRequestSwap = {
                                                    val first = swapFirstIndex
                                                    if (first == null) {
                                                        swapFirstIndex = globalIdx
                                                    } else {
                                                        viewModel.swapCameraSlots(first, globalIdx)
                                                        swapFirstIndex = null
                                                    }
                                                },
                                                onMaximize = {
                                                    selectedCameraId = cam.id
                                                    viewModel.selectPtzCamera(cam.id)
                                                    viewModel.setGridMode(GridMode.SINGLE)
                                                    viewModel.swapCameraSlots(0, globalIdx)
                                                }
                                            )
                                        } else {
                                            EmptySlotTile(slotNumber = slotIndex + 1, onClick = onOpenAddCamera)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showPtzDock && !isFullscreen && activePtzCamera != null) {
                        LivePtzDock(
                            camera = activePtzCamera,
                            presets = activePresets,
                            ptzSpeed = ptzSpeed,
                            ptzFeedback = ptzFeedback,
                            isAutoTracking = settings.autoTrackingEnabled && autoTrackingCameraId == activePtzCamera.id,
                            trackingStatus = trackingStatus,
                            minPulseMs = settings.ptzPulseMs.toLong(),
                            onMove = { p, t, z -> viewModel.ptzMove(p, t, z, activePtzCamera.id) },
                            onStop = { viewModel.ptzStop(activePtzCamera.id) },
                            onFocus = { spd -> viewModel.ptzFocus(spd, activePtzCamera.id) },
                            onFocusStop = { viewModel.ptzFocusStop(activePtzCamera.id) },
                            onHome = { save -> viewModel.ptzHome(saveAsHome = save, cameraId = activePtzCamera.id) },
                            onSpeedChange = { viewModel.setPtzSpeed(it) },
                            onRefreshOnvif = { viewModel.refreshCameraOnvif(activePtzCamera.id) },
                            onRefreshVapix = { viewModel.refreshCameraVapix(activePtzCamera.id) },
                            onToggleAutoTracking = { enable ->
                                if (enable && !settings.autoTrackingEnabled) {
                                    viewModel.updateAutoTrackingEnabled(true)
                                }
                                viewModel.setAutoTrackingForCamera(activePtzCamera.id, enable)
                            },
                            onGotoPreset = { viewModel.ptzGotoPreset(it, activePtzCamera.id) },
                            onSavePreset = { viewModel.ptzSavePreset(it, activePtzCamera.id) },
                            onClose = { showPtzDock = false }
                        )
                    }
                }

                if (showPtzDock && isFullscreen && activePtzCamera != null) {
                    LivePtzDock(
                        camera = activePtzCamera,
                        presets = activePresets,
                        ptzSpeed = ptzSpeed,
                        ptzFeedback = ptzFeedback,
                        isAutoTracking = settings.autoTrackingEnabled && autoTrackingCameraId == activePtzCamera.id,
                        trackingStatus = trackingStatus,
                        minPulseMs = settings.ptzPulseMs.toLong(),
                        onMove = { p, t, z -> viewModel.ptzMove(p, t, z, activePtzCamera.id) },
                        onStop = { viewModel.ptzStop(activePtzCamera.id) },
                        onFocus = { spd -> viewModel.ptzFocus(spd, activePtzCamera.id) },
                        onFocusStop = { viewModel.ptzFocusStop(activePtzCamera.id) },
                        onHome = { save -> viewModel.ptzHome(saveAsHome = save, cameraId = activePtzCamera.id) },
                        onSpeedChange = { viewModel.setPtzSpeed(it) },
                        onRefreshOnvif = { viewModel.refreshCameraOnvif(activePtzCamera.id) },
                        onRefreshVapix = { viewModel.refreshCameraVapix(activePtzCamera.id) },
                        onToggleAutoTracking = { enable ->
                            if (enable && !settings.autoTrackingEnabled) {
                                viewModel.updateAutoTrackingEnabled(true)
                            }
                            viewModel.setAutoTrackingForCamera(activePtzCamera.id, enable)
                        },
                        onGotoPreset = { viewModel.ptzGotoPreset(it, activePtzCamera.id) },
                        onSavePreset = { viewModel.ptzSavePreset(it, activePtzCamera.id) },
                        onClose = { showPtzDock = false },
                        translucent = true,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }

    if (showSaveLayoutDialog) {
        AlertDialog(
            onDismissRequest = { showSaveLayoutDialog = false },
            title = { Text("Lưu bố cục màn hình") },
            text = {
                OutlinedTextField(
                    value = layoutNameInput,
                    onValueChange = { layoutNameInput = it },
                    label = { Text("Tên bố cục yêu thích") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveCurrentLayout(layoutNameInput)
                    layoutNameInput = ""
                    showSaveLayoutDialog = false
                }) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showSaveLayoutDialog = false }) {
                    Text("Hủy")
                }
            }
        )
    }
}

@Composable
private fun LiveCameraTile(
    camera: CameraDevice,
    slotIndex: Int,
    clockText: String,
    streamQuality: StreamQuality,
    lowBandwidth: Boolean,
    preferTcpRtsp: Boolean,
    privacyMaskPreview: Boolean,
    showTelemetryHud: Boolean,
    autoReconnectOnError: Boolean,
    isAutoTracking: Boolean,
    showTrackingOverlay: Boolean,
    trackingConfig: AutoTrackingConfig,
    aiConfig: AiTrackingConfig,
    isSelected: Boolean,
    isSwapSelected: Boolean,
    isRecording: Boolean,
    viewModel: VmsViewModel,
    onSelect: () -> Unit,
    onRequestSwap: () -> Unit,
    onMaximize: () -> Unit
) {
    val context = LocalContext.current
    val controller = remember(camera.id, preferTcpRtsp) {
        RtspStreamController(context, forceTcp = preferTcpRtsp)
    }
    val telemetry by controller.telemetry.collectAsStateWithLifecycle()
    val detector = remember(camera.id) { FreezeAndDeadStreamDetector() }
    val tracker = remember(camera.id) { AutoTrackingEngine() }
    val aiController = remember(camera.id) { AiTrackingController(context) }
    var lastTracking by remember(camera.id) { mutableStateOf(TrackingResult()) }
    var lastAiOutput by remember(camera.id) { mutableStateOf(AiFrameOutput()) }
    var textureViewRef by remember(camera.id) { mutableStateOf<TextureView?>(null) }
    var anomalyLabel by remember(camera.id) { mutableStateOf<String?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var lastAuthUrl by remember(camera.id) { mutableStateOf("") }
    var reconnectTick by remember(camera.id) { mutableStateOf(0) }

    val effectiveUrl = remember(camera.mainStreamUrl, camera.subStreamUrl, streamQuality, lowBandwidth) {
        camera.effectiveStreamUrl(streamQuality, lowBandwidth)
    }

    LaunchedEffect(camera.id, effectiveUrl) {
        val decrypted = viewModel.getDecryptedCamera(camera.id)
        val authUrl = if (decrypted != null) {
            UrlValidator.buildAuthenticatedRtspUrl(effectiveUrl, decrypted.username, decrypted.passwordPlain)
        } else {
            effectiveUrl
        }
        lastAuthUrl = authUrl
        controller.startStream(authUrl)
    }

    val latestAiConfig by rememberUpdatedState(aiConfig)
    LaunchedEffect(controller, camera.id, aiConfig.enabled) {
        val camSupportsPtz = camera.supportsPtz || camera.ptzServiceUrl.isNotBlank() || camera.vapixBaseUrl.isNotBlank()
        if (!aiConfig.enabled) {
            aiController.resetTracking()
            lastAiOutput = AiFrameOutput()
            return@LaunchedEffect
        }
        while (true) {
            val iterStart = android.os.SystemClock.elapsedRealtime()
            val cfg = latestAiConfig
            val targetIntervalMs = (1000L / cfg.analysisFps.coerceIn(1, 15)).coerceAtLeast(65L)
            val t = controller.telemetry.value
            val tv = textureViewRef?.takeIf { it.isAvailable && it.width > 0 && it.height > 0 }
            if (t.isPlaying && tv != null) {
                // Preserve real view aspect ratio & allow full 640px edge for distant targets
                val maxEdge = if (cfg.activeModelPath.isNotBlank()) cfg.inputSize.coerceIn(320, 640) else 224
                val vw = tv.width.toFloat()
                val vh = tv.height.toFloat()
                val scale = maxEdge / maxOf(vw, vh)
                val sampleW = (vw * scale).toInt().coerceIn(64, maxEdge)
                val sampleH = (vh * scale).toInt().coerceIn(64, maxEdge)
                val bmp = tv.getBitmap(sampleW, sampleH)
                if (bmp != null) {
                    val out = aiController.processFrame(
                        bitmap = bmp,
                        config = cfg,
                        cameraSupportsPtz = camSupportsPtz,
                        cameraName = camera.name,
                        onSuperAiFusion = { fusion ->
                            viewModel.reportSuperAiFusion(camera.id, camera.name, fusion)
                        }
                    )
                    bmp.recycle()
                    if (out != null) {
                        lastAiOutput = out
                        viewModel.reportAiStats(out.stats)
                        if (out.steering.shouldMove) {
                            viewModel.sendAutoTrackingPulse(camera.id, out.steering.pan, out.steering.tilt)
                        } else if (out.steering.shouldReturnHome && camSupportsPtz && cfg.ptzPermissionGranted) {
                            viewModel.ptzHome(saveAsHome = false, cameraId = camera.id)
                        }
                        if (out.newlyConfirmedTracks.isNotEmpty()) {
                            viewModel.recordAiConfirmedDetections(
                                cameraId = camera.id,
                                cameraName = camera.name,
                                tracks = out.newlyConfirmedTracks,
                                ptzTriggered = out.steering.shouldMove
                            )
                        }
                    }
                }
            }
            val elapsed = android.os.SystemClock.elapsedRealtime() - iterStart
            delay((targetIntervalMs - elapsed).coerceAtLeast(16L))
        }
    }

    LaunchedEffect(controller, camera.id, isAutoTracking, autoReconnectOnError, trackingConfig, aiConfig.enabled) {
        var tick = 0
        while (true) {
            controller.pollMetrics()
            tick++
            val t = controller.telemetry.value

            if (!aiConfig.enabled && t.isPlaying && isAutoTracking) {
                val trackBmp = textureViewRef?.takeIf { it.isAvailable }?.getBitmap(64, 36)
                if (trackBmp != null) {
                    val res = tracker.analyzeFrame(trackBmp, trackingConfig)
                    trackBmp.recycle()
                    lastTracking = res
                    if (res.shouldMove) {
                        viewModel.sendAutoTrackingPulse(camera.id, res.targetPan, res.targetTilt)
                    } else if (res.shouldReturnHome) {
                        viewModel.ptzHome(saveAsHome = false, cameraId = camera.id)
                    }
                }
            } else if (!isAutoTracking || aiConfig.enabled) {
                tracker.reset()
                if (lastTracking.hasMotion) lastTracking = TrackingResult()
            }

            if (t.errorMessage.isNotBlank() && autoReconnectOnError && lastAuthUrl.isNotBlank()) {
                reconnectTick++
                if (reconnectTick >= 8) {
                    reconnectTick = 0
                    controller.startStream(lastAuthUrl)
                }
            } else {
                reconnectTick = 0
            }

            if (tick % 3 == 0) {
                viewModel.reportLiveStreamTelemetry(
                    cameraId = camera.id,
                    cameraName = camera.name,
                    isPlaying = t.isPlaying,
                    fps = t.fps,
                    bitrateKbps = t.bitrateKbps,
                    resolution = t.resolution,
                    error = t.errorMessage
                )
                if (t.isPlaying) {
                    val bmp = textureViewRef?.takeIf { it.isAvailable }?.getBitmap(64, 36)
                    val health = detector.analyzeFrame(bmp, t.lastFrameTimestampMs)
                    bmp?.recycle()
                    anomalyLabel = when {
                        health.isDead -> "Luồng đứng"
                        health.isFrozen -> "Đóng băng"
                        else -> null
                    }
                    if (health.isDead) {
                        viewModel.reportStreamAnomaly(camera.id, camera.name, "DEAD_STREAM", "Không có khung hình mới > 8s")
                    } else if (health.isFrozen) {
                        viewModel.reportStreamAnomaly(camera.id, camera.name, "FREEZE_FRAME", "Khung hình không thay đổi liên tục")
                    }
                }
            }
            delay(1_000L)
        }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.release()
            detector.reset()
            tracker.reset()
            aiController.close()
        }
    }

    val borderColor = when {
        isSwapSelected || isSelected -> TelemetryCyan
        isRecording -> AlertCrimson
        telemetry.isPlaying -> SignalEmerald.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .border(
                BorderStroke(if (isSwapSelected || isSelected || isRecording) 2.dp else 1.dp, borderColor),
                RoundedCornerShape(12.dp)
            )
            .pointerInput(camera.id) {
                detectTapGestures(
                    onTap = { onSelect() },
                    onDoubleTap = {
                        zoomScale = if (zoomScale > 1.2f) 1f else 2.2f
                        if (zoomScale == 1f) {
                            panX = 0f
                            panY = 0f
                        }
                    }
                )
            }
            .pointerInput(zoomScale) {
                if (zoomScale > 1f) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        zoomScale = (zoomScale * zoom).coerceIn(1f, 4f)
                        panX += pan.x
                        panY += pan.y
                    }
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    controller.player.setVideoTextureView(this)
                    textureViewRef = this
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panX
                    translationY = panY
                }
        )

        // AI ByteTrack / YOLO ONNX overlay when AI Tracking is active
        if (aiConfig.enabled && showTrackingOverlay && telemetry.isPlaying) {
            AiTrackingOverlay(
                tracks = lastAiOutput.tracks,
                controlZone = aiConfig.controlZone,
                deadzone = aiConfig.deadzone,
                steering = lastAiOutput.steering,
                showControlZone = aiConfig.ptzAutoTrackEnabled || isAutoTracking,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isAutoTracking && showTrackingOverlay && telemetry.isPlaying) {
            // Legacy motion centroid & deadzone overlay when using quick PTZ Autotracking
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dzW = size.width * trackingConfig.deadzone
                val dzH = size.height * trackingConfig.deadzone
                drawRect(
                    color = TelemetryCyan.copy(alpha = 0.45f),
                    topLeft = Offset((size.width - dzW) / 2f, (size.height - dzH) / 2f),
                    size = Size(dzW, dzH),
                    style = Stroke(width = 1.5f)
                )
                if (lastTracking.hasMotion) {
                    val cx = ((lastTracking.centroidX + 1f) / 2f) * size.width
                    val cy = ((1f - lastTracking.centroidY) / 2f) * size.height
                    drawCircle(
                        color = SignalEmerald,
                        radius = 12f,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5f)
                    )
                    drawLine(
                        color = SignalEmerald.copy(alpha = 0.85f),
                        start = Offset(cx - 18f, cy),
                        end = Offset(cx + 18f, cy),
                        strokeWidth = 2f
                    )
                    drawLine(
                        color = SignalEmerald.copy(alpha = 0.85f),
                        start = Offset(cx, cy - 18f),
                        end = Offset(cx, cy + 18f),
                        strokeWidth = 2f
                    )
                }
            }
        }

        // Privacy mask preview overlay (only when camera supports or preview toggled)
        if (privacyMaskPreview) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.32f)
                    .height(42.dp)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                    .border(1.dp, CautionAmber.copy(alpha = 0.8f), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (camera.supportsPrivacyMask) "MASK ONVIF" else "VÙNG RIÊNG TƯ",
                    style = MaterialTheme.typography.labelSmall,
                    color = CautionAmber
                )
            }
        }

        // Loading / error overlay (never fakes video)
        if (!telemetry.isPlaying) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (telemetry.isBuffering && telemetry.errorMessage.isBlank()) {
                    CircularProgressIndicator(
                        color = TelemetryCyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Đang kết nối RTSP...",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                } else {
                    Text(
                        text = if (telemetry.errorMessage.isNotBlank()) telemetry.errorMessage
                        else "Chờ luồng ${camera.host}:${camera.rtspPort}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (camera.status == CameraStatus.OFFLINE) AlertCrimson else Color.White.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Top HUD bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.52f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isRecording -> AlertCrimson
                                telemetry.isPlaying -> SignalEmerald
                                telemetry.isBuffering -> CautionAmber
                                else -> AlertCrimson
                            }
                        )
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = camera.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = anomalyLabel ?: clockText,
                style = MaterialTheme.typography.labelSmall,
                color = if (anomalyLabel != null) CautionAmber else Color.White.copy(alpha = 0.8f)
            )
        }

        // Bottom telemetry + compact controls (48dp touch area on actions)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.56f))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (showTelemetryHud) {
                Text(
                    text = buildString {
                        if (telemetry.resolution.isNotBlank()) append(telemetry.resolution) else append(streamQuality.name)
                        if (telemetry.fps > 0f) append(" • ${"%.0f".format(telemetry.fps)}fps")
                        if (telemetry.bitrateKbps > 0) append(" • ${telemetry.bitrateKbps} kbps")
                        if (aiConfig.enabled) {
                            append(" • AI ${lastAiOutput.stats.activeTracks}")
                            if (lastAiOutput.stats.aiFps > 0f) append(" ${"%.1f".format(lastAiOutput.stats.aiFps)}f")
                        } else if (isAutoTracking) {
                            append(" • TRACK")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (aiConfig.enabled || isAutoTracking) SignalEmerald else Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 2.dp)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val bmp = textureViewRef?.takeIf { it.isAvailable }?.bitmap
                        viewModel.captureSnapshot(camera, bmp)
                    }
                ) {
                    Icon(
                        Icons.Default.CameraAlt,
                        contentDescription = "Chụp ảnh ${camera.name}",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = {
                        viewModel.toggleRecording(camera) { textureViewRef }
                    }
                ) {
                    Icon(
                        if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                        contentDescription = if (isRecording) "Dừng ghi" else "Ghi hình",
                        tint = if (isRecording) AlertCrimson else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onRequestSwap) {
                    Icon(
                        Icons.Default.SwapHoriz,
                        contentDescription = "Hoán đổi vị trí ô ${slotIndex + 1}",
                        tint = if (isSwapSelected) TelemetryCyan else Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (zoomScale == 1f) {
                    IconButton(onClick = onMaximize) {
                        Icon(
                            Icons.Default.Fullscreen,
                            contentDescription = "Phóng to camera",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySlotTile(
    slotNumber: Int,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(8.dp)
        ) {
            Text(
                text = "Ô #$slotNumber",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Chạm để thêm camera",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun currentClockString(): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
