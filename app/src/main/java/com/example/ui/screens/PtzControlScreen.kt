package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.camera.CameraDevice
import com.example.device.CapabilityReportCodec
import com.example.device.CapabilityStatus
import com.example.ptz.PtzStatusReport
import com.example.ui.VmsViewModel
import com.example.ui.components.PtzHoldSurface
import com.example.ui.components.SectionHeader
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan

@Composable
fun PtzControlScreen(
    viewModel: VmsViewModel,
    cameras: List<CameraDevice>,
    selectedCameraId: Long?,
    ptzSpeed: Float,
    ptzStatus: PtzStatusReport,
    ptzFeedback: String?,
    isPatrolling: Boolean
) {
    val selected = cameras.firstOrNull { it.id == selectedCameraId } ?: cameras.firstOrNull()
    val presetsFlow = remember(selected?.id) {
        selected?.let { viewModel.observePresets(it.id) }
    }
    val presets by (presetsFlow?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    val settingsState by viewModel.settings.collectAsState()
    val autoTrackingCamId by viewModel.autoTrackingCameraId.collectAsState()
    val minPulseMs = settingsState.ptzPulseMs.toLong()
    var showAddPreset by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val ptzCapabilityStatus = remember(selected?.capabilitiesJson, selected?.modelProfileId) {
        selected?.capabilitiesJson
            ?.let { CapabilityReportCodec.decodeSummary(it)["ptz"]?.status }
            ?: CapabilityStatus.UNKNOWN
    }
    val ptzExplicitlyBlocked = ptzCapabilityStatus == CapabilityStatus.UNSUPPORTED ||
        ptzCapabilityStatus == CapabilityStatus.REQUIRES_OFFICIAL_SDK

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Điều khiển PTZ nâng cao",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Hỗ trợ song song ONVIF PTZ (SOAP 1.2/1.1) & Axis VAPIX (/axis-cgi/com/ptz.cgi) + Autotracking",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (cameras.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Chưa có camera nào trong hệ thống. Hãy thêm camera hỗ trợ ONVIF PTZ trong mục Thiết bị.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
            return@LazyColumn
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                cameras.forEach { cam ->
                    FilterChip(
                        selected = cam.id == selected?.id,
                        onClick = { viewModel.selectPtzCamera(cam.id) },
                        label = { Text(cam.name) }
                    )
                }
            }
        }

        if (selected != null) {
            item {
                val isTracking = settingsState.autoTrackingEnabled && autoTrackingCamId == selected.id
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isTracking,
                        onClick = {
                            if (!isTracking && !settingsState.autoTrackingEnabled) {
                                viewModel.updateAutoTrackingEnabled(true)
                            }
                            viewModel.setAutoTrackingForCamera(selected.id, !isTracking)
                        },
                        label = { Text(if (isTracking) "Autotracking: BẬT" else "Bật Autotracking") }
                    )
                    FilledTonalButton(onClick = { viewModel.refreshCameraOnvif(selected.id) }) {
                        Text("Đọc ONVIF")
                    }
                    FilledTonalButton(onClick = { viewModel.refreshCameraVapix(selected.id) }) {
                        Text("Thử VAPIX")
                    }
                }
            }
        }

        if (selected != null && ptzExplicitlyBlocked) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (ptzCapabilityStatus == CapabilityStatus.REQUIRES_OFFICIAL_SDK) {
                            "Thiết bị \"${selected.name}\" yêu cầu SDK chính hãng để điều khiển PTZ. Ứng dụng không hiển thị nút điều khiển không khả dụng."
                        } else {
                            "Model \"${selected.model.ifBlank { selected.name }}\" là camera cố định (PTZ: UNSUPPORTED). Hãy chọn camera có hỗ trợ PTZ hoặc chạy lại tự nhận diện V4."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CautionAmber,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            return@LazyColumn
        }

        if (selected != null && selected.ptzServiceUrl.isBlank() && selected.vapixBaseUrl.isBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Camera \"${selected.name}\" chưa có URL PTZ (ONVIF/VAPIX). Bấm \"Đọc ONVIF\" hoặc \"Thử VAPIX\" ở trên để tự nhận diện.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CautionAmber,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        // PTZ Status bar
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Trạng thái: ${ptzStatus.moveStatus}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Pan: ${ptzStatus.pan?.let { "%.2f".format(it) } ?: "—"} • Tilt: ${ptzStatus.tilt?.let { "%.2f".format(it) } ?: "—"} • Zoom: ${ptzStatus.zoom?.let { "%.2f".format(it) } ?: "—"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!ptzFeedback.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = ptzFeedback,
                                style = MaterialTheme.typography.bodySmall,
                                color = TelemetryCyan
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.ptzRefreshStatus() }) {
                        Icon(Icons.Default.Refresh, "Cập nhật trạng thái PTZ")
                    }
                }
            }
        }

        // Tactile D-Pad
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PtzPadButton("↖", "Xoay lên trái", "ptz_up_left", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(-0.8f, 0.8f, 0f, selected?.id) }
                        PtzIconButton(Icons.Default.KeyboardArrowUp, "Xoay lên", "ptz_up", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(0f, 1f, 0f, selected?.id) }
                        PtzPadButton("↗", "Xoay lên phải", "ptz_up_right", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(0.8f, 0.8f, 0f, selected?.id) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PtzIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Xoay trái", "ptz_left", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(-1f, 0f, 0f, selected?.id) }
                        Surface(
                            onClick = { viewModel.ptzStop(selected?.id) },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.size(64.dp).testTag("ptz_stop")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Stop, "Dừng PTZ", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        PtzIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Xoay phải", "ptz_right", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(1f, 0f, 0f, selected?.id) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PtzPadButton("↙", "Xoay xuống trái", "ptz_down_left", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(-0.8f, -0.8f, 0f, selected?.id) }
                        PtzIconButton(Icons.Default.KeyboardArrowDown, "Xoay xuống", "ptz_down", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(0f, -1f, 0f, selected?.id) }
                        PtzPadButton("↘", "Xoay xuống phải", "ptz_down_right", minPulseMs = minPulseMs, onStop = { viewModel.ptzStop(selected?.id) }) { viewModel.ptzMove(0.8f, -0.8f, 0f, selected?.id) }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PtzHoldSurface(
                            onPressStart = { viewModel.ptzMove(0f, 0f, 1f, selected?.id) },
                            onPressEnd = { viewModel.ptzStop(selected?.id) },
                            contentDescriptionText = "Zoom vào",
                            testTagName = "ptz_zoom_in",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ZoomIn, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Zoom +", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        PtzHoldSurface(
                            onPressStart = { viewModel.ptzMove(0f, 0f, -1f, selected?.id) },
                            onPressEnd = { viewModel.ptzStop(selected?.id) },
                            contentDescriptionText = "Zoom ra",
                            testTagName = "ptz_zoom_out",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ZoomOut, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Zoom -", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PtzHoldSurface(
                            onPressStart = { viewModel.ptzFocus(-0.5f, selected?.id) },
                            onPressEnd = { viewModel.ptzFocusStop(selected?.id) },
                            contentDescriptionText = "Lấy nét gần",
                            testTagName = "ptz_focus_near",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CenterFocusStrong, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Nét gần", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        PtzHoldSurface(
                            onPressStart = { viewModel.ptzFocus(0.5f, selected?.id) },
                            onPressEnd = { viewModel.ptzFocusStop(selected?.id) },
                            contentDescriptionText = "Lấy nét xa",
                            testTagName = "ptz_focus_far",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CenterFocusStrong, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Nét xa", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.ptzHome(saveAsHome = false) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.Home, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Về Home")
                        }
                        OutlinedButton(
                            onClick = { viewModel.ptzHome(saveAsHome = true) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Đặt Home")
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Tốc độ PTZ", style = MaterialTheme.typography.bodySmall)
                            Text("${(ptzSpeed * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = TelemetryCyan)
                        }
                        Slider(
                            value = ptzSpeed,
                            onValueChange = { viewModel.setPtzSpeed(it) },
                            valueRange = 0.1f..1f
                        )
                    }
                }
            }
        }

        // Presets & Patrol / Tour
        item {
            SectionHeader(
                title = "Preset & Patrol / Tour",
                subtitle = "${presets.size} vị trí đã lưu",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { showAddPreset = true }) {
                            Icon(Icons.Default.BookmarkAdd, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Lưu")
                        }
                        FilledTonalButton(
                            onClick = {
                                if (isPatrolling) viewModel.stopPatrol()
                                else viewModel.startPatrol(presets, intervalSeconds = 6)
                            }
                        ) {
                            Icon(
                                if (isPatrolling) Icons.Default.Stop else Icons.Default.PlayArrow,
                                null,
                                Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPatrolling) "Dừng Tour" else "Chạy Tour")
                        }
                    }
                }
            )
        }

        if (presets.isEmpty()) {
            item {
                Text(
                    text = "Chưa có Preset nào. Xoay camera tới góc mong muốn rồi bấm \"Lưu\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(presets, key = { it.id }) { preset ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.name, style = MaterialTheme.typography.titleSmall)
                            Text("Token: ${preset.token}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalButton(onClick = { viewModel.ptzGotoPreset(preset) }) {
                            Text("Gọi lại")
                        }
                        IconButton(onClick = { viewModel.ptzDeletePreset(preset) }) {
                            Icon(Icons.Default.Delete, "Xóa preset", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item {
            if (isPatrolling) {
                Text(
                    text = "Đang chạy tuần tra (Patrol/Tour) tự động mỗi 6 giây qua các Preset.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalEmerald
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showAddPreset) {
        AlertDialog(
            onDismissRequest = { showAddPreset = false },
            title = { Text("Lưu vị trí Preset") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Tên vị trí (ví dụ: Cổng trước)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.ptzSavePreset(presetName.trim().ifBlank { "Preset ${presets.size + 1}" })
                    presetName = ""
                    showAddPreset = false
                }) { Text("Lưu") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showAddPreset = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun PtzPadButton(
    label: String,
    desc: String,
    tag: String,
    minPulseMs: Long = 180L,
    onStop: () -> Unit,
    onStart: () -> Unit
) {
    PtzHoldSurface(
        onPressStart = onStart,
        onPressEnd = onStop,
        contentDescriptionText = desc,
        testTagName = tag,
        shape = RoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        minPulseMs = minPulseMs,
        modifier = Modifier.size(64.dp)
    ) {
        Text(label, style = MaterialTheme.typography.headlineSmall, color = TelemetryCyan)
    }
}

@Composable
private fun PtzIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tag: String,
    minPulseMs: Long = 180L,
    onStop: () -> Unit,
    onStart: () -> Unit
) {
    PtzHoldSurface(
        onPressStart = onStart,
        onPressEnd = onStop,
        contentDescriptionText = desc,
        testTagName = tag,
        shape = RoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        minPulseMs = minPulseMs,
        modifier = Modifier.size(64.dp)
    ) {
        Icon(icon, null, tint = TelemetryCyan, modifier = Modifier.size(30.dp))
    }
}
