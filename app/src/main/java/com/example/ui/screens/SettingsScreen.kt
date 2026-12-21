package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.database.VmsSettings
import com.example.monitoring.VmsNotificationHelper
import com.example.ui.VmsViewModel
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan

@Composable
fun SettingsScreen(
    viewModel: VmsViewModel,
    settings: VmsSettings
) {
    val context = LocalContext.current
    var showPinDialog by remember { mutableStateOf(false) }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateNotifications(granted)
        viewModel.showMessage(
            if (granted) "Đã cấp quyền thông báo cảnh báo camera."
            else "Chưa cấp quyền thông báo Android."
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Cài đặt & Bảo mật", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "Autotracking, VAPIX/ONVIF PTZ, Live View, Watchdog & bảo mật Android Keystore",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Autotracking section
        item {
            SettingsCard(title = "Autotracking (Tự bám mục tiêu PTZ)", icon = Icons.Default.TrackChanges) {
                SettingsSwitchRow(
                    title = "Cho phép Autotracking",
                    subtitle = if (settings.autoTrackingEnabled) {
                        "Sẵn sàng bật trong Live View & PTZ (VAPIX phần cứng hoặc bám khung hình)"
                    } else {
                        "Đang tắt — bật để điều khiển tự bám mục tiêu chuyển động"
                    },
                    checked = settings.autoTrackingEnabled,
                    onCheckedChange = { viewModel.updateAutoTrackingEnabled(it) },
                    testTag = "settings_autotracking_switch"
                )

                Text("Giao thức xoay khi bám mục tiêu", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "AUTO" to "Tự động",
                        "VAPIX" to "Ưu tiên VAPIX",
                        "ONVIF" to "Chỉ ONVIF"
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = settings.autoTrackingMode == code,
                            onClick = { viewModel.updateAutoTrackingMode(code) },
                            label = { Text(label) }
                        )
                    }
                }

                SettingsSliderRow(
                    label = "Độ nhạy phát hiện chuyển động",
                    valueText = "${settings.autoTrackingSensitivity}/10",
                    value = settings.autoTrackingSensitivity.toFloat(),
                    range = 1f..10f,
                    onValueChange = { viewModel.updateAutoTrackingSensitivity(it.toInt()) }
                )

                SettingsSliderRow(
                    label = "Vùng chết trung tâm (chống rung)",
                    valueText = "${(settings.autoTrackingDeadzone * 100).toInt()}%",
                    value = settings.autoTrackingDeadzone,
                    range = 0.08f..0.40f,
                    onValueChange = { viewModel.updateAutoTrackingDeadzone(it) }
                )

                SettingsSliderRow(
                    label = "Tốc độ bám tối đa",
                    valueText = "${(settings.autoTrackingMaxSpeed * 100).toInt()}%",
                    value = settings.autoTrackingMaxSpeed,
                    range = 0.2f..1.0f,
                    onValueChange = { viewModel.updateAutoTrackingMaxSpeed(it) }
                )

                SettingsSliderRow(
                    label = "Chu kỳ gửi lệnh xoay (Cooldown)",
                    valueText = "${"%.1f".format(settings.autoTrackingCooldownMs / 1000f)}s",
                    value = settings.autoTrackingCooldownMs.toFloat(),
                    range = 400f..2500f,
                    onValueChange = { viewModel.updateAutoTrackingCooldownMs(it.toInt()) }
                )

                SettingsSwitchRow(
                    title = "Đảo trục ngang (Invert Pan)",
                    subtitle = "Bật nếu camera lắp ngược/treo trần bị xoay ngược trái-phải",
                    checked = settings.autoTrackingInvertPan,
                    onCheckedChange = { viewModel.updateAutoTrackingInvertPan(it) }
                )

                SettingsSwitchRow(
                    title = "Đảo trục dọc (Invert Tilt)",
                    subtitle = "Bật nếu camera xoay ngược lên-xuống",
                    checked = settings.autoTrackingInvertTilt,
                    onCheckedChange = { viewModel.updateAutoTrackingInvertTilt(it) }
                )

                SettingsSwitchRow(
                    title = "Hiện tâm ngắm chuyển động",
                    subtitle = "Vẽ khung vùng chết và điểm tâm chuyển động thật trên Live View",
                    checked = settings.showTrackingOverlay,
                    onCheckedChange = { viewModel.updateShowTrackingOverlay(it) }
                )

                Text("Tự quay về Home khi hết chuyển động", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Tắt", 15 to "15s", 30 to "30s", 60 to "60s").forEach { (sec, label) ->
                        FilterChip(
                            selected = settings.autoTrackingReturnHomeSec == sec,
                            onClick = { viewModel.updateAutoTrackingReturnHomeSec(sec) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // PTZ & VAPIX protocol settings
        item {
            SettingsCard(title = "PTZ & Giao thức VAPIX / ONVIF", icon = Icons.Default.ControlCamera) {
                Text("Giao thức PTZ mặc định", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "AUTO" to "Tự động",
                        "ONVIF" to "ONVIF PTZ",
                        "VAPIX" to "Axis VAPIX"
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = settings.defaultPtzProtocol == code,
                            onClick = { viewModel.updateDefaultPtzProtocol(code) },
                            label = { Text(label) }
                        )
                    }
                }
                Text("Độ dài xung xoay khi chạm nhanh (Pulse)", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(150, 180, 300, 450).forEach { ms ->
                        FilterChip(
                            selected = settings.ptzPulseMs == ms,
                            onClick = { viewModel.updatePtzPulseMs(ms) },
                            label = { Text("${ms}ms") }
                        )
                    }
                }
                Text(
                    text = "VAPIX hỗ trợ Digest/Basic Auth qua /axis-cgi/com/ptz.cgi & kích hoạt Autotracking phần cứng trên camera Axis tương thích.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Live View & UX section
        item {
            SettingsCard(title = "Live View & Màn hình", icon = Icons.Default.Tv) {
                SettingsSwitchRow(
                    title = "Giữ màn hình luôn sáng",
                    subtitle = "Không tắt màn hình khi đang giám sát trực tiếp",
                    checked = settings.keepScreenOnLive,
                    onCheckedChange = { viewModel.updateKeepScreenOnLive(it) }
                )
                SettingsSwitchRow(
                    title = "Hiển thị thông số HUD",
                    subtitle = "Hiện độ phân giải, FPS, bitrate (kbps) và đồng hồ trên ô camera",
                    checked = settings.showTelemetryHud,
                    onCheckedChange = { viewModel.updateShowTelemetryHud(it) }
                )
                SettingsSwitchRow(
                    title = "Tự chọn chất lượng theo mạng",
                    subtitle = "Ưu tiên luồng phù hợp khi băng thông yếu",
                    checked = settings.autoStreamQuality,
                    onCheckedChange = { viewModel.updateAutoQuality(it) }
                )
                SettingsSwitchRow(
                    title = "Tự kết nối lại khi lỗi luồng",
                    subtitle = "Tự thử lại kết nối RTSP khi mất tín hiệu tạm thời",
                    checked = settings.autoReconnectOnError,
                    onCheckedChange = { viewModel.updateAutoReconnectOnError(it) }
                )
            }
        }

        // Streaming & Watchdog
        item {
            SettingsCard(title = "Luồng hình & Giám sát (Watchdog)", icon = Icons.Default.Tune) {
                SettingsSwitchRow(
                    title = "Chế độ tiết kiệm mạng",
                    subtitle = "Tự ưu tiên luồng phụ (Sub-stream)",
                    checked = settings.lowBandwidthMode,
                    onCheckedChange = { viewModel.updateLowBandwidth(it) }
                )
                SettingsSwitchRow(
                    title = "Ép RTP qua TCP (ổn định qua WAN)",
                    subtitle = "Tránh mất gói UDP khi xem camera từ xa",
                    checked = settings.preferTcpRtsp,
                    onCheckedChange = { viewModel.updatePreferTcpRtsp(it) }
                )
                SettingsSliderRow(
                    label = "Chu kỳ kiểm tra Watchdog",
                    valueText = "${settings.watchdogIntervalSeconds}s",
                    value = settings.watchdogIntervalSeconds.toFloat(),
                    range = 15f..180f,
                    onValueChange = { viewModel.updateWatchdogInterval(it.toInt()) }
                )
                SettingsSliderRow(
                    label = "Ngưỡng cảnh báo bộ nhớ trống",
                    valueText = "${settings.storageWarnThresholdMb} MB",
                    value = settings.storageWarnThresholdMb.toFloat(),
                    range = 256f..4096f,
                    onValueChange = { viewModel.updateStorageWarnMb(it.toInt()) }
                )
            }
        }

        // Security section
        item {
            SettingsCard(title = "Bảo mật ứng dụng & mã PIN", icon = Icons.Default.Lock) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Khóa ứng dụng bằng mã PIN", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (settings.pinEnabled) "Đang bảo vệ bằng PBKDF2-SHA256" else "Chưa đặt mã PIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.pinEnabled) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.pinEnabled,
                        onCheckedChange = { enable ->
                            if (enable) {
                                showPinDialog = true
                            } else {
                                viewModel.disablePin()
                            }
                        },
                        modifier = Modifier.testTag("settings_pin_switch")
                    )
                }
                if (settings.pinEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showPinDialog = true },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("Đổi mã PIN") }
                        Button(
                            onClick = { viewModel.lockNow() },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("Khóa ngay") }
                    }
                }
                Text("Tự động khóa sau khi rời ứng dụng", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 60, 300).forEach { sec ->
                        FilterChip(
                            selected = settings.autoLockSeconds == sec,
                            onClick = { viewModel.updateAutoLock(sec) },
                            label = { Text(if (sec < 60) "${sec}s" else "${sec / 60}p") }
                        )
                    }
                }
            }
        }

        // Privacy & TLS
        item {
            SettingsCard(title = "Quyền riêng tư & TLS", icon = Icons.Default.Security) {
                Text(
                    text = "• Mật khẩu camera được mã hóa bằng Android Keystore AES-256-GCM trước khi lưu Room cục bộ.\n" +
                        "• Sao lưu đám mây (Auto Backup) đã bị tắt.\n" +
                        "• Xác thực chứng chỉ HTTPS/TLS theo CA hệ thống (hỗ trợ ghim SHA-256 từng camera).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SettingsSwitchRow(
                    title = "Cho phép gửi dữ liệu ra máy chủ ngoài",
                    subtitle = "Mặc định tắt. Ứng dụng không gửi thông tin camera ra bên ngoài.",
                    checked = settings.allowExternalTransmission,
                    onCheckedChange = { viewModel.updateExternalConsent(it) }
                )
            }
        }

        // Notifications
        item {
            SettingsCard(title = "Cảnh báo Android", icon = Icons.Default.Notifications) {
                val hasPerm = VmsNotificationHelper.hasNotificationPermission(context)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bật thông báo cảnh báo", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (hasPerm) "Quyền thông báo: Đã cấp" else "Chưa cấp quyền POST_NOTIFICATIONS",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasPerm) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { enable ->
                            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPerm) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.updateNotifications(enable)
                            }
                        }
                    )
                }
            }
        }

        // Honest Capability Matrix
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Yêu cầu phần cứng & phạm vi tích hợp thực tế", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "• RTSP / RTSPS Live View: Sử dụng Media3 ExoPlayer, bitrate đo trực tiếp từ gói mạng (TrafficStats).\n" +
                            "• ONVIF & Axis VAPIX PTZ: Hỗ trợ đồng bộ giờ UTC cho ONVIF Digest/Text và HTTP Digest/Basic cho VAPIX (/axis-cgi/com/ptz.cgi).\n" +
                            "• Autotracking: Ưu tiên kích hoạt Autotracking phần cứng qua VAPIX trên firmware Axis hỗ trợ; với camera khác sẽ tự phân tích chuyển động khung hình thật và xoay motor theo xung qua VAPIX hoặc ONVIF.\n" +
                            "• Ghi hình cục bộ: Tạo ảnh JPEG & video H.264 MP4 trực tiếp từ khung hình đang phát (không giả lập).\n" +
                            "• Ghi hình trên NVR / Privacy Mask từ xa: Cần tích hợp API riêng từng hãng NVR tương thích.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Thiết lập mã PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Mã PIN mới (4-6 số)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Nhập lại mã PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pinError != null) {
                        Text(pinError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    when {
                        newPin.length !in 4..6 -> pinError = "Mã PIN phải gồm 4 đến 6 chữ số."
                        newPin != confirmPin -> pinError = "Mã PIN xác nhận không khớp."
                        else -> {
                            viewModel.enablePin(newPin)
                            newPin = ""
                            confirmPin = ""
                            pinError = null
                            showPinDialog = false
                        }
                    }
                }) { Text("Lưu PIN") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showPinDialog = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = TelemetryCyan)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = TelemetryCyan)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}
