package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CameraDevice
import com.example.health.CameraHealthSnapshot
import com.example.network.NetworkTopologySnapshot
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CarbonCardElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.RecCrimsonDim
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDim
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NetworkHealthScreen(
    cameras: List<CameraDevice>,
    healthMap: Map<String, CameraHealthSnapshot>,
    topology: NetworkTopologySnapshot,
    isBenchmarking: Boolean,
    onRunBenchmark: () -> Unit,
    onOpenCamera: (CameraDevice) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .statusBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Mạng & Chẩn đoán dự báo",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Text(
                    text = "Phân biệt rõ lỗi đã xác nhận và xu hướng dự báo từ dữ liệu đo thật.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onRunBenchmark,
                enabled = !isBenchmarking && cameras.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TacticalCyan,
                    contentColor = SlateBg,
                ),
                modifier = Modifier.testTag("health_benchmark_all_button"),
            ) {
                if (isBenchmarking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = SlateBg,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Đang đo")
                } else {
                    Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Đo RTT")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // IP conflict banner
            if (topology.ipConflictHosts.isNotEmpty()) {
                item {
                    Surface(
                        color = RecCrimsonDim,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, RecCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = "Cảnh báo trùng IP",
                                tint = RecCrimson,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Phát hiện trùng địa chỉ IP trong danh sách camera: ${topology.ipConflictHosts.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                            )
                        }
                    }
                }
            }

            // Network Topology Card + 2D Graph
            item {
                TopologyCard(
                    topology = topology,
                    cameras = cameras,
                    healthMap = healthMap,
                )
            }

            if (cameras.isEmpty()) {
                item {
                    Surface(
                        color = CarbonCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Chưa có camera nào để đo RTT, Jitter, Loss hay phân tích sức khỏe luồng.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                items(cameras, key = { it.id }) { cam ->
                    val snap = healthMap[cam.id]
                    CameraHealthCard(
                        camera = cam,
                        snapshot = snap,
                        onOpenCamera = { onOpenCamera(cam) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TopologyCard(
    topology: NetworkTopologySnapshot,
    cameras: List<CameraDevice>,
    healthMap: Map<String, CameraHealthSnapshot>,
) {
    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Lan,
                    contentDescription = null,
                    tint = TacticalCyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sơ đồ mạng LAN (Local-First)",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MiniInfo("IP máy", topology.localIp.ifBlank { "Offline" })
                MiniInfo("Subnet", topology.subnetPrefix.ifBlank { "—" })
                MiniInfo("Gateway (ước đoán)", topology.gatewayGuess.ifBlank { "—" })
                MiniInfo("Giao diện", topology.interfaceName)
            }

            if (cameras.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .background(SlateBg, RoundedCornerShape(12.dp)),
                ) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val rx = (size.width * 0.36f).coerceAtLeast(60f)
                    val ry = (size.height * 0.36f).coerceAtLeast(40f)
                    val displayed = cameras.take(12)

                    displayed.forEachIndexed { idx, cam ->
                        val angle = (2.0 * PI * idx) / displayed.size.coerceAtLeast(1) - PI / 2.0
                        val pt = Offset(
                            center.x + (cos(angle) * rx).toFloat(),
                            center.y + (sin(angle) * ry).toFloat(),
                        )
                        val snap = healthMap[cam.id]
                        val nodeColor = when {
                            snap == null -> TextMuted
                            snap.confirmedFaults.isNotEmpty() -> RecCrimson
                            snap.predictiveWarnings.isNotEmpty() -> SignalAmber
                            else -> LiveEmerald
                        }
                        drawLine(
                            color = nodeColor.copy(alpha = 0.55f),
                            start = center,
                            end = pt,
                            strokeWidth = 2.5f,
                        )
                        drawCircle(color = nodeColor, radius = 10f, center = pt)
                    }
                    // Gateway center hub
                    drawCircle(color = TacticalCyan, radius = 16f, center = center)
                    drawCircle(color = SlateBg, radius = 7f, center = center)
                }
            }
        }
    }
}

@Composable
private fun CameraHealthCard(
    camera: CameraDevice,
    snapshot: CameraHealthSnapshot?,
    onOpenCamera: () -> Unit,
) {
    val scoreColor = when {
        snapshot == null -> TextMuted
        snapshot.confirmedFaults.isNotEmpty() || snapshot.healthScore < 55 -> RecCrimson
        snapshot.predictiveWarnings.isNotEmpty() || snapshot.healthScore < 80 -> SignalAmber
        else -> LiveEmerald
    }

    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpenCamera,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${camera.brand.shortName} · ${camera.host}:${camera.rtspPort}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                Surface(
                    color = scoreColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = if (snapshot != null) "${snapshot.healthScore}/100" else "Chưa đo",
                        style = MaterialTheme.typography.labelMedium,
                        color = scoreColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            if (snapshot == null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Bấm \"Đo RTT\" ở góc trên hoặc mở luồng trực tiếp để thu thập chỉ số thật.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                return@Column
            }

            Spacer(modifier = Modifier.height(10.dp))
            val bench = snapshot.lastBenchmark
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MiniInfo("RTT TB", if (bench != null && bench.avgRttMs > 0) "${bench.avgRttMs} ms" else "—")
                MiniInfo("Jitter", if (bench != null && bench.samplesSucceeded >= 2) "${bench.jitterMs} ms" else "—")
                MiniInfo("Rớt probe", if (bench != null) "${bench.lossPercent.toInt()}%" else "—")
                MiniInfo("Uptime", "${snapshot.uptimePercent.toInt()}%")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MiniInfo("Đứng hình", "${snapshot.stallCount}")
                MiniInfo("Tự khôi phục", "${snapshot.recoveryAttempts}")
                MiniInfo(
                    "Độ nét",
                    snapshot.lastVision?.let { "${it.sharpnessScore.toInt()}/100" } ?: "—",
                )
                MiniInfo(
                    "Che ống kính",
                    snapshot.lastVision?.let { if (it.isTamperedOrOccluded) "Cảnh báo" else "Bình thường" } ?: "—",
                )
            }

            if (snapshot.confirmedFaults.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = RecCrimsonDim,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Error, contentDescription = null, tint = RecCrimson, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Lỗi đã xác nhận",
                                style = MaterialTheme.typography.labelMedium,
                                color = RecCrimson,
                            )
                        }
                        snapshot.confirmedFaults.forEach {
                            Text("• $it", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        }
                    }
                }
            }

            if (snapshot.predictiveWarnings.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = SignalAmberDim,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.TrendingUp, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Dự báo xu hướng rủi ro",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalAmber,
                            )
                        }
                        snapshot.predictiveWarnings.forEach {
                            Text("• $it", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        }
                    }
                }
            }

            if (snapshot.confirmedFaults.isEmpty() && snapshot.predictiveWarnings.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = LiveEmerald, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Không phát hiện lỗi hay xu hướng bất thường.",
                        style = MaterialTheme.typography.bodySmall,
                        color = LiveEmerald,
                    )
                }
            }

            if (snapshot.recommendations.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = CarbonCardElevated,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Đề xuất khắc phục",
                            style = MaterialTheme.typography.labelMedium,
                            color = TacticalCyan,
                        )
                        snapshot.recommendations.forEach {
                            Text("→ $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniInfo(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
        )
    }
}
