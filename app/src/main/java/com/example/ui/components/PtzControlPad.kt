package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SouthEast
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PtzPreset
import com.example.ui.theme.BorderActive
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CarbonCardElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TacticalCyanDim
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun PtzControlPad(
    ptzEnabled: Boolean,
    canOperatePtz: Boolean,
    autoReturnHomeSec: Int,
    isPatrolRunning: Boolean,
    statusText: String,
    statusSuccess: Boolean?,
    presets: List<PtzPreset>,
    onMove: (pan: Float, tilt: Float, zoom: Float) -> Unit,
    onStop: () -> Unit,
    onHome: () -> Unit,
    onSetAutoReturn: (Int) -> Unit,
    onTogglePatrol: () -> Unit,
    onRefreshPresets: () -> Unit,
    onGotoPreset: (PtzPreset) -> Unit,
    onSavePreset: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var speed by remember { mutableFloatStateOf(0.55f) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!ptzEnabled) {
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.ptz_disabled_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(14.dp),
                )
            }
            return
        }

        if (!canOperatePtz) {
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Chế độ Viewer đang khóa thao tác PTZ. Đổi sang Operator/Admin trong tab Hệ thống.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(14.dp),
                )
            }
            return
        }

        // Live PTZ status indicator pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ptz_title),
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            if (statusText.isNotBlank()) {
                val color = when (statusSuccess) {
                    true -> LiveEmerald
                    false -> RecCrimson
                    null -> TextSecondary
                }
                Surface(
                    color = CarbonCardElevated,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Tactile 8-way PTZ Pad + Zoom controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HoldPtzButton(
                icon = Icons.Default.Remove,
                contentDesc = stringResource(R.string.ptz_zoom_out),
                onPress = { onMove(0f, 0f, -speed) },
                onRelease = onStop,
                sizeDp = 50,
                testTag = "ptz_zoom_out",
            )

            Surface(
                color = CarbonCard,
                shape = CircleShape,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.size(188.dp),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        HoldPtzButton(
                            icon = Icons.Default.NorthWest,
                            contentDesc = "Up Left",
                            onPress = { onMove(-speed, speed, 0f) },
                            onRelease = onStop,
                            sizeDp = 48,
                            subtle = true,
                            testTag = "ptz_up_left",
                        )
                        HoldPtzButton(
                            icon = Icons.Default.KeyboardArrowUp,
                            contentDesc = "Up",
                            onPress = { onMove(0f, speed, 0f) },
                            onRelease = onStop,
                            sizeDp = 50,
                            testTag = "ptz_up",
                        )
                        HoldPtzButton(
                            icon = Icons.Default.NorthEast,
                            contentDesc = "Up Right",
                            onPress = { onMove(speed, speed, 0f) },
                            onRelease = onStop,
                            sizeDp = 48,
                            subtle = true,
                            testTag = "ptz_up_right",
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HoldPtzButton(
                            icon = Icons.Default.KeyboardArrowLeft,
                            contentDesc = "Left",
                            onPress = { onMove(-speed, 0f, 0f) },
                            onRelease = onStop,
                            sizeDp = 50,
                            testTag = "ptz_left",
                        )
                        Surface(
                            color = TacticalCyanDim,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, BorderActive),
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onHome)
                                .testTag("ptz_home"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Home,
                                    contentDescription = stringResource(R.string.ptz_home),
                                    tint = TacticalCyan,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        HoldPtzButton(
                            icon = Icons.Default.KeyboardArrowRight,
                            contentDesc = "Right",
                            onPress = { onMove(speed, 0f, 0f) },
                            onRelease = onStop,
                            sizeDp = 50,
                            testTag = "ptz_right",
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        HoldPtzButton(
                            icon = Icons.Default.SouthWest,
                            contentDesc = "Down Left",
                            onPress = { onMove(-speed, -speed, 0f) },
                            onRelease = onStop,
                            sizeDp = 48,
                            subtle = true,
                            testTag = "ptz_down_left",
                        )
                        HoldPtzButton(
                            icon = Icons.Default.KeyboardArrowDown,
                            contentDesc = "Down",
                            onPress = { onMove(0f, -speed, 0f) },
                            onRelease = onStop,
                            sizeDp = 50,
                            testTag = "ptz_down",
                        )
                        HoldPtzButton(
                            icon = Icons.Default.SouthEast,
                            contentDesc = "Down Right",
                            onPress = { onMove(speed, -speed, 0f) },
                            onRelease = onStop,
                            sizeDp = 48,
                            subtle = true,
                            testTag = "ptz_down_right",
                        )
                    }
                }
            }

            HoldPtzButton(
                icon = Icons.Default.Add,
                contentDesc = stringResource(R.string.ptz_zoom_in),
                onPress = { onMove(0f, 0f, speed) },
                onRelease = onStop,
                sizeDp = 50,
                testTag = "ptz_zoom_in",
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Speed slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ptz_speed),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Slider(
                value = speed,
                onValueChange = { speed = it },
                valueRange = 0.2f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = TacticalCyan,
                    activeTrackColor = TacticalCyan,
                    inactiveTrackColor = CarbonCardElevated,
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ptz_speed_slider"),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${(speed * 100).toInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = TacticalCyan,
            )
        }

        // Next-Gen Auto Return-to-Home & Smart Patrol
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Auto-Home:",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            listOf(0, 15, 30, 60).forEach { sec ->
                FilterChip(
                    selected = autoReturnHomeSec == sec,
                    onClick = { onSetAutoReturn(sec) },
                    label = {
                        Text(
                            text = if (sec == 0) "Tắt" else "${sec}s",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TacticalCyan,
                        selectedLabelColor = SlateBg,
                    ),
                    modifier = Modifier.testTag("ptz_autohome_$sec"),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Presets & Smart Patrol header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.ptz_presets),
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondary,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onTogglePatrol,
                    border = BorderStroke(1.dp, if (isPatrolRunning) LiveEmerald else BorderSubtle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("ptz_patrol_button"),
                ) {
                    Icon(
                        imageVector = if (isPatrolRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (isPatrolRunning) LiveEmerald else TacticalCyan,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (isPatrolRunning) "Dừng" else "Patrol",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPatrolRunning) LiveEmerald else TextPrimary,
                    )
                }
                IconButton(
                    onClick = onRefreshPresets,
                    modifier = Modifier.testTag("ptz_refresh_presets"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.refresh_presets),
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        presetNameInput = "Vị trí ${presets.size + 1}"
                        showSavePresetDialog = true
                    },
                    modifier = Modifier.testTag("ptz_save_preset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.BookmarkAdd,
                        contentDescription = stringResource(R.string.ptz_save_preset),
                        tint = TacticalCyan,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (presets.isEmpty()) {
            Text(
                text = stringResource(R.string.ptz_no_presets),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(presets, key = { it.token }) { preset ->
                    AssistChip(
                        onClick = { onGotoPreset(preset) },
                        label = {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = CarbonCardElevated,
                            labelColor = TextPrimary,
                        ),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("preset_${preset.token}"),
                    )
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = CarbonCard,
            title = {
                Text(
                    text = stringResource(R.string.save_preset_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    label = { Text(stringResource(R.string.label_preset_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSavePreset(presetNameInput.trim().ifBlank { "Preset" })
                        showSavePresetDialog = false
                    },
                ) {
                    Text(stringResource(R.string.save), color = TacticalCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text(stringResource(R.string.cancel), color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun HoldPtzButton(
    icon: ImageVector,
    contentDesc: String,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    sizeDp: Int,
    subtle: Boolean = false,
    testTag: String,
) {
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            pressed -> TacticalCyan
            subtle -> CarbonCard
            else -> CarbonCardElevated
        },
        animationSpec = tween(90),
        label = "ptz_btn_bg",
    )
    val iconTint = if (pressed) SlateBg else TextPrimary

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(bg)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPress()
                        try {
                            awaitRelease()
                        } finally {
                            pressed = false
                            onRelease()
                        }
                    },
                )
            }
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            tint = iconTint,
            modifier = Modifier.size(if (subtle) 18.dp else 24.dp),
        )
    }
}
