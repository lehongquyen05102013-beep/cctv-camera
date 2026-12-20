package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.analytics.VmsAnalyticsSummary
import com.example.camera.CameraDevice
import com.example.database.EventEntity
import com.example.network.NetworkSnapshot
import com.example.recording.LocalRecordingManager
import com.example.recording.StorageStats
import com.example.ui.VmsRoute
import com.example.ui.components.EmptyCamerasHero
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryKpiCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    cameras: List<CameraDevice>,
    analytics: VmsAnalyticsSummary,
    events: List<EventEntity>,
    network: NetworkSnapshot,
    storage: StorageStats,
    pinEnabled: Boolean,
    onNavigate: (VmsRoute) -> Unit,
    onRefreshAll: () -> Unit,
    onOpenAddCamera: () -> Unit
) {
    val dateFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Trung tâm VMS",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${network.transportLabel} • IP ${network.localIp} • ${if (pinEnabled) "PIN đã bật" else "Chưa khóa PIN"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefreshAll,
                    modifier = Modifier.testTag("dashboard_refresh_button")
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Làm mới trạng thái",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Primary telemetry KPI 2x2 grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryKpiCard(
                    label = "Camera trực tuyến",
                    value = "${analytics.onlineCount}/${analytics.totalCameras}",
                    sublabel = "Giới hạn 120 • Lỗi ${analytics.offlineCount}",
                    icon = Icons.Default.Videocam,
                    accent = if (analytics.onlineCount > 0) SignalEmerald else TelemetryCyan,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiCard(
                    label = "Điểm sức khỏe",
                    value = if (analytics.totalCameras == 0) "—" else "${analytics.avgHealthScore}%",
                    sublabel = if (analytics.totalCameras == 0) "Chưa có thiết bị" else "Uptime ${analytics.uptimePct.toInt()}%",
                    icon = Icons.Default.MonitorHeart,
                    accent = when {
                        analytics.totalCameras == 0 -> TelemetryCyan
                        analytics.avgHealthScore >= 75 -> SignalEmerald
                        analytics.avgHealthScore >= 45 -> CautionAmber
                        else -> AlertCrimson
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryKpiCard(
                    label = "Băng thông trực tiếp",
                    value = if (analytics.totalBitrateKbps > 0) "${analytics.totalBitrateKbps} kbps" else "0 kbps",
                    sublabel = "Độ trễ TB: ${if (analytics.avgLatencyMs > 0) "${analytics.avgLatencyMs} ms" else "—"}",
                    icon = Icons.Default.Speed,
                    accent = TelemetryCyan,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiCard(
                    label = "Bộ nhớ khả dụng",
                    value = LocalRecordingManager.formatBytes(storage.freeDeviceBytes),
                    sublabel = "Đã ghi: ${LocalRecordingManager.formatBytes(storage.usedAppBytes)}",
                    icon = Icons.Default.Storage,
                    accent = if (storage.freeMb in 1..512) CautionAmber else SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Quick actions bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionTile("Thêm", Icons.Default.Add, Modifier.weight(1f), "quick_add_camera") {
                    onOpenAddCamera()
                }
                QuickActionTile("Trực tiếp", Icons.Default.GridView, Modifier.weight(1f), "quick_live_view") {
                    onNavigate(VmsRoute.LIVE)
                }
                QuickActionTile("Dò LAN", Icons.Default.Radar, Modifier.weight(1f), "quick_scan_lan") {
                    onNavigate(VmsRoute.NETWORK)
                }
                QuickActionTile("PTZ", Icons.Default.ControlCamera, Modifier.weight(1f), "quick_ptz") {
                    onNavigate(VmsRoute.PTZ)
                }
            }
        }

        if (cameras.isEmpty()) {
            item {
                EmptyCamerasHero(
                    onAddCamera = onOpenAddCamera,
                    onScanLan = { onNavigate(VmsRoute.NETWORK) }
                )
            }
        } else {
            // Multi-site dashboard overview
            if (analytics.siteSummaries.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Bảng đa địa điểm",
                        subtitle = "${analytics.siteSummaries.size} địa điểm đang quản lý"
                    )
                }
                items(analytics.siteSummaries, key = { it.siteName }) { site ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = site.siteName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${site.online}/${site.total} online",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (site.offline == 0) SignalEmerald else CautionAmber
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { (site.avgHealth / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                color = if (site.avgHealth >= 70) SignalEmerald else CautionAmber,
                                trackColor = MaterialTheme.colorScheme.outline
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Sức khỏe ${site.avgHealth}% • Băng thông ${site.totalBitrateKbps} kbps • Offline ${site.offline}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = "Thiết bị mới nhất",
                    subtitle = "Chạm để mở xem trực tiếp",
                    trailing = {
                        FilledTonalButton(onClick = { onNavigate(VmsRoute.DEVICES) }) {
                            Text("Tất cả (${cameras.size})")
                        }
                    }
                )
            }

            items(cameras.take(6), key = { it.id }) { cam ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(VmsRoute.LIVE) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cam.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${cam.host}:${cam.rtspPort} • ${cam.zone} • ${cam.signalQualityLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(cam.status)
                    }
                }
            }
        }

        // Security & Network banner
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(VmsRoute.NETWORK) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Router,
                        contentDescription = null,
                        tint = TelemetryCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mạng ${network.transportLabel} • ${network.qualityLabel}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Xuống ${network.downstreamKbps / 1000} Mbps • Dải ${network.subnetPrefix}.0/24" +
                                (network.signalDbm?.let { " • $it dBm" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.Default.Shield,
                        contentDescription = "Bảo mật",
                        tint = if (pinEnabled) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Event Timeline preview
        if (events.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Dòng thời gian sự kiện",
                    subtitle = "${analytics.criticalAlertsCount} nghiêm trọng • ${analytics.warningAlertsCount} cảnh báo",
                    trailing = {
                        FilledTonalButton(onClick = { onNavigate(VmsRoute.EVENTS) }) {
                            Text("Xem hết")
                        }
                    }
                )
            }
            items(events.take(4), key = { it.id }) { event ->
                val accent = when (event.severity) {
                    "CRITICAL" -> AlertCrimson
                    "WARNING" -> CautionAmber
                    else -> TelemetryCyan
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (event.severity == "CRITICAL") Icons.Default.WarningAmber
                            else Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = event.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = event.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = dateFmt.format(Date(event.timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .height(68.dp)
            .testTag(tag)
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
