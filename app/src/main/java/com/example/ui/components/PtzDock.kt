package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.camera.CameraDevice
import com.example.database.PtzPresetEntity
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.TelemetryCyan
import kotlinx.coroutines.delay

/**
 * Press-and-hold tactile PTZ button: sends start command on press and stop on release.
 * Enforces a short minimum pulse (180ms) on quick taps so motorized cameras register a nudge.
 */
@Composable
fun PtzHoldSurface(
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    contentDescriptionText: String,
    testTagName: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    pressedColor: Color = TelemetryCyan.copy(alpha = 0.35f),
    border: BorderStroke? = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    minPulseMs: Long = 180L,
    content: @Composable () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }

    Surface(
        shape = shape,
        color = if (pressed) pressedColor else containerColor,
        border = border,
        modifier = modifier
            .testTag(testTagName)
            .semantics {
                contentDescription = contentDescriptionText
                role = Role.Button
            }
            .pointerInput(onPressStart, onPressEnd, minPulseMs) {
                detectTapGestures(
                    onPress = {
                        val startedAt = System.currentTimeMillis()
                        pressed = true
                        onPressStart()
                        try {
                            tryAwaitRelease()
                        } finally {
                            val elapsed = System.currentTimeMillis() - startedAt
                            if (elapsed < minPulseMs) {
                                delay(minPulseMs - elapsed)
                            }
                            pressed = false
                            onPressEnd()
                        }
                    }
                )
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * Compact docked PTZ panel embedded directly inside Live View so operators can pan/tilt/zoom/focus
 * while watching the live camera stream.
 */
@Composable
fun LivePtzDock(
    camera: CameraDevice,
    presets: List<PtzPresetEntity>,
    ptzSpeed: Float,
    ptzFeedback: String?,
    isAutoTracking: Boolean = false,
    trackingStatus: String? = null,
    minPulseMs: Long = 180L,
    onMove: (pan: Float, tilt: Float, zoom: Float) -> Unit,
    onStop: () -> Unit,
    onFocus: (speed: Float) -> Unit,
    onFocusStop: () -> Unit,
    onHome: (saveAsHome: Boolean) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onRefreshOnvif: () -> Unit,
    onRefreshVapix: () -> Unit = {},
    onToggleAutoTracking: (Boolean) -> Unit = {},
    onGotoPreset: (PtzPresetEntity) -> Unit,
    onSavePreset: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    translucent: Boolean = false
) {
    var showSavePreset by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val padSize: Dp = 48.dp

    val bgColor = if (translucent) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_ptz_dock")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Default.ControlCamera,
                        contentDescription = null,
                        tint = TelemetryCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PTZ • ${camera.name}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when {
                            isAutoTracking && !trackingStatus.isNullOrBlank() -> trackingStatus
                            !ptzFeedback.isNullOrBlank() -> ptzFeedback
                            camera.ptzServiceUrl.isBlank() && camera.vapixBaseUrl.isBlank() ->
                                "Chưa có PTZ URL • bấm ONVIF/VAPIX"
                            else -> "Giao thức: ${camera.ptzProtocol.name} • Nhấn giữ để xoay"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                camera.ptzServiceUrl.isBlank() && camera.vapixBaseUrl.isBlank() && ptzFeedback.isNullOrBlank() -> CautionAmber
                                else -> TelemetryCyan
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshOnvif,
                        modifier = Modifier.testTag("live_ptz_refresh_onvif")
                    ) {
                        Icon(
                            Icons.Default.Sync,
                            contentDescription = "Đọc lại ONVIF cho ${camera.name}",
                            tint = if (camera.ptzServiceUrl.isBlank()) CautionAmber else TelemetryCyan
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("live_ptz_close")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng bảng PTZ")
                    }
                }
            }

            // Main control body: D-Pad + Right column (Zoom / Focus / Home / Speed)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Compact 3x3 D-pad
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PtzHoldSurface(
                            onPressStart = { onMove(-0.8f, 0.8f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay lên trái",
                            testTagName = "live_ptz_up_left",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Text("↖", style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
                        }
                        PtzHoldSurface(
                            onPressStart = { onMove(0f, 1f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay lên",
                            testTagName = "live_ptz_up",
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, null, tint = TelemetryCyan)
                        }
                        PtzHoldSurface(
                            onPressStart = { onMove(0.8f, 0.8f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay lên phải",
                            testTagName = "live_ptz_up_right",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Text("↗", style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PtzHoldSurface(
                            onPressStart = { onMove(-1f, 0f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay trái",
                            testTagName = "live_ptz_left",
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = TelemetryCyan)
                        }
                        Surface(
                            onClick = onStop,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .size(padSize)
                                .testTag("live_ptz_stop")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Stop,
                                    contentDescription = "Dừng PTZ",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        PtzHoldSurface(
                            onPressStart = { onMove(1f, 0f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay phải",
                            testTagName = "live_ptz_right",
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TelemetryCyan)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PtzHoldSurface(
                            onPressStart = { onMove(-0.8f, -0.8f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay xuống trái",
                            testTagName = "live_ptz_down_left",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Text("↙", style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
                        }
                        PtzHoldSurface(
                            onPressStart = { onMove(0f, -1f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay xuống",
                            testTagName = "live_ptz_down",
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, null, tint = TelemetryCyan)
                        }
                        PtzHoldSurface(
                            onPressStart = { onMove(0.8f, -0.8f, 0f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Xoay xuống phải",
                            testTagName = "live_ptz_down_right",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier.size(padSize)
                        ) {
                            Text("↘", style = MaterialTheme.typography.titleMedium, color = TelemetryCyan)
                        }
                    }
                }

                // Right column controls
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Zoom +/-
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PtzHoldSurface(
                            onPressStart = { onMove(0f, 0f, 1f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Zoom vào",
                            testTagName = "live_ptz_zoom_in",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            minPulseMs = minPulseMs,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ZoomIn, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Zoom +", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        PtzHoldSurface(
                            onPressStart = { onMove(0f, 0f, -1f) },
                            onPressEnd = onStop,
                            contentDescriptionText = "Zoom ra",
                            testTagName = "live_ptz_zoom_out",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            minPulseMs = minPulseMs,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ZoomOut, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Zoom -", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // Focus -/+ & Home
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PtzHoldSurface(
                            onPressStart = { onFocus(-0.5f) },
                            onPressEnd = onFocusStop,
                            contentDescriptionText = "Lấy nét gần",
                            testTagName = "live_ptz_focus_near",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CenterFocusStrong, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Gần", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        PtzHoldSurface(
                            onPressStart = { onFocus(0.5f) },
                            onPressEnd = onFocusStop,
                            contentDescriptionText = "Lấy nét xa",
                            testTagName = "live_ptz_focus_far",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            minPulseMs = minPulseMs,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CenterFocusStrong, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Xa", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        OutlinedButton(
                            onClick = { onHome(false) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("live_ptz_home")
                        ) {
                            Icon(Icons.Default.Home, contentDescription = "Về Home", modifier = Modifier.size(18.dp))
                        }
                    }

                    // Speed slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Tốc độ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = ptzSpeed,
                            onValueChange = onSpeedChange,
                            valueRange = 0.1f..1f,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${(ptzSpeed * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                }
            }

            // Quick Action & Preset bar (Autotracking + VAPIX + ONVIF + Presets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = isAutoTracking,
                    onClick = { onToggleAutoTracking(!isAutoTracking) },
                    leadingIcon = {
                        Icon(Icons.Default.TrackChanges, null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text(if (isAutoTracking) "Tracking: BẬT" else "Autotracking") },
                    modifier = Modifier.testTag("live_ptz_autotracking_chip")
                )
                FilterChip(
                    selected = camera.ptzProtocol.name == "VAPIX",
                    onClick = onRefreshVapix,
                    label = { Text("VAPIX") },
                    modifier = Modifier.testTag("live_ptz_vapix_chip")
                )
                FilterChip(
                    selected = false,
                    onClick = { showSavePreset = true },
                    leadingIcon = {
                        Icon(Icons.Default.BookmarkAdd, null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Lưu Preset") }
                )
                presets.forEach { preset ->
                    FilterChip(
                        selected = false,
                        onClick = { onGotoPreset(preset) },
                        label = { Text(preset.name) }
                    )
                }
            }
        }
    }

    if (showSavePreset) {
        AlertDialog(
            onDismissRequest = { showSavePreset = false },
            title = { Text("Lưu vị trí Preset") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Tên vị trí (ví dụ: Cổng chính)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSavePreset(presetName.trim().ifBlank { "Preset ${presets.size + 1}" })
                    presetName = ""
                    showSavePreset = false
                }) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { showSavePreset = false }) { Text("Hủy") }
            }
        )
    }
}
