package com.example.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.VmsRoute
import com.example.ui.theme.TelemetryCyan

private data class ModuleItem(
    val route: VmsRoute,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

@Composable
fun MoreHubScreen(onNavigate: (VmsRoute) -> Unit) {
    val modules = listOf(
        ModuleItem(VmsRoute.AI_TRACKING, "AI Tracking", "YOLO ONNX, ByteTrack, PTZ & lịch sử AI", Icons.Default.TrackChanges),
        ModuleItem(VmsRoute.MODEL_PROFILES, "Model Engine V4", "Đa hãng, đa model, adapter & JSON profile", Icons.Default.Memory),
        ModuleItem(VmsRoute.PTZ, "PTZ Control", "Xoay, zoom, lấy nét, Preset & Patrol", Icons.Default.ControlCamera),
        ModuleItem(VmsRoute.PLAYBACK, "Playback", "Phát lại video MP4, ảnh chụp & xuất tệp", Icons.Default.History),
        ModuleItem(VmsRoute.NETWORK, "Network", "WS-Discovery, quét LAN, RTT & Topology", Icons.Default.Router),
        ModuleItem(VmsRoute.ANALYTICS, "Analytics", "Sức khỏe camera, bitrate, FPS & băng thông", Icons.Default.Analytics),
        ModuleItem(VmsRoute.STORAGE, "Storage", "Bộ nhớ thiết bị, cảnh báo & dọn dẹp", Icons.Default.Storage),
        ModuleItem(VmsRoute.SETTINGS, "Settings", "Mã PIN, Keystore, TLS & cấu hình Watchdog", Icons.Default.Settings)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Mô-đun chuyên sâu VMS", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "Truy cập đầy đủ các phân hệ quản lý, AI Tracking và giám sát",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(modules.chunked(2).size) { rowIdx ->
            val pair = modules.chunked(2)[rowIdx]
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { item ->
                    Surface(
                        onClick = { onNavigate(item.route) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .height(126.dp)
                            .testTag("module_${item.route.route}")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.Start
                        ) {
                            Icon(item.icon, item.title, tint = TelemetryCyan, modifier = Modifier.size(26.dp))
                            Column {
                                Text(item.title, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
