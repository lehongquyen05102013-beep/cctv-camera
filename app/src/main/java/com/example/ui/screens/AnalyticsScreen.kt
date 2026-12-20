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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.analytics.VmsAnalyticsSummary
import com.example.camera.CameraDevice
import com.example.network.BandwidthManager
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryKpiCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan

@Composable
fun AnalyticsScreen(
    cameras: List<CameraDevice>,
    analytics: VmsAnalyticsSummary,
    bandwidth: BandwidthManager.Recommendation
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Phân tích & Sức khỏe", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "Dữ liệu đo thực từ RTSP Decoder, TCP Probe và nhật ký kết nối",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TelemetryKpiCard(
                    label = "Điểm sức khỏe TB",
                    value = if (analytics.totalCameras == 0) "—" else "${analytics.avgHealthScore}%",
                    sublabel = "Uptime ${analytics.uptimePct.toInt()}%",
                    icon = Icons.Default.MonitorHeart,
                    accent = SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiCard(
                    label = "FPS trung bình",
                    value = if (analytics.avgFps > 0f) "%.1f".format(analytics.avgFps) else "—",
                    sublabel = "${analytics.totalBitrateKbps} kbps tổng",
                    icon = Icons.Default.Speed,
                    accent = TelemetryCyan,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TelemetryKpiCard(
                    label = "Độ trễ TB (RTT)",
                    value = if (analytics.avgLatencyMs > 0) "${analytics.avgLatencyMs} ms" else "—",
                    sublabel = "Đo TCP/RTSP thực",
                    icon = Icons.Default.Timeline,
                    accent = if (analytics.avgLatencyMs > 250) CautionAmber else TelemetryCyan,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiCard(
                    label = "Tỷ lệ mất gói TB",
                    value = "${analytics.avgPacketLossPct.toInt()}%",
                    sublabel = "Cảnh báo: ${analytics.criticalAlertsCount + analytics.warningAlertsCount}",
                    icon = Icons.Default.NetworkCheck,
                    accent = if (analytics.avgPacketLossPct >= 10f) AlertCrimson else SignalEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Bandwidth Manager card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quản lý băng thông (Bandwidth Manager)", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(
                        progress = { (bandwidth.utilizationPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = when {
                            bandwidth.utilizationPct >= 80 -> AlertCrimson
                            bandwidth.utilizationPct >= 50 -> CautionAmber
                            else -> SignalEmerald
                        }
                    )
                    Text(
                        text = "Nhu cầu: ${bandwidth.totalDemandKbps} kbps • Khả dụng: ${bandwidth.availableDownKbps / 1000} Mbps (${bandwidth.utilizationPct}%)",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = "Khuyến nghị: ${bandwidth.suggestedQuality} — ${bandwidth.advice}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Sparkline charts
        item {
            SparklineCard(
                title = "Biểu đồ độ trễ (ms)",
                values = analytics.recentLatencySeries,
                unit = "ms",
                lineColor = CautionAmber
            )
        }
        item {
            SparklineCard(
                title = "Biểu đồ bitrate (kbps)",
                values = analytics.recentBitrateSeries,
                unit = "kbps",
                lineColor = TelemetryCyan
            )
        }

        if (cameras.isNotEmpty()) {
            item {
                SectionHeader(title = "Sức khỏe từng camera")
            }
            items(cameras, key = { it.id }) { cam ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(cam.name, style = MaterialTheme.typography.titleSmall)
                            Text("${cam.activeHealthScore}% • ${cam.signalQualityLabel}", style = MaterialTheme.typography.labelSmall, color = SignalEmerald)
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (cam.activeHealthScore / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "RTT ${if (cam.lastLatencyMs > 0) "${cam.lastLatencyMs}ms" else "—"} • Loss ${cam.packetLossPct.toInt()}% • ${cam.lastBitrateKbps} kbps • ${"%.1f".format(cam.lastFps)} fps • Lỗi kết nối lại: ${cam.reconnectAttempts}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SparklineCard(
    title: String,
    values: List<Int>,
    unit: String,
    lineColor: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (values.isEmpty()) "Chưa có mẫu" else "Mới nhất: ${values.last()} $unit",
                    style = MaterialTheme.typography.labelSmall,
                    color = lineColor
                )
            }
            Spacer(Modifier.height(10.dp))
            if (values.size < 2) {
                Text(
                    text = "Cần tối thiểu 2 mẫu đo thực tế để hiển thị biểu đồ xu hướng.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
                    val maxVal = (values.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                    val minVal = (values.minOrNull() ?: 0).toFloat()
                    val range = (maxVal - minVal).coerceAtLeast(1f)
                    val stepX = size.width / (values.size - 1).coerceAtLeast(1)
                    val path = Path()
                    values.forEachIndexed { idx, v ->
                        val x = idx * stepX
                        val norm = (v - minVal) / range
                        val y = size.height - (norm * (size.height - 16f)) - 8f
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        drawCircle(lineColor, radius = 4f, center = Offset(x, y))
                    }
                    drawPath(path, color = lineColor, style = Stroke(width = 4f))
                }
            }
        }
    }
}
