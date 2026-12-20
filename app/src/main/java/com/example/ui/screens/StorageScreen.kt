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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.database.VmsSettings
import com.example.recording.LocalRecordingManager
import com.example.recording.StorageStats
import com.example.ui.VmsViewModel
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan

@Composable
fun StorageScreen(
    viewModel: VmsViewModel,
    storage: StorageStats,
    settings: VmsSettings
) {
    val usedPct = if (storage.totalDeviceBytes > 0L) {
        ((storage.totalDeviceBytes - storage.freeDeviceBytes).toFloat() / storage.totalDeviceBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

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
                    Text("Quản lý lưu trữ", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Dung lượng thực đo qua StatFs trên bộ nhớ thiết bị",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { viewModel.refreshSystemStats() }) {
                    Icon(Icons.Default.Refresh, "Làm mới dung lượng", tint = TelemetryCyan)
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Storage, null, tint = TelemetryCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Bộ nhớ thiết bị", style = MaterialTheme.typography.titleMedium)
                    }
                    LinearProgressIndicator(
                        progress = { usedPct },
                        modifier = Modifier.fillMaxWidth().height(10.dp),
                        color = if (storage.freeMb in 1..settings.storageWarnThresholdMb) CautionAmber else SignalEmerald
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Còn trống: ${LocalRecordingManager.formatBytes(storage.freeDeviceBytes)}", style = MaterialTheme.typography.labelMedium, color = SignalEmerald)
                        Text("Tổng: ${LocalRecordingManager.formatBytes(storage.totalDeviceBytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Video MP4 cục bộ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text(LocalRecordingManager.formatBytes(storage.videosBytes), style = MaterialTheme.typography.titleLarge)
                        Text("${storage.videoCount} tệp", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Ảnh chụp màn hình", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text(LocalRecordingManager.formatBytes(storage.snapshotsBytes), style = MaterialTheme.typography.titleLarge)
                        Text("${storage.snapshotCount} ảnh", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Ngưỡng cảnh báo dung lượng thấp", style = MaterialTheme.typography.titleSmall)
                        Text("${settings.storageWarnThresholdMb} MB", style = MaterialTheme.typography.labelMedium, color = CautionAmber)
                    }
                    Slider(
                        value = settings.storageWarnThresholdMb.toFloat(),
                        onValueChange = { viewModel.updateStorageWarnMb(it.toInt()) },
                        valueRange = 200f..4096f
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CleaningServices, null, tint = TelemetryCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Dọn dẹp tệp cũ", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.clearOldRecordings(30) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("> 30 ngày") }
                        OutlinedButton(
                            onClick = { viewModel.clearOldRecordings(7) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("> 7 ngày") }
                    }
                    Button(
                        onClick = { viewModel.clearOldRecordings(0) },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) { Text("Xóa toàn bộ ảnh & video cục bộ") }
                }
            }
        }
    }
}
