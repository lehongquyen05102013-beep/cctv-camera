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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiModelManager
import com.example.ai.TargetCategory
import com.example.camera.CameraDevice
import com.example.database.AiDetectionHistoryEntity
import com.example.database.VmsSettings
import com.example.ptz.VapixCompatibilityReport
import com.example.ui.VmsViewModel
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AiTrackingScreen(
    viewModel: VmsViewModel,
    cameras: List<CameraDevice>,
    settings: VmsSettings,
    aiHistory: List<AiDetectionHistoryEntity>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val liveStats by viewModel.latestAiStats.collectAsStateWithLifecycle()
    val activeTrackingCamId by viewModel.autoTrackingCameraId.collectAsStateWithLifecycle()

    var models by remember { mutableStateOf(AiModelManager.listModels(context)) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var compatCameraId by remember { mutableStateOf(cameras.firstOrNull { it.supportsPtz }?.id ?: cameras.firstOrNull()?.id) }
    var compatReport by remember { mutableStateOf<VapixCompatibilityReport?>(null) }
    var checkingCompat by remember { mutableStateOf(false) }
    var historyFilter by remember { mutableStateOf("ALL") }

    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                AiModelManager.importModelFromUri(context, uri)
                    .onSuccess { imported ->
                        models = AiModelManager.listModels(context)
                        viewModel.updateAiActiveModelPath(imported.path)
                        viewModel.showMessage("Đã nạp model YOLO ONNX: ${imported.name} (${"%.1f".format(imported.sizeMb)} MB)")
                    }
                    .onFailure { err ->
                        viewModel.showMessage("Không thể nạp tệp ONNX: ${err.message}")
                    }
            }
        }
    }

    val selectedClasses = remember(settings.aiTargetClassesCsv) {
        TargetCategory.fromCsv(settings.aiTargetClassesCsv)
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss dd/MM", Locale.getDefault()) }

    val filteredHistory = remember(aiHistory, historyFilter) {
        when (historyFilter) {
            "ALL" -> aiHistory
            "VEHICLE" -> aiHistory.filter {
                it.categoryGroup in setOf("CAR", "MOTORCYCLE", "BICYCLE", "VEHICLE_OTHER")
            }
            else -> aiHistory.filter { it.categoryGroup == historyFilter }
        }
    }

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
                    Text(
                        text = "AI Auto Tracking",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "ONNX Runtime Mobile (YOLO) + ByteTrack chạy trực tiếp trên thiết bị",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { viewModel.emergencyStopAllPtz() },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertCrimson),
                    modifier = Modifier.testTag("ai_emergency_stop_btn")
                ) {
                    Icon(Icons.Default.StopCircle, contentDescription = "Dừng PTZ khẩn cấp", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("DỪNG")
                }
            }
        }

        // Live runtime telemetry card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, if (settings.aiEnabled) SignalEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Speed, null, tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Hiệu năng AI trực tiếp", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        AiStatMini("FPS AI", if (liveStats.aiFps > 0f) "%.1f".format(liveStats.aiFps) else "—")
                        AiStatMini("Độ trễ", if (liveStats.inferenceMs > 0L) "${liveStats.inferenceMs} ms" else "—")
                        AiStatMini("CPU", if (liveStats.cpuUsagePct > 0f) "${liveStats.cpuUsagePct.toInt()}%" else "—")
                        AiStatMini("RAM AI", if (liveStats.aiMemoryMb > 0f) "${liveStats.aiMemoryMb.toInt()} MB" else "—")
                    }
                    Text(
                        text = buildString {
                            append("Engine: ${if (liveStats.modelLoaded) "YOLO ONNX (${liveStats.modelName})" else "Phát hiện chuyển động (chưa nạp .onnx)"}")
                            append(" • Tracks: ${liveStats.activeTracks}")
                            append(" • Nhiệt độ: ${liveStats.thermalStatusLabel}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (liveStats.thermalThrottled) CautionAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (liveStats.lastError.isNotBlank()) {
                        Text(
                            text = liveStats.lastError,
                            style = MaterialTheme.typography.labelSmall,
                            color = AlertCrimson
                        )
                    }
                }
            }
        }

        // Master switches & security gate
        item {
            AiSectionCard(title = "Điều khiển AI & PTZ Auto Tracking", icon = Icons.Default.TrackChanges) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bật AI Detection & ByteTrack", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Xử lý 100% trên điện thoại, không gửi video lên Internet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.aiEnabled,
                        onCheckedChange = { viewModel.updateAiEnabled(it) },
                        modifier = Modifier.testTag("ai_master_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("PTZ Auto Tracking", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (settings.aiPtzPermissionGranted) {
                                "Đã cấp quyền xoay camera hỗ trợ PTZ qua ONVIF / VAPIX"
                            } else {
                                "Yêu cầu xác nhận cấp quyền trước khi AI được phép xoay PTZ"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settings.aiPtzPermissionGranted) SignalEmerald else CautionAmber
                        )
                    }
                    Switch(
                        checked = settings.aiPtzAutoTrackEnabled && settings.aiPtzPermissionGranted,
                        onCheckedChange = { enable ->
                            if (enable && !settings.aiPtzPermissionGranted) {
                                showPermissionDialog = true
                            } else {
                                viewModel.updateAiPtzAutoTrackEnabled(enable)
                            }
                        },
                        modifier = Modifier.testTag("ai_ptz_track_switch")
                    )
                }

                if (settings.aiPtzPermissionGranted) {
                    TextButton(onClick = { viewModel.updateAiPtzPermissionGranted(false) }) {
                        Icon(Icons.Default.Security, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Thu hồi quyền AI điều khiển PTZ")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Multi-Object Tracking", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Giữ ID đồng thời cho nhiều đối tượng trong khung hình",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.aiMultiObjectTracking,
                        onCheckedChange = { viewModel.updateAiMultiObjectTracking(it) }
                    )
                }

                if (activeTrackingCamId != null) {
                    val camName = cameras.firstOrNull { it.id == activeTrackingCamId }?.name ?: "#$activeTrackingCamId"
                    Text(
                        text = "Camera đang bám mục tiêu: $camName",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalEmerald
                    )
                }
            }
        }

        // Target class selection
        item {
            AiSectionCard(title = "Đối tượng cần theo dõi", icon = Icons.Default.AutoAwesome) {
                // Quick presets
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedClasses == setOf("PERSON"),
                        onClick = { viewModel.updateAiTargetClassesCsv("PERSON") },
                        label = { Text("Person Tracking") }
                    )
                    FilterChip(
                        selected = selectedClasses == setOf("CAR", "MOTORCYCLE", "BICYCLE", "VEHICLE_OTHER"),
                        onClick = { viewModel.updateAiTargetClassesCsv("CAR,MOTORCYCLE,BICYCLE,VEHICLE_OTHER") },
                        label = { Text("Vehicle Tracking") }
                    )
                    FilterChip(
                        selected = selectedClasses.size >= 5,
                        onClick = { viewModel.updateAiTargetClassesCsv("PERSON,CAR,MOTORCYCLE,BICYCLE,VEHICLE_OTHER,ANIMAL") },
                        label = { Text("Tất cả chính") }
                    )
                }

                // Granular class chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "PERSON" to "Người",
                        "CAR" to "Ô tô",
                        "MOTORCYCLE" to "Xe máy",
                        "BICYCLE" to "Xe đạp",
                        "VEHICLE_OTHER" to "Xe lớn",
                        "ANIMAL" to "Động vật",
                        "OTHER" to "Khác"
                    ).forEach { (code, label) ->
                        val active = code in selectedClasses
                        FilterChip(
                            selected = active,
                            onClick = {
                                val next = selectedClasses.toMutableSet()
                                if (active && next.size > 1) next.remove(code) else next.add(code)
                                viewModel.updateAiTargetClassesCsv(next.joinToString(","))
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // YOLO ONNX model manager
        item {
            AiSectionCard(title = "Mô hình YOLO ONNX (On-Device)", icon = Icons.Default.Memory) {
                Text(
                    text = "Để nhận diện người/xe chuẩn và nhạy như AI camera chuyên dụng, hãy nạp yolo11n.onnx / yolov8n.onnx hoặc bản s (FP16). Nếu chưa nạp .onnx, app dùng phát hiện chuyển động thích ứng nền + ByteTrack (không giả nhãn).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                        modifier = Modifier.testTag("ai_import_onnx_btn")
                    ) {
                        Icon(Icons.Default.FileOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nhập model .onnx")
                    }
                    if (settings.aiActiveModelPath.isNotBlank()) {
                        OutlinedButton(onClick = { viewModel.updateAiActiveModelPath("") }) {
                            Text("Gỡ kích hoạt")
                        }
                    }
                }

                if (models.isNotEmpty()) {
                    models.forEach { m ->
                        val active = settings.aiActiveModelPath == m.path
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${"%.1f".format(m.sizeMb)} MB${if (active) " • Đang dùng" else ""}", style = MaterialTheme.typography.labelSmall, color = if (active) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (!active) {
                                    TextButton(onClick = { viewModel.updateAiActiveModelPath(m.path) }) {
                                        Text("Dùng")
                                    }
                                }
                                IconButton(onClick = {
                                    AiModelManager.deleteModel(m.path)
                                    if (active) viewModel.updateAiActiveModelPath("")
                                    models = AiModelManager.listModels(context)
                                }) {
                                    Icon(Icons.Default.Delete, "Xóa model", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Performance & sensitivity sliders
        item {
            AiSectionCard(title = "Hiệu năng, Độ nhạy & Vùng điều khiển", icon = Icons.Default.Speed) {
                Text("Chế độ nhanh (áp dụng toàn bộ ngưỡng bắt mục tiêu & phản hồi PTZ)", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isTurbo = settings.aiConfidenceThreshold <= 0.31f && settings.autoTrackingSensitivity >= 8
                    val isLowFp = settings.aiConfidenceThreshold >= 0.55f && settings.autoTrackingSensitivity <= 5
                    FilterChip(
                        selected = isTurbo,
                        onClick = { viewModel.applyAiPreset("TURBO") },
                        label = { Text("Siêu nhạy") },
                        modifier = Modifier.testTag("ai_preset_turbo")
                    )
                    FilterChip(
                        selected = !isTurbo && !isLowFp,
                        onClick = { viewModel.applyAiPreset("BALANCED") },
                        label = { Text("Cân bằng") },
                        modifier = Modifier.testTag("ai_preset_balanced")
                    )
                    FilterChip(
                        selected = isLowFp,
                        onClick = { viewModel.applyAiPreset("LOW_FP") },
                        label = { Text("Ít báo giả") },
                        modifier = Modifier.testTag("ai_preset_low_fp")
                    )
                }
                AiSliderRow(
                    label = "Độ tin cậy nhận diện (Confidence)",
                    valueText = "${(settings.aiConfidenceThreshold * 100).toInt()}%",
                    value = settings.aiConfidenceThreshold,
                    range = 0.15f..0.90f,
                    onChange = { viewModel.updateAiConfidenceThreshold(it) }
                )
                AiSliderRow(
                    label = "Độ nhạy bám chuyển động (Sensitivity)",
                    valueText = "${settings.autoTrackingSensitivity}/10",
                    value = settings.autoTrackingSensitivity.toFloat(),
                    range = 1f..10f,
                    onChange = { viewModel.updateAutoTrackingSensitivity(it.toInt()) }
                )
                AiSliderRow(
                    label = "Tốc độ phân tích AI (FPS)",
                    valueText = "${settings.aiAnalysisFps} fps",
                    value = settings.aiAnalysisFps.toFloat(),
                    range = 1f..15f,
                    onChange = { viewModel.updateAiAnalysisFps(it.toInt()) }
                )
                AiSliderRow(
                    label = "Lề vùng điều khiển PTZ",
                    valueText = "${(settings.aiControlZoneMargin * 100).toInt()}%",
                    value = settings.aiControlZoneMargin,
                    range = 0.0f..0.25f,
                    onChange = { viewModel.updateAiControlZoneMargin(it) }
                )

                Text("Độ phân giải suy luận AI (độc lập với Live View)", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(320, 416, 640).forEach { sz ->
                        FilterChip(
                            selected = settings.aiInputSize == sz,
                            onClick = { viewModel.updateAiInputSize(sz) },
                            label = { Text("${sz}×$sz") }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tự giảm tải khi máy nóng", style = MaterialTheme.typography.titleSmall)
                        Text("Tự hạ FPS và kích thước ảnh khi Thermal >= Moderate", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.aiThermalThrottleEnabled,
                        onCheckedChange = { viewModel.updateAiThermalThrottleEnabled(it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tăng tốc NNAPI (tùy thiết bị)", style = MaterialTheme.typography.titleSmall)
                        Text("Bật nếu điện thoại có NPU/GPU ổn định cho ONNX", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.aiUseNnapi,
                        onCheckedChange = { viewModel.updateAiUseNnapi(it) }
                    )
                }
            }
        }

        // Axis P5635-E / VAPIX compatibility check
        item {
            AiSectionCard(title = "Kiểm tra tương thích Axis P5635-E / VAPIX", icon = Icons.Default.Verified) {
                if (cameras.isEmpty()) {
                    Text(
                        "Chưa có camera nào. Thêm camera Axis P5635-E hoặc ONVIF PTZ trong mục Thiết bị.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        cameras.forEach { cam ->
                            FilterChip(
                                selected = cam.id == compatCameraId,
                                onClick = { compatCameraId = cam.id },
                                label = { Text(cam.name) }
                            )
                        }
                    }
                    FilledTonalButton(
                        enabled = !checkingCompat && compatCameraId != null,
                        onClick = {
                            val targetId = compatCameraId ?: return@FilledTonalButton
                            checkingCompat = true
                            scope.launch {
                                compatReport = viewModel.checkCameraAxisCompatibility(targetId)
                                checkingCompat = false
                            }
                        }
                    ) {
                        Text(if (checkingCompat) "Đang kiểm tra VAPIX..." else "Kiểm tra Axis P5635-E & giới hạn PTZ")
                    }
                    compatReport?.let { rep ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = rep.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (rep.reachable) SignalEmerald else AlertCrimson,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // AI Detection History header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Lịch sử nhận diện AI (${filteredHistory.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (aiHistory.isNotEmpty()) {
                    TextButton(onClick = { viewModel.clearAiHistory() }) {
                        Text("Xóa lịch sử")
                    }
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("ALL" to "Tất cả", "PERSON" to "Người", "VEHICLE" to "Phương tiện", "ANIMAL" to "Động vật").forEach { (code, label) ->
                    FilterChip(
                        selected = historyFilter == code,
                        onClick = { historyFilter = code },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (filteredHistory.isEmpty()) {
            item {
                Text(
                    text = "Chưa có sự kiện AI nào được ghi nhận.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(filteredHistory.take(60), key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${item.classLabel} • ID #${item.trackId} (${(item.confidence * 100).toInt()}%)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${item.cameraName} • ${item.source}${if (item.ptzTriggered) " • Đã xoay PTZ" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = timeFmt.format(Date(item.timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text("Cấp quyền AI điều khiển PTZ") },
            text = {
                Text(
                    "Khi bật, AI Auto Tracking sẽ tự động gửi lệnh xoay ONVIF/VAPIX có giới hạn tốc độ tới các camera hỗ trợ PTZ trong vùng điều khiển đã chọn. Camera không có PTZ sẽ chỉ theo dõi trên hình ảnh. Bạn luôn có thể nhấn nút DỪNG khẩn cấp bất kỳ lúc nào."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateAiPtzPermissionGranted(true)
                    viewModel.updateAiPtzAutoTrackEnabled(true)
                    showPermissionDialog = false
                }) {
                    Text("Cho phép")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showPermissionDialog = false }) {
                    Text("Hủy")
                }
            }
        )
    }
}

@Composable
private fun AiSectionCard(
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
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = TelemetryCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            content()
        }
    }
}

@Composable
private fun AiStatMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall, color = TelemetryCyan)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AiSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = TelemetryCyan)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
