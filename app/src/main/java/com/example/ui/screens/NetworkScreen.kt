package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.network.DiscoveredLanHost
import com.example.network.NetworkSnapshot
import com.example.network.ProbeMetrics
import com.example.onvif.DiscoveredOnvifDevice
import com.example.ui.VmsViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TextMuted
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NetworkScreen(
    viewModel: VmsViewModel,
    cameras: List<CameraDevice>,
    network: NetworkSnapshot,
    isScanningOnvif: Boolean,
    onvifDevices: List<DiscoveredOnvifDevice>,
    isScanningLan: Boolean,
    lanScanProgress: Float,
    lanHosts: List<DiscoveredLanHost>,
    probeInProgress: Boolean,
    lastProbeMetrics: ProbeMetrics?,
    onRequestLocalNetworkPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {}
) {
    var subnetInput by remember(network.subnetPrefix) { mutableStateOf(network.subnetPrefix) }
    var probeHost by remember { mutableStateOf("") }
    var probePort by remember { mutableStateOf("554") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mạng & Dò tìm", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "WS-Discovery ONVIF, quét cổng LAN TCP và phân tích độ trễ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { viewModel.refreshSystemStats() }) {
                    Icon(Icons.Default.Refresh, "Làm mới mạng", tint = TelemetryCyan)
                }
            }
        }

        // Android 17 Local Network permission warning card
        if (!network.hasLocalNetworkPermission) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = stringResource(R.string.lan_perm_title),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = stringResource(R.string.lan_perm_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Text(
                            text = stringResource(R.string.lan_perm_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onRequestLocalNetworkPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("grant_lan_permission_button")
                            ) {
                                Text(stringResource(R.string.action_grant_lan), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenAppSettings,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_lan_settings_button")
                            ) {
                                Text(stringResource(R.string.action_open_settings), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // Cellular-only warning card
        if (network.isCellularOnly) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = CautionAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WifiOff,
                            contentDescription = "Chưa kết nối Wi-Fi LAN",
                            tint = CautionAmber
                        )
                        Text(
                            text = "Điện thoại đang chỉ dùng 4G/5G. Hãy kết nối Wi-Fi cùng mạng với camera/đầu ghi để quét LAN và xem trực tiếp nội bộ.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Network Analyzer card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Trạng thái giao diện mạng", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Loại: ${network.transportLabel} • Chất lượng: ${network.qualityLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (network.connected && network.hasLocalNetworkPermission) SignalEmerald else AlertCrimson
                    )
                    Text(
                        text = "IP thiết bị: ${network.localIp} • Dải mạng: ${network.subnetPrefix}.0/24",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = "Quyền mạng cục bộ: " + if (network.hasLocalNetworkPermission) "Đã cấp" else "Chưa cấp (bị chặn LAN)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (network.hasLocalNetworkPermission) SignalEmerald else AlertCrimson
                    )
                    Text(
                        text = "Tải xuống: ${network.downstreamKbps / 1000} Mbps • Tải lên: ${network.upstreamKbps / 1000} Mbps" +
                            (network.signalDbm?.let { " • RSSI: $it dBm" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Network Topology canvas
        item {
            SectionHeader(
                title = "Sơ đồ mạng (Network Topology)",
                subtitle = "${cameras.size} camera đang cấu hình"
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = (size.minDimension * 0.36f)
                        val shown = cameras.take(16)
                        shown.forEachIndexed { idx, cam ->
                            val angle = (2.0 * PI * idx / shown.size.coerceAtLeast(1)) - (PI / 2.0)
                            val nodePos = Offset(
                                center.x + (cos(angle) * radius).toFloat(),
                                center.y + (sin(angle) * radius).toFloat()
                            )
                            val nodeColor = when (cam.status) {
                                CameraStatus.ONLINE -> SignalEmerald
                                CameraStatus.CONNECTING -> CautionAmber
                                CameraStatus.OFFLINE -> AlertCrimson
                                CameraStatus.UNKNOWN -> TextMuted
                            }
                            drawLine(
                                color = nodeColor.copy(alpha = 0.55f),
                                start = center,
                                end = nodePos,
                                strokeWidth = 3f
                            )
                            drawCircle(color = nodeColor, radius = 12f, center = nodePos)
                        }
                        // Central hub (this VMS / subnet gateway)
                        drawCircle(color = TelemetryCyan.copy(alpha = 0.25f), radius = 34f, center = center)
                        drawCircle(color = TelemetryCyan, radius = 18f, center = center)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        LegendDot(TelemetryCyan, "VMS Hub")
                        LegendDot(SignalEmerald, "Online")
                        LegendDot(CautionAmber, "Connecting")
                        LegendDot(AlertCrimson, "Offline")
                    }
                }
            }
        }

        // Discovery controls
        item {
            SectionHeader(title = "Dò tìm camera tự động")
            OutlinedTextField(
                value = subnetInput,
                onValueChange = { subnetInput = it },
                label = { Text("Dải mạng LAN (ví dụ 192.168.1)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.runOnvifDiscovery() },
                    enabled = !isScanningOnvif,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("scan_onvif_button")
                ) {
                    if (isScanningOnvif) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(Icons.Default.Radar, null, Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("ONVIF", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { viewModel.runLanSubnetScan(subnetInput) },
                    enabled = !isScanningLan,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("scan_lan_button")
                ) {
                    Icon(Icons.Default.Lan, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Quét LAN", maxLines = 1)
                }
            }
            if (isScanningLan) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { lanScanProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Đang quét $subnetInput.1..254 (${(lanScanProgress * 100).toInt()}%)...",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
            }
        }

        if (onvifDevices.isNotEmpty()) {
            item { Text("Thiết bị ONVIF phát hiện (${onvifDevices.size})", style = MaterialTheme.typography.titleSmall) }
            items(onvifDevices, key = { it.xAddr }) { dev ->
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
                            Text(dev.displayModel, style = MaterialTheme.typography.titleSmall)
                            Text(dev.xAddr, style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                        }
                        FilledTonalButton(onClick = { viewModel.addDiscoveredOnvif(dev) }) {
                            Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                            Text("Thêm")
                        }
                    }
                }
            }
        }

        if (lanHosts.isNotEmpty()) {
            item { Text("Host có cổng RTSP/ONVIF mở (${lanHosts.size})", style = MaterialTheme.typography.titleSmall) }
            items(lanHosts, key = { it.ip }) { host ->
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
                            Text(host.ip, style = MaterialTheme.typography.labelMedium)
                            Text(
                                "Cổng mở: ${host.openPorts.joinToString(", ")} • RTT ${host.latencyMs} ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = { viewModel.addDiscoveredLanHost(host) }) {
                            Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                            Text("Thêm")
                        }
                    }
                }
            }
        }

        // Latency & Packet Loss probe
        item {
            SectionHeader(title = "Kiểm tra độ trễ & mất gói (LAN / WAN / DDNS)")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = probeHost,
                            onValueChange = { probeHost = it },
                            label = { Text("IP hoặc DDNS") },
                            singleLine = true,
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = probePort,
                            onValueChange = { probePort = it.filter(Char::isDigit) },
                            label = { Text("Cổng") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            viewModel.runNetworkProbe(probeHost, probePort.toIntOrNull() ?: 554)
                        },
                        enabled = !probeInProgress && probeHost.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.Speed, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (probeInProgress) "Đang đo 4 mẫu TCP..." else "Đo độ trễ & mất gói")
                    }
                    lastProbeMetrics?.let { m ->
                        Text(
                            text = if (m.reachable) {
                                "OK (${m.resolvedIp}:${m.port}) • TB ${m.avgLatencyMs}ms (${m.minLatencyMs}-${m.maxLatencyMs}ms) • Loss ${m.packetLossPct.toInt()}%"
                            } else {
                                "Thất bại: ${m.error}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (m.reachable) SignalEmerald else AlertCrimson
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.size(8.dp)) { drawCircle(color) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
