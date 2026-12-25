package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.capabilities.FeatureCapabilities
import com.example.capabilities.FeatureCapabilityItem
import com.example.data.CapabilitySupport
import com.example.data.UserRole
import com.example.security.AuditEntry
import com.example.security.AuditSeverity
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CarbonCardElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LiveEmeraldDim
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.RecCrimsonDim
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TacticalCyanDim
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SystemSecurityScreen(
    activeRole: UserRole,
    adminPinSet: Boolean,
    keystoreReady: Boolean,
    auditLogs: List<AuditEntry>,
    onSwitchRole: (UserRole, String) -> Boolean,
    onSetAdminPin: (String) -> Unit,
    onClearAuditLogs: () -> Unit,
) {
    var pendingAdminSwitch by remember { mutableStateOf(false) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var confirmClearLogs by remember { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text(
                    text = "Bảo mật & Năng lực hệ thống",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Text(
                    text = "Kiểm soát quyền truy cập cục bộ, mã hóa mật khẩu và trạng thái tính năng trung thực.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        // Security Status Card
        item {
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = LiveEmerald, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Trạng thái bảo vệ cục bộ",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                    }
                    SecurityLine(
                        label = "Mã hóa mật khẩu camera",
                        value = if (keystoreReady) "Keystore AES-256-GCM" else "Đang dùng khóa cục bộ",
                        ok = keystoreReady,
                    )
                    SecurityLine(
                        label = "Sao lưu đám mây Android",
                        value = "Đã tắt (allowBackup=false)",
                        ok = true,
                    )
                    SecurityLine(
                        label = "Mạng & truyền tải",
                        value = "Hỗ trợ RTSPS / HTTPS TLS · Không tự mở cổng router",
                        ok = true,
                    )
                    SecurityLine(
                        label = "Gửi video ra ngoài",
                        value = "Không gửi cloud · Xử lý cục bộ 100%",
                        ok = true,
                    )
                }
            }
        }

        // RBAC Role Switcher & Admin PIN
        item {
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = TacticalCyan, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Phân quyền RBAC phiên làm việc",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                        }
                        if (activeRole == UserRole.ADMIN) {
                            OutlinedButton(
                                onClick = {
                                    pinInput = ""
                                    showPinSetupDialog = true
                                },
                                modifier = Modifier.testTag("security_pin_setup_button"),
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (adminPinSet) "Đổi PIN" else "Đặt PIN")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UserRole.entries.forEach { role ->
                            FilterChip(
                                selected = activeRole == role,
                                onClick = {
                                    if (role == activeRole) return@FilterChip
                                    if (role == UserRole.ADMIN && adminPinSet) {
                                        pinInput = ""
                                        pendingAdminSwitch = true
                                    } else {
                                        onSwitchRole(role, "")
                                    }
                                },
                                label = { Text(role.name, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TacticalCyanDim,
                                    selectedLabelColor = TacticalCyan,
                                ),
                                modifier = Modifier.testTag("rbac_chip_${role.name.lowercase()}"),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = when (activeRole) {
                            UserRole.ADMIN -> "Quyền đầy đủ: thêm/sửa/xóa camera, PTZ, xuất CSV, quản lý PIN & Audit Log."
                            UserRole.OPERATOR -> "Vận hành: xem, điều khiển PTZ & xuất CSV (khóa chỉnh sửa cấu hình)."
                            UserRole.VIEWER -> "Chỉ xem: khóa thêm/xóa camera, khóa PTZ & khóa xuất báo cáo."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }

        // Feature Capability Matrix Header
        item {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = TacticalCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Ma trận trạng thái tính năng (${FeatureCapabilities.items.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
            }
        }

        items(FeatureCapabilities.items) { item ->
            CapabilityMatrixRow(item)
        }

        // Audit Logs Section
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Nhật ký Audit Log cục bộ (${auditLogs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                if (activeRole == UserRole.ADMIN && auditLogs.isNotEmpty()) {
                    IconButton(
                        onClick = { confirmClearLogs = true },
                        modifier = Modifier.testTag("audit_clear_button"),
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Xóa Audit Log", tint = RecCrimson)
                    }
                }
            }
        }

        if (auditLogs.isEmpty()) {
            item {
                Surface(
                    color = CarbonCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Chưa có hoạt động nhạy cảm nào được ghi lại.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(auditLogs.take(40), key = { it.id }) { entry ->
                val badgeColor = when (entry.severity) {
                    AuditSeverity.CRITICAL -> RecCrimson
                    AuditSeverity.WARNING -> SignalAmber
                    AuditSeverity.INFO -> LiveEmerald
                }
                Surface(
                    color = CarbonCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${entry.action} · ${entry.actorRole}",
                                style = MaterialTheme.typography.labelMedium,
                                color = badgeColor,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = timeFmt.format(Date(entry.timestampMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                            )
                        }
                        if (entry.detail.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = entry.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        // Concise Usage & AndroidIDE APK Build Guide
        item {
            Surface(
                color = CarbonCardElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = TacticalCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Hướng dẫn nhanh & Build APK (Java 21)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                    }
                    Text(
                        text = "• Quét LAN cần điện thoại cùng mạng Wi-Fi với camera. Dùng RTSP/TCP nếu mạng xa bị giật.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Text(
                        text = "• Dự án cấu hình Java 21 (tương thích AndroidIDE / Android Studio). Lệnh build APK Debug: ./gradlew assembleDebug",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }
    }

    if (pendingAdminSwitch) {
        AlertDialog(
            onDismissRequest = { pendingAdminSwitch = false },
            title = { Text("Xác thực quyền Admin") },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = { Text("Nhập mã PIN quản trị") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (onSwitchRole(UserRole.ADMIN, pinInput)) {
                            pendingAdminSwitch = false
                        }
                    },
                ) {
                    Text("Xác nhận")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAdminSwitch = false }) { Text("Hủy") }
            },
        )
    }

    if (showPinSetupDialog) {
        AlertDialog(
            onDismissRequest = { showPinSetupDialog = false },
            title = { Text("Thiết lập mã PIN Admin") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Để trống để tắt khóa PIN. Mã PIN được băm SHA-256 trước khi lưu cục bộ.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text("Mã PIN mới (4–8 số)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetAdminPin(pinInput)
                        showPinSetupDialog = false
                    },
                ) {
                    Text("Lưu PIN")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinSetupDialog = false }) { Text("Hủy") }
            },
        )
    }

    if (confirmClearLogs) {
        AlertDialog(
            onDismissRequest = { confirmClearLogs = false },
            title = { Text("Xóa Audit Log?") },
            text = { Text("Toàn bộ nhật ký kiểm tra bảo mật trên máy sẽ bị xóa.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearLogs = false
                        onClearAuditLogs()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RecCrimson),
                ) {
                    Text("Xóa")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearLogs = false }) { Text("Hủy") }
            },
        )
    }
}

@Composable
private fun SecurityLine(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) LiveEmerald else SignalAmber,
        )
    }
}

@Composable
private fun CapabilityMatrixRow(item: FeatureCapabilityItem) {
    val (fg, bg) = when (item.status) {
        CapabilitySupport.SUPPORTED -> LiveEmerald to LiveEmeraldDim
        CapabilitySupport.EXPERIMENTAL -> SignalAmber to SignalAmberDim
        CapabilitySupport.UNSUPPORTED -> RecCrimson to RecCrimsonDim
    }
    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.module,
                    style = MaterialTheme.typography.labelMedium,
                    color = TacticalCyan,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = item.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = fg,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.feature,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.note,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}
