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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.device.AdapterRegistry
import com.example.device.AudioCapabilitySpec
import com.example.device.AuthMethod
import com.example.device.BrandId
import com.example.device.CapabilityStatus
import com.example.device.DeviceProtocol
import com.example.device.EventCapabilitySpec
import com.example.device.ModelCapabilityProfile
import com.example.device.PtzCapabilitySpec
import com.example.device.RecordingCapabilitySpec
import com.example.device.StreamProfileSpec
import com.example.device.ZoomCapabilitySpec
import com.example.ui.VmsViewModel
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import kotlinx.coroutines.launch

@Composable
fun ModelProfilesScreen(
    viewModel: VmsViewModel,
    profiles: List<ModelCapabilityProfile>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedBrand by remember { mutableStateOf<BrandId?>(null) }
    var onlyPtz by remember { mutableStateOf(false) }
    var onlyCustom by remember { mutableStateOf(false) }
    var inspectedProfile by remember { mutableStateOf<ModelCapabilityProfile?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.exportModelProfilesJson(includeBuiltIn = true)
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    viewModel.showMessage("Đã xuất ${profiles.size} Model Profile V4 ra JSON.")
                }.onFailure {
                    viewModel.showMessage("Lỗi ghi tệp JSON: ${it.message}")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) viewModel.importModelProfilesJson(text)
            }.onFailure {
                viewModel.showMessage("Không đọc được tệp profile: ${it.message}")
            }
        }
    }

    val filtered = remember(profiles, query, selectedBrand, onlyPtz, onlyCustom) {
        val q = query.trim().lowercase()
        profiles.filter { p ->
            val matchBrand = selectedBrand == null || p.brand == selectedBrand
            val matchPtz = !onlyPtz || p.ptzCapability.status.isAvailable
            val matchCustom = !onlyCustom || p.isUserDefined
            val matchQ = q.isEmpty() ||
                p.modelId.lowercase().contains(q) ||
                p.modelName.lowercase().contains(q) ||
                p.series.lowercase().contains(q) ||
                p.brand.displayName.lowercase().contains(q) ||
                p.supportedProtocols.any { it.code.lowercase().contains(q) }
            matchBrand && matchPtz && matchCustom && matchQ
        }
    }

    val brandCount = remember(profiles) { profiles.filter { !it.isGeneric }.map { it.brandId }.distinct().size }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_model_profile_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Thêm Model Profile")
            }
        }
    ) { inner ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Model Engine V4", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            text = "${profiles.size} model • $brandCount hãng • ${AdapterRegistry.allAdapters.size} adapter • JSON cục bộ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row {
                        IconButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.testTag("import_profiles_button")
                        ) {
                            Icon(Icons.Default.FileUpload, "Nhập JSON profile")
                        }
                        IconButton(
                            onClick = { exportLauncher.launch("cctv_v4_model_profiles.json") },
                            modifier = Modifier.testTag("export_profiles_button")
                        ) {
                            Icon(Icons.Default.FileDownload, "Xuất JSON profile")
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text("Tìm model, hãng, series, giao thức...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("model_profile_search")
                )
            }

            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedBrand == null,
                        onClick = { selectedBrand = null },
                        label = { Text("Mọi hãng") }
                    )
                    FilterChip(
                        selected = onlyPtz,
                        onClick = { onlyPtz = !onlyPtz },
                        label = { Text("Có PTZ") }
                    )
                    FilterChip(
                        selected = onlyCustom,
                        onClick = { onlyCustom = !onlyCustom },
                        label = { Text("Tự thêm") }
                    )
                    BrandId.entries.filter { it != BrandId.GENERIC }.forEach { brand ->
                        FilterChip(
                            selected = selectedBrand == brand,
                            onClick = { selectedBrand = if (selectedBrand == brand) null else brand },
                            label = { Text(brand.displayName) }
                        )
                    }
                }
            }

            items(filtered, key = { "${it.brandId}:${it.modelId}" }) { profile ->
                ModelProfileCard(
                    profile = profile,
                    onInspect = { inspectedProfile = profile },
                    onDelete = if (profile.isUserDefined) {
                        { viewModel.deleteUserModelProfile(profile.brandId, profile.modelId) }
                    } else null
                )
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    inspectedProfile?.let { prof ->
        ModelProfileDetailSheet(
            profile = prof,
            onDismiss = { inspectedProfile = null }
        )
    }

    if (showCreateSheet) {
        CreateCustomProfileSheet(
            onDismiss = { showCreateSheet = false },
            onSave = { profile ->
                viewModel.saveUserModelProfile(profile) { res ->
                    if (res.isSuccess) showCreateSheet = false
                }
            }
        )
    }
}

@Composable
private fun ModelProfileCard(
    profile: ModelCapabilityProfile,
    onInspect: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Surface(
        onClick = onInspect,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Memory, null, Modifier.size(18.dp), tint = TelemetryCyan)
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(
                            text = profile.modelName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${profile.brand.displayName} • ${profile.series} • FW: ${profile.firmwareCompatibility.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, "Xóa profile", tint = AlertCrimson)
                    }
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                profile.supportedProtocols.forEach { proto ->
                    CapabilityTag(proto.code, TelemetryCyan)
                }
                if (profile.resolution.isNotBlank()) {
                    CapabilityTag("${profile.resolution}@${profile.frameRate}fps", MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CapabilityTag(
                    "PTZ: ${profile.ptzCapability.status.labelVi}",
                    capabilityColor(profile.ptzCapability.status)
                )
                if (profile.zoomCapability.opticalMaxX > 0) {
                    CapabilityTag("Zoom ${profile.zoomCapability.opticalMaxX}x", SignalEmerald)
                }
                if (profile.isUserDefined) {
                    CapabilityTag("Tùy chỉnh", CautionAmber)
                }
            }
        }
    }
}

@Composable
private fun CapabilityTag(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun capabilityColor(status: CapabilityStatus): Color = when (status) {
    CapabilityStatus.SUPPORTED -> SignalEmerald
    CapabilityStatus.UNSUPPORTED -> AlertCrimson
    CapabilityStatus.REQUIRES_AUTHENTICATION, CapabilityStatus.REQUIRES_NETWORK_ACCESS -> CautionAmber
    CapabilityStatus.REQUIRES_OFFICIAL_SDK -> TelemetryCyan
    CapabilityStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelProfileDetailSheet(
    profile: ModelCapabilityProfile,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(profile.modelName, style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "Hãng: ${profile.brand.displayName} (${profile.brandId}) • Model ID: ${profile.modelId}",
                style = MaterialTheme.typography.bodySmall,
                color = TelemetryCyan
            )
            Text("Series: ${profile.series} • Auth: ${profile.authenticationMethod.labelVi}", style = MaterialTheme.typography.bodySmall)
            Text("Firmware: ${profile.firmwareCompatibility.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
            Text("Giao thức: ${profile.supportedProtocols.joinToString(", ") { it.labelVi }}", style = MaterialTheme.typography.bodySmall)
            Text("Cổng mặc định: RTSP ${profile.defaultRtspPort} • HTTP ${profile.defaultHttpPort} • ONVIF ${profile.defaultOnvifPort}", style = MaterialTheme.typography.bodySmall)

            Spacer(Modifier.height(4.dp))
            Text("Luồng video (Stream Profiles)", style = MaterialTheme.typography.titleSmall)
            profile.streamProfiles.forEach { s ->
                Text(
                    "• ${s.name} (${s.codec} ${s.resolution}@${s.frameRate}fps): ${s.rtspPathTemplate.ifBlank { "Cần SDK / chưa cấu hình" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(4.dp))
            Text("Khả năng thiết bị", style = MaterialTheme.typography.titleSmall)
            ProfileCapRow("PTZ", profile.ptzCapability.status, if (profile.ptzCapability.supportsHardwareAutotracking) "Autotracking phần cứng" else if (profile.ptzCapability.maxPresets > 0) "${profile.ptzCapability.maxPresets} preset" else "")
            ProfileCapRow("Zoom quang học", profile.zoomCapability.opticalStatus, if (profile.zoomCapability.opticalMaxX > 0) "${profile.zoomCapability.opticalMaxX}x" else "")
            ProfileCapRow("Zoom số", profile.zoomCapability.digitalStatus, if (profile.zoomCapability.digitalMaxX > 0) "${profile.zoomCapability.digitalMaxX}x" else "")
            ProfileCapRow("Âm thanh vào", profile.audioCapability.audioIn, profile.audioCapability.codecs.joinToString("/"))
            ProfileCapRow("Âm thanh hai chiều", profile.audioCapability.twoWayTalk, "")
            ProfileCapRow("Phát hiện chuyển động", profile.eventCapability.motionDetection, profile.eventCapability.protocol.labelVi)
            ProfileCapRow("AI Người / Xe", profile.eventCapability.smartAiPersonVehicle, "")
            ProfileCapRow("Thẻ nhớ SD", profile.recordingCapability.localSdCard, "")
            ProfileCapRow("ONVIF Profile G", profile.recordingCapability.onvifProfileG, "")

            if (profile.notes.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text("Ghi chú: ${profile.notes}", style = MaterialTheme.typography.bodySmall, color = CautionAmber)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ProfileCapRow(label: String, status: CapabilityStatus, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CapabilityTag(status.labelVi, capabilityColor(status))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateCustomProfileSheet(
    onDismiss: () -> Unit,
    onSave: (ModelCapabilityProfile) -> Unit
) {
    var brand by remember { mutableStateOf(BrandId.GENERIC) }
    var modelId by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf("") }
    var series by remember { mutableStateOf("Custom") }
    var firmware by remember { mutableStateOf("*") }
    var mainPath by remember { mutableStateOf("/stream1") }
    var subPath by remember { mutableStateOf("/stream2") }
    var rtspPort by remember { mutableStateOf("554") }
    var onvifPort by remember { mutableStateOf("80") }
    var resolution by remember { mutableStateOf("1920x1080") }
    var fps by remember { mutableStateOf("25") }
    var supportsOnvif by remember { mutableStateOf(true) }
    var supportsPtz by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Tạo Model Profile cục bộ (V4)", style = MaterialTheme.typography.headlineSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BrandId.entries.forEach { b ->
                    FilterChip(
                        selected = brand == b,
                        onClick = { brand = b },
                        label = { Text(b.displayName) }
                    )
                }
            }
            OutlinedTextField(modelId, { modelId = it }, label = { Text("Model ID (vd: DS-2CD2143G2)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(modelName, { modelName = it }, label = { Text("Tên hiển thị") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(series, { series = it }, label = { Text("Series") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(firmware, { firmware = it }, label = { Text("Firmware") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(mainPath, { mainPath = it }, label = { Text("RTSP path chính") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(subPath, { subPath = it }, label = { Text("RTSP path phụ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(rtspPort, { rtspPort = it.filter(Char::isDigit) }, label = { Text("Cổng RTSP") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(onvifPort, { onvifPort = it.filter(Char::isDigit) }, label = { Text("Cổng ONVIF") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(resolution, { resolution = it }, label = { Text("Độ phân giải") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(fps, { fps = it.filter(Char::isDigit) }, label = { Text("FPS") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Hỗ trợ ONVIF")
                Switch(supportsOnvif, { supportsOnvif = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Hỗ trợ PTZ")
                Switch(supportsPtz, { supportsPtz = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp)) { Text("Hủy") }
                Button(
                    onClick = {
                        val protos = buildList {
                            if (supportsOnvif) add(DeviceProtocol.ONVIF)
                            add(DeviceProtocol.RTSP)
                        }
                        val fpsInt = fps.toIntOrNull()?.coerceIn(1, 120) ?: 25
                        onSave(
                            ModelCapabilityProfile(
                                brandId = brand.id,
                                modelId = modelId.trim(),
                                modelName = modelName.trim().ifBlank { "${brand.displayName} ${modelId.trim()}" },
                                series = series.trim().ifBlank { "Custom" },
                                firmwareCompatibility = firmware.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("*") },
                                supportedProtocols = protos,
                                streamProfiles = listOfNotNull(
                                    StreamProfileSpec("Main Stream", mainPath.trim(), "H.264", resolution.trim(), fpsInt, 2048, true),
                                    subPath.trim().takeIf { it.isNotBlank() }?.let {
                                        StreamProfileSpec("Sub Stream", it, "H.264", "640x360", fpsInt.coerceAtMost(25), 512, false)
                                    }
                                ),
                                resolution = resolution.trim(),
                                frameRate = fpsInt,
                                ptzCapability = PtzCapabilitySpec(
                                    status = if (supportsPtz) CapabilityStatus.SUPPORTED else CapabilityStatus.UNSUPPORTED,
                                    supportsPanTilt = supportsPtz,
                                    supportsContinuousMove = supportsPtz,
                                    supportsPresets = supportsPtz,
                                    protocol = if (supportsOnvif) DeviceProtocol.ONVIF else DeviceProtocol.UNKNOWN
                                ),
                                zoomCapability = ZoomCapabilitySpec(CapabilityStatus.UNKNOWN, 0, CapabilityStatus.UNKNOWN, 0),
                                audioCapability = AudioCapabilitySpec(),
                                eventCapability = EventCapabilitySpec(),
                                recordingCapability = RecordingCapabilitySpec(),
                                authenticationMethod = if (supportsOnvif) AuthMethod.WSSE_DIGEST else AuthMethod.DIGEST_MD5,
                                defaultRtspPort = rtspPort.toIntOrNull() ?: 554,
                                defaultOnvifPort = onvifPort.toIntOrNull() ?: 80,
                                isUserDefined = true
                            )
                        )
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Lưu Profile")
                }
            }
        }
    }
}
