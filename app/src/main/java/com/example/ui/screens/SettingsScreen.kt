package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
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
                text = "Mã hóa Android Keystore, xác thực TLS và chính sách bảo mật cục bộ",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cho phép gửi dữ liệu ra máy chủ ngoài", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Mặc định tắt. Ứng dụng không gửi thông tin camera ra bên ngoài.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.allowExternalTransmission,
                        onCheckedChange = { viewModel.updateExternalConsent(it) }
                    )
                }
            }
        }

        // Streaming & Watchdog
        item {
            SettingsCard(title = "Luồng hình & Giám sát (Watchdog)", icon = Icons.Default.Tune) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Chế độ tiết kiệm mạng", style = MaterialTheme.typography.bodyMedium)
                        Text("Tự ưu tiên luồng phụ (Sub-stream)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.lowBandwidthMode,
                        onCheckedChange = { viewModel.updateLowBandwidth(it) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ép RTP qua TCP (ổn định qua WAN)", style = MaterialTheme.typography.bodyMedium)
                        Text("Tránh mất gói UDP khi xem camera từ xa", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.preferTcpRtsp,
                        onCheckedChange = { viewModel.updatePreferTcpRtsp(it) }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Chu kỳ kiểm tra Watchdog", style = MaterialTheme.typography.bodySmall)
                    Text("${settings.watchdogIntervalSeconds}s", style = MaterialTheme.typography.labelMedium, color = TelemetryCyan)
                }
                Slider(
                    value = settings.watchdogIntervalSeconds.toFloat(),
                    onValueChange = { viewModel.updateWatchdogInterval(it.toInt()) },
                    valueRange = 15f..180f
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
                        text = "• RTSP / RTSPS Live View: Sử dụng Media3 ExoPlayer (cần luồng H.264/H.265 thực tế).\n" +
                            "• ONVIF Discovery & Device Info: Cần camera nằm cùng mạng LAN cho phép UDP multicast 3702 hoặc nhập thẳng URL HTTP/HTTPS ONVIF.\n" +
                            "• PTZ & Focus: Chỉ hoạt động trên camera cung cấp dịch vụ ONVIF PTZ/Imaging tương thích.\n" +
                            "• Ghi hình cục bộ: Tạo ảnh JPEG & video H.264 MP4 trực tiếp từ khung hình đang phát (không giả lập).\n" +
                            "• Ghi hình trên NVR / Privacy Mask từ xa: Chưa tích hợp API riêng từng hãng NVR; cần thiết bị tương thích để triển khai tiếp.\n" +
                            "• Nền tảng biên dịch: Sử dụng bộ phiên bản Gradle/AGP/SDK chuẩn của môi trường container để đảm bảo ổn định.",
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
