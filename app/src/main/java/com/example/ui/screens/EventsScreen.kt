package com.example.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.database.ConnectionLogEntity
import com.example.database.EventEntity
import com.example.ui.VmsViewModel
import com.example.ui.components.StatusPill
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EventsScreen(
    viewModel: VmsViewModel,
    cameras: List<CameraDevice>,
    events: List<EventEntity>,
    logs: List<ConnectionLogEntity>
) {
    var tab by remember { mutableStateOf("ALERTS") }
    var selectedCameraId by remember { mutableStateOf<Long?>(null) }
    var severityFilter by remember { mutableStateOf("ALL") }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    val filteredEvents = remember(events, selectedCameraId, severityFilter) {
        events.filter { ev ->
            val matchCam = selectedCameraId == null || ev.cameraId == selectedCameraId
            val matchSev = severityFilter == "ALL" || ev.severity == severityFilter
            matchCam && matchSev
        }
    }

    val filteredLogs = remember(logs, selectedCameraId) {
        logs.filter { log -> selectedCameraId == null || log.cameraId == selectedCameraId }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sự kiện & Lịch sử", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "${events.count { !it.acknowledged }} sự kiện chưa xác nhận",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    IconButton(onClick = { viewModel.acknowledgeAllEvents() }) {
                        Icon(Icons.Default.DoneAll, "Xác nhận tất cả", tint = SignalEmerald)
                    }
                    IconButton(onClick = { viewModel.clearAllEvents() }) {
                        Icon(Icons.Default.DeleteSweep, "Xóa nhật ký")
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = tab == "ALERTS",
                    onClick = { tab = "ALERTS" },
                    label = { Text("Cảnh báo (${events.size})") }
                )
                FilterChip(
                    selected = tab == "HISTORY",
                    onClick = { tab = "HISTORY" },
                    label = { Text("Lịch sử kết nối (${logs.size})") }
                )
            }
        }

        if (cameras.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedCameraId == null,
                        onClick = { selectedCameraId = null },
                        label = { Text("Mọi camera") }
                    )
                    cameras.forEach { cam ->
                        FilterChip(
                            selected = selectedCameraId == cam.id,
                            onClick = { selectedCameraId = if (selectedCameraId == cam.id) null else cam.id },
                            label = { Text(cam.name) }
                        )
                    }
                }
            }
        }

        if (tab == "ALERTS") {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL" to "Tất cả", "CRITICAL" to "Nghiêm trọng", "WARNING" to "Cảnh báo", "INFO" to "Thông tin")
                        .forEach { (key, label) ->
                            FilterChip(
                                selected = severityFilter == key,
                                onClick = { severityFilter = key },
                                label = { Text(label) }
                            )
                        }
                }
            }
            if (filteredEvents.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Chưa có sự kiện nào phù hợp bộ lọc.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                items(filteredEvents, key = { it.id }) { ev ->
                    val accent = when (ev.severity) {
                        "CRITICAL" -> AlertCrimson
                        "WARNING" -> CautionAmber
                        else -> TelemetryCyan
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, if (ev.acknowledged) MaterialTheme.colorScheme.outlineVariant else accent.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                when (ev.severity) {
                                    "CRITICAL", "WARNING" -> Icons.Default.WarningAmber
                                    else -> Icons.Default.Info
                                },
                                contentDescription = ev.severity,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ev.title, style = MaterialTheme.typography.titleSmall)
                                Text(ev.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "${ev.cameraName} • ${fmt.format(Date(ev.timestamp))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!ev.acknowledged) {
                                IconButton(onClick = { viewModel.acknowledgeEvent(ev.id) }) {
                                    Icon(Icons.Default.CheckCircle, "Xác nhận", tint = SignalEmerald)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (filteredLogs.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Chưa có lịch sử kết nối. Thêm camera và chạy kiểm tra để ghi nhận độ trễ thực tế.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                items(filteredLogs, key = { it.id }) { log ->
                    val status = runCatching { CameraStatus.valueOf(log.status) }.getOrDefault(CameraStatus.UNKNOWN)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(log.cameraName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "RTT: ${if (log.latencyMs > 0) "${log.latencyMs}ms" else "—"} • Loss: ${log.packetLossPct.toInt()}% • ${log.bitrateKbps} kbps • ${"%.0f".format(log.fps)} fps",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = fmt.format(Date(log.timestamp)) + if (log.detail.isNotBlank()) " • ${log.detail}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(status)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
