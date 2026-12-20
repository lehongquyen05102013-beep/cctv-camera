package com.example.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoFile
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.database.RecordingEntity
import com.example.playback.LocalVideoPlayerCard
import com.example.recording.LocalRecordingManager
import com.example.ui.VmsViewModel
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.TelemetryCyan
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PlaybackScreen(
    viewModel: VmsViewModel,
    recordings: List<RecordingEntity>
) {
    val context = LocalContext.current
    var typeFilter by remember { mutableStateOf("ALL") }
    var dateFilter by remember { mutableStateOf("Tất cả") }
    var activeVideo by remember { mutableStateOf<RecordingEntity?>(null) }
    var activeImage by remember { mutableStateOf<RecordingEntity?>(null) }
    var exportTarget by remember { mutableStateOf<RecordingEntity?>(null) }

    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val src = exportTarget?.let { File(it.filePath) }
        if (uri != null && src != null && src.exists()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                }
            }.onSuccess {
                viewModel.showMessage("Đã xuất tệp ${src.name}.")
            }.onFailure {
                viewModel.showMessage("Lỗi xuất tệp: ${it.message}")
            }
        }
        exportTarget = null
    }

    val validRecordings = remember(recordings) {
        recordings.filter { File(it.filePath).exists() }
    }
    val dateOptions = remember(validRecordings) {
        listOf("Tất cả") + validRecordings.map { dateFmt.format(Date(it.timestamp)) }.distinct()
    }
    val filtered = remember(validRecordings, typeFilter, dateFilter) {
        validRecordings.filter { rec ->
            val matchType = typeFilter == "ALL" || rec.type == typeFilter
            val matchDate = dateFilter == "Tất cả" || dateFmt.format(Date(rec.timestamp)) == dateFilter
            matchType && matchDate
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Phát lại & Ghi hình cục bộ",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Ảnh chụp và video MP4 được lưu trực tiếp trong bộ nhớ riêng của ứng dụng.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Ghi chú minh bạch: Chức năng ghi hình/phát lại từ xa trên đầu ghi NVR không được giả lập; cần tích hợp API riêng tương thích với hãng NVR.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CautionAmber,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        activeVideo?.let { rec ->
            item {
                LocalVideoPlayerCard(
                    file = File(rec.filePath),
                    title = "${rec.cameraName} • ${timeFmt.format(Date(rec.timestamp))}",
                    onClose = { activeVideo = null },
                    onShare = { viewModel.shareRecording(rec) }
                )
            }
        }

        activeImage?.let { rec ->
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = rec.cameraName,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.shareRecording(rec) }) {
                                Icon(Icons.Default.Share, "Chia sẻ ảnh")
                            }
                            IconButton(onClick = { activeImage = null }) {
                                Icon(Icons.Default.Close, "Đóng ảnh")
                            }
                        }
                        AsyncImage(
                            model = File(rec.filePath),
                            contentDescription = "Ảnh chụp camera ${rec.cameraName}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = typeFilter == "ALL", onClick = { typeFilter = "ALL" }, label = { Text("Tất cả (${validRecordings.size})") })
                FilterChip(selected = typeFilter == "VIDEO", onClick = { typeFilter = "VIDEO" }, label = { Text("Video MP4") })
                FilterChip(selected = typeFilter == "SNAPSHOT", onClick = { typeFilter = "SNAPSHOT" }, label = { Text("Ảnh chụp") })
            }
        }

        if (dateOptions.size > 1) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dateOptions.forEach { d ->
                        FilterChip(selected = dateFilter == d, onClick = { dateFilter = d }, label = { Text(d) })
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Chưa có tệp ghi hình hoặc ảnh chụp nào. Mở mục Trực tiếp khi camera đang phát để chụp ảnh hoặc ghi video MP4.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { rec ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (rec.type == "VIDEO") Icons.Default.VideoFile else Icons.Default.Image,
                            contentDescription = rec.type,
                            tint = TelemetryCyan,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.cameraName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${timeFmt.format(Date(rec.timestamp))} • ${LocalRecordingManager.formatBytes(rec.sizeBytes)}" +
                                    if (rec.durationMs > 0) " • ${rec.durationMs / 1000}s" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            if (rec.type == "VIDEO") {
                                activeImage = null
                                activeVideo = rec
                            } else {
                                activeVideo = null
                                activeImage = rec
                            }
                        }) {
                            Icon(Icons.Default.PlayArrow, "Mở tệp", tint = TelemetryCyan)
                        }
                        IconButton(onClick = {
                            exportTarget = rec
                            exportLauncher.launch(File(rec.filePath).name)
                        }) {
                            Icon(Icons.Default.FileDownload, "Xuất tệp")
                        }
                        IconButton(onClick = { viewModel.shareRecording(rec) }) {
                            Icon(Icons.Default.Share, "Chia sẻ")
                        }
                        IconButton(onClick = { viewModel.deleteRecording(rec) }) {
                            Icon(Icons.Default.Delete, "Xóa", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
