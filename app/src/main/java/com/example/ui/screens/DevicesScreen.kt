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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.camera.ConnectionType
import com.example.camera.PtzProtocol
import com.example.database.VmsRepository
import com.example.device.AudioCapabilitySpec
import com.example.device.BrandId
import com.example.device.CapabilityReportCodec
import com.example.device.CapabilityStatus
import com.example.device.DeviceCapabilityReport
import com.example.device.DeviceProtocol
import com.example.device.EventCapabilitySpec
import com.example.device.ModelCapabilityProfile
import com.example.device.PtzCapabilitySpec
import com.example.device.RecordingCapabilitySpec
import com.example.device.StreamProfileSpec
import com.example.device.ZoomCapabilitySpec
import com.example.security.UrlValidator
import com.example.ui.VmsViewModel
import com.example.ui.components.EmptyCamerasHero
import com.example.ui.components.StatusPill
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import kotlinx.coroutines.launch

@Composable
fun DevicesScreen(
    viewModel: VmsViewModel,
    cameras: List<CameraDevice>,
    openAddDialogInitially: Boolean = false,
    onConsumeAddDialogFlag: () -> Unit = {},
    onNavigateNetwork: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selectedZone by remember { mutableStateOf("Tất cả") }
    var selectedStatus by remember { mutableStateOf<CameraStatus?>(null) }
    var editingCamera by remember { mutableStateOf<CameraDevice?>(null) }
    var showEditor by remember { mutableStateOf(openAddDialogInitially) }
    var deleteCandidate by remember { mutableStateOf<CameraDevice?>(null) }

    if (openAddDialogInitially && !showEditor) {
        showEditor = true
        onConsumeAddDialogFlag()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.exportBackupJson()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    viewModel.showMessage("Đã xuất danh sách camera (không kèm mật khẩu).")
                }.onFailure {
                    viewModel.showMessage("Không thể ghi tệp xuất: ${it.message}")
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
                if (!text.isNullOrBlank()) viewModel.importBackupJson(text)
            }.onFailure {
                viewModel.showMessage("Không đọc được tệp JSON: ${it.message}")
            }
        }
    }

    val zones = remember(cameras) {
        listOf("Tất cả") + cameras.map { it.zone.ifBlank { "Mặc định" } }.distinct().sorted()
    }

    val filtered = remember(cameras, query, selectedZone, selectedStatus) {
        cameras.filter { cam ->
            val matchZone = selectedZone == "Tất cả" || cam.zone == selectedZone
            val matchStatus = selectedStatus == null || cam.status == selectedStatus
            val q = query.trim().lowercase()
            val matchQuery = q.isEmpty() ||
                cam.name.lowercase().contains(q) ||
                cam.host.lowercase().contains(q) ||
                cam.zone.lowercase().contains(q) ||
                cam.siteName.lowercase().contains(q)
            matchZone && matchStatus && matchQuery
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingCamera = null
                    showEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("devices_add_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Thêm camera mới")
            }
        }
    ) { inner ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Quản lý thiết bị",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "${cameras.size} / ${VmsRepository.MAX_CAMERAS} camera • Mã hóa Android Keystore",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row {
                        IconButton(onClick = onNavigateNetwork) {
                            Icon(Icons.Default.Radar, "Dò tìm mạng LAN / ONVIF", tint = TelemetryCyan)
                        }
                        IconButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
                            Icon(Icons.Default.FileUpload, "Nhập JSON")
                        }
                        IconButton(onClick = { exportLauncher.launch("cctv_cameras_backup.json") }) {
                            Icon(Icons.Default.FileDownload, "Xuất JSON")
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text("Tìm theo tên, IP, DDNS, khu vực...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedStatus == null,
                        onClick = { selectedStatus = null },
                        label = { Text("Mọi trạng thái") }
                    )
                    CameraStatus.entries.forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = if (selectedStatus == st) null else st },
                            label = { Text(st.labelVi) }
                        )
                    }
                }
            }

            if (zones.size > 1) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        zones.forEach { z ->
                            FilterChip(
                                selected = selectedZone == z,
                                onClick = { selectedZone = z },
                                label = { Text(z) }
                            )
                        }
                    }
                }
            }

            if (cameras.isEmpty()) {
                item {
                    EmptyCamerasHero(
                        onAddCamera = {
                            editingCamera = null
                            showEditor = true
                        },
                        onScanLan = onNavigateNetwork
                    )
                }
            } else if (filtered.isEmpty()) {
                item {
                    Text(
                        text = "Không có camera phù hợp với bộ lọc hiện tại.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            } else {
                items(filtered, key = { it.id }) { cam ->
                    DeviceCard(
                        camera = cam,
                        onTest = { viewModel.checkCameraNow(cam.id) },
                        onDetect = { viewModel.redetectSavedCamera(cam.id) },
                        onEdit = {
                            scope.launch {
                                editingCamera = viewModel.getDecryptedCamera(cam.id) ?: cam
                                showEditor = true
                            }
                        },
                        onDelete = { deleteCandidate = cam }
                    )
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showEditor) {
        CameraEditorSheet(
            initial = editingCamera,
            viewModel = viewModel,
            onDismiss = {
                showEditor = false
                onConsumeAddDialogFlag()
            },
            onSaved = {
                showEditor = false
                onConsumeAddDialogFlag()
            }
        )
    }

    deleteCandidate?.let { cam ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Xóa camera?") },
            text = { Text("Gỡ \"${cam.name}\" (${cam.host}) khỏi hệ thống giám sát và xóa preset liên quan.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteCamera(cam)
                    deleteCandidate = null
                }) { Text("Xóa") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun DeviceCard(
    camera: CameraDevice,
    onTest: () -> Unit,
    onDetect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${camera.siteName} • ${camera.zone} • ${camera.connectionType.labelVi}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(camera.status)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = UrlValidator.maskCredentials(camera.mainStreamUrl),
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryCyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RTT: ${if (camera.lastLatencyMs > 0) "${camera.lastLatencyMs} ms" else "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Mất gói: ${camera.packetLossPct.toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Điểm: ${camera.activeHealthScore}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (camera.activeHealthScore >= 70) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (camera.supportsPtz) {
                    Text(
                        text = "PTZ",
                        style = MaterialTheme.typography.labelSmall,
                        color = TelemetryCyan
                    )
                }
            }
            if (camera.manufacturer.isNotBlank() || camera.model.isNotBlank() || camera.firmware.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Fingerprint, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = listOf(camera.manufacturer, camera.model, camera.firmware)
                            .filter { it.isNotBlank() }.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (camera.brandId.isNotBlank() || camera.modelProfileId.isNotBlank() || camera.detectedProtocol.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                val capMap = remember(camera.capabilitiesJson) { CapabilityReportCodec.decodeSummary(camera.capabilitiesJson) }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (camera.brandId.isNotBlank()) {
                        Text(
                            text = BrandId.fromId(camera.brandId).displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                    if (camera.detectedProtocol.isNotBlank()) {
                        Text(
                            text = DeviceProtocol.fromCode(camera.detectedProtocol).labelVi,
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                    }
                    if (camera.modelProfileId.isNotBlank()) {
                        Text(
                            text = camera.modelProfileId,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    capMap["opticalZoom"]?.takeIf { it.status.isAvailable && it.detail.isNotBlank() }?.let {
                        Text(it.detail, style = MaterialTheme.typography.labelSmall, color = SignalEmerald)
                    }
                }
            }
            if (camera.lastError.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = camera.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlertCrimson,
                    maxLines = 2
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onDetect) {
                    Icon(Icons.Default.AutoFixHigh, "Tự nhận diện V4", tint = TelemetryCyan)
                }
                IconButton(onClick = onTest) {
                    Icon(Icons.Default.NetworkCheck, "Kiểm tra kết nối", tint = SignalEmerald)
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, "Sửa camera")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, "Xóa camera", tint = AlertCrimson)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraEditorSheet(
    initial: CameraDevice?,
    viewModel: VmsViewModel,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var zone by remember { mutableStateOf(initial?.zone ?: "Cổng chính") }
    var siteName by remember { mutableStateOf(initial?.siteName ?: "Địa điểm chính") }
    var connType by remember { mutableStateOf(initial?.connectionType ?: ConnectionType.RTSP) }
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var rtspPort by remember { mutableStateOf((initial?.rtspPort ?: 554).toString()) }
    var onvifPort by remember { mutableStateOf((initial?.onvifPort ?: 80).toString()) }
    var useTls by remember { mutableStateOf(initial?.useTls ?: false) }
    var mainUrl by remember { mutableStateOf(initial?.mainStreamUrl.orEmpty()) }
    var subUrl by remember { mutableStateOf(initial?.subStreamUrl.orEmpty()) }
    var onvifUrl by remember { mutableStateOf(initial?.onvifServiceUrl.orEmpty()) }
    var ptzUrl by remember { mutableStateOf(initial?.ptzServiceUrl.orEmpty()) }
    var imagingUrl by remember { mutableStateOf(initial?.imagingServiceUrl.orEmpty()) }
    var ptzProtocol by remember { mutableStateOf(initial?.ptzProtocol ?: PtzProtocol.AUTO) }
    var vapixUrl by remember { mutableStateOf(initial?.vapixBaseUrl.orEmpty()) }
    var vapixChannel by remember { mutableStateOf((initial?.vapixChannel ?: 1).toString()) }
    var mainToken by remember { mutableStateOf(initial?.mainProfileToken.orEmpty()) }
    var subToken by remember { mutableStateOf(initial?.subProfileToken.orEmpty()) }
    var videoSourceToken by remember { mutableStateOf(initial?.videoSourceToken.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.passwordPlain.orEmpty()) }
    var certPin by remember { mutableStateOf(initial?.certPinSha256.orEmpty()) }
    var autoReconnect by remember { mutableStateOf(initial?.autoReconnect ?: true) }
    var supportsPtz by remember { mutableStateOf(initial?.supportsPtz ?: false) }
    var supportsPrivacyMask by remember { mutableStateOf(initial?.supportsPrivacyMask ?: false) }
    var manufacturer by remember { mutableStateOf(initial?.manufacturer.orEmpty()) }
    var model by remember { mutableStateOf(initial?.model.orEmpty()) }
    var firmware by remember { mutableStateOf(initial?.firmware.orEmpty()) }
    var serial by remember { mutableStateOf(initial?.serialNumber.orEmpty()) }
    var brandId by remember { mutableStateOf(initial?.brandId.orEmpty()) }
    var modelProfileId by remember { mutableStateOf(initial?.modelProfileId.orEmpty()) }
    var detectedProtocol by remember { mutableStateOf(initial?.detectedProtocol.orEmpty()) }
    var capabilitiesJson by remember { mutableStateOf(initial?.capabilitiesJson.orEmpty()) }
    var detectionReport by remember { mutableStateOf<DeviceCapabilityReport?>(null) }

    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (initial == null) "Thêm camera mới" else "Cập nhật camera",
                style = MaterialTheme.typography.headlineSmall
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConnectionType.entries.forEach { t ->
                    FilterChip(
                        selected = connType == t,
                        onClick = { connType = t },
                        label = { Text(t.labelVi) }
                    )
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Tên camera") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("camera_name_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = siteName,
                    onValueChange = { siteName = it },
                    label = { Text("Địa điểm (Site)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = zone,
                    onValueChange = { zone = it },
                    label = { Text("Khu vực (Zone)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = host,
                onValueChange = {
                    host = it
                    if (mainUrl.isBlank() && it.isNotBlank()) {
                        val scheme = if (useTls) "rtsps" else "rtsp"
                        mainUrl = "$scheme://$it:${rtspPort.ifBlank { "554" }}/stream1"
                    }
                },
                label = { Text("IP LAN / WAN hoặc tên miền DDNS") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("camera_host_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = rtspPort,
                    onValueChange = { rtspPort = it.filter(Char::isDigit) },
                    label = { Text("Cổng RTSP") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = onvifPort,
                    onValueChange = { onvifPort = it.filter(Char::isDigit) },
                    label = { Text("Cổng ONVIF") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = mainUrl,
                onValueChange = { mainUrl = it },
                label = { Text("URL luồng chính (rtsp:// hoặc rtsps://)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("camera_main_url_input")
            )
            OutlinedTextField(
                value = subUrl,
                onValueChange = { subUrl = it },
                label = { Text("URL luồng phụ (tùy chọn)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = onvifUrl,
                onValueChange = { onvifUrl = it },
                label = { Text("ONVIF Device Service URL (tùy chọn)") },
                placeholder = { Text("http://192.168.1.x:80/onvif/device_service") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Giao thức điều khiển PTZ", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PtzProtocol.entries.forEach { p ->
                    FilterChip(
                        selected = ptzProtocol == p,
                        onClick = { ptzProtocol = p },
                        label = { Text(p.labelVi) }
                    )
                }
            }
            if (ptzProtocol == PtzProtocol.VAPIX || ptzProtocol == PtzProtocol.AUTO) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = vapixUrl,
                        onValueChange = { vapixUrl = it },
                        label = { Text("VAPIX URL (tùy chọn)") },
                        placeholder = { Text("http://192.168.1.x:80") },
                        singleLine = true,
                        modifier = Modifier.weight(2.2f)
                    )
                    OutlinedTextField(
                        value = vapixChannel,
                        onValueChange = { vapixChannel = it.filter(Char::isDigit).take(2) },
                        label = { Text("Kênh") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Tài khoản") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Mật khẩu (mã hóa Keystore)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = certPin,
                onValueChange = { certPin = it },
                label = { Text("Ghim vân tay chứng chỉ TLS SHA-256 (tùy chọn)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Tự động kết nối lại", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = autoReconnect, onCheckedChange = { autoReconnect = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Ưu tiên TLS/HTTPS/RTSPS", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = useTls, onCheckedChange = { useTls = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            val res = viewModel.probeRtspDraft(mainUrl, username, password)
                            busy = false
                            feedback = if (res.reachable) {
                                "RTSP OK (${res.latencyMs} ms) • ${res.serverBanner.ifBlank { res.mediaSummary }}"
                            } else {
                                "Thất bại: ${res.error}"
                            }
                        }
                    },
                    enabled = !busy && mainUrl.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Thử RTSP")
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            val url = onvifUrl.ifBlank {
                                val scheme = if (useTls) "https" else "http"
                                "$scheme://${host.trim()}:${onvifPort.ifBlank { "80" }}/onvif/device_service"
                            }
                            onvifUrl = url
                            val res = viewModel.inspectOnvifDraft(url, username, password, certPin)
                            busy = false
                            if (res.error.isBlank()) {
                                res.deviceInfo?.let {
                                    manufacturer = it.manufacturer
                                    model = it.model
                                    firmware = it.firmware
                                    serial = it.serialNumber
                                    if (name.isBlank()) name = "${it.manufacturer} ${it.model}".trim()
                                }
                                if (res.mainStreamUri.isNotBlank()) mainUrl = res.mainStreamUri
                                if (res.subStreamUri.isNotBlank()) subUrl = res.subStreamUri
                                res.capabilities?.let {
                                    if (it.ptzServiceUrl.isNotBlank()) {
                                        ptzUrl = it.ptzServiceUrl
                                        supportsPtz = true
                                    }
                                    if (it.imagingServiceUrl.isNotBlank()) {
                                        imagingUrl = it.imagingServiceUrl
                                    }
                                    supportsPrivacyMask = it.supportsPrivacyMask
                                }
                                if (res.ptzProfileToken.isNotBlank()) {
                                    mainToken = res.ptzProfileToken
                                } else {
                                    res.profiles.firstOrNull()?.let { mainToken = it.token }
                                }
                                subToken = res.profiles.firstOrNull { it.token != mainToken }?.token.orEmpty()
                                if (res.videoSourceToken.isNotBlank()) {
                                    videoSourceToken = res.videoSourceToken
                                }
                                if (res.profiles.any { it.hasPtz }) supportsPtz = true
                                feedback = "Đọc ONVIF thành công: ${res.diagnosticSummary.ifBlank { "${res.profiles.size} profile" }}"
                            } else {
                                feedback = res.error
                            }
                        }
                    },
                    enabled = !busy && (onvifUrl.isNotBlank() || host.isNotBlank()),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Sync, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Đọc ONVIF")
                }
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        busy = true
                        val base = com.example.ptz.VapixPtzClient.buildBaseUrl(
                            host = host.trim(),
                            port = onvifPort.toIntOrNull() ?: if (useTls) 443 else 80,
                            useTls = useTls,
                            overrideBaseUrl = vapixUrl
                        )
                        val res = viewModel.probeVapixDraft(base, username, password, certPin)
                        busy = false
                        res.onSuccess { info ->
                            vapixUrl = base
                            ptzProtocol = PtzProtocol.VAPIX
                            supportsPtz = true
                            feedback = "VAPIX OK: $info"
                        }.onFailure { err ->
                            feedback = err.message ?: "Không kết nối được VAPIX."
                        }
                    }
                },
                enabled = !busy && (vapixUrl.isNotBlank() || host.isNotBlank()),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Kiểm tra & kích hoạt Axis VAPIX PTZ")
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        busy = true
                        val report = viewModel.autoDetectCameraDraft(
                            host = host.trim(),
                            rtspPort = rtspPort.toIntOrNull() ?: 554,
                            onvifPort = onvifPort.toIntOrNull() ?: 80,
                            useTls = useTls,
                            username = username,
                            password = password,
                            existingOnvifUrl = onvifUrl,
                            existingMainRtspUrl = mainUrl,
                            existingVapixBaseUrl = vapixUrl,
                            certPin = certPin
                        )
                        busy = false
                        detectionReport = report
                        brandId = report.detectedBrand.id
                        modelProfileId = report.matchedProfile?.modelId.orEmpty()
                        detectedProtocol = report.primaryProtocol.code
                        capabilitiesJson = CapabilityReportCodec.encode(report)
                        if (report.detectedBrandRaw.isNotBlank()) manufacturer = report.detectedBrandRaw
                        if (report.detectedModel.isNotBlank()) model = report.detectedModel
                        if (report.detectedFirmware.isNotBlank()) firmware = report.detectedFirmware
                        if (report.serialNumber.isNotBlank()) serial = report.serialNumber
                        if (name.isBlank() && (report.detectedBrand != BrandId.GENERIC || report.detectedModel.isNotBlank())) {
                            name = "${report.detectedBrand.displayName} ${report.detectedModel}".trim()
                        }
                        if (report.resolvedOnvifUrl.isNotBlank()) onvifUrl = report.resolvedOnvifUrl
                        if (report.resolvedMainRtspUrl.isNotBlank()) mainUrl = report.resolvedMainRtspUrl
                        if (report.resolvedSubRtspUrl.isNotBlank() && subUrl.isBlank()) subUrl = report.resolvedSubRtspUrl
                        if (report.resolvedPtzUrl.isNotBlank()) ptzUrl = report.resolvedPtzUrl
                        if (report.resolvedImagingUrl.isNotBlank()) imagingUrl = report.resolvedImagingUrl
                        if (report.resolvedVapixBaseUrl.isNotBlank()) {
                            vapixUrl = report.resolvedVapixBaseUrl
                            ptzProtocol = PtzProtocol.VAPIX
                        }
                        if (report.resolvedMainProfileToken.isNotBlank()) mainToken = report.resolvedMainProfileToken
                        if (report.resolvedSubProfileToken.isNotBlank()) subToken = report.resolvedSubProfileToken
                        if (report.resolvedVideoSourceToken.isNotBlank()) videoSourceToken = report.resolvedVideoSourceToken
                        supportsPtz = report.ptzCapability.status.isAvailable
                        if (report.privacyMaskCapability.status.isAvailable) supportsPrivacyMask = true
                        feedback = "V4: ${report.detectedBrand.displayName} • ${report.detectedModel.ifBlank { "Chưa rõ model" }} • ${report.matchConfidence}"
                    }
                },
                enabled = !busy && host.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("auto_detect_v4_button")
            ) {
                Icon(Icons.Default.AutoFixHigh, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tự nhận diện đa hãng V4 (10 bước)")
            }

            detectionReport?.let { rep ->
                androidx.compose.material3.Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${rep.detectedBrand.displayName} • ${rep.adapterName}",
                            style = MaterialTheme.typography.titleSmall,
                            color = TelemetryCyan
                        )
                        Text(
                            text = "Model: ${rep.detectedModel.ifBlank { "Chưa rõ" }} | FW: ${rep.detectedFirmware.ifBlank { "—" }} | Giao thức: ${rep.primaryProtocol.labelVi}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "Stream: ${rep.streamCapability.status.labelVi} • PTZ: ${rep.ptzCapability.status.labelVi} • Zoom quang: ${rep.opticalZoomCapability.status.labelVi}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Audio: ${rep.audioCapability.status.labelVi} • Sự kiện: ${rep.eventCapability.status.labelVi} • Ghi hình: ${rep.recordingCapability.status.labelVi}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (rep.isUnknownModel && model.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    val customProf = ModelCapabilityProfile(
                                        brandId = rep.detectedBrand.id,
                                        modelId = model.trim().replace(Regex("[^a-zA-Z0-9._\\-]"), "-"),
                                        modelName = "${rep.detectedBrand.displayName} ${model.trim()}",
                                        series = "Custom Detected",
                                        firmwareCompatibility = listOf(firmware.ifBlank { "*" }),
                                        supportedProtocols = rep.detectedProtocols.ifEmpty { listOf(DeviceProtocol.RTSP) },
                                        streamProfiles = listOfNotNull(
                                            mainUrl.takeIf { it.isNotBlank() }?.let {
                                                val pathOnly = runCatching { java.net.URI(it).rawPath.orEmpty() }.getOrDefault("/stream1")
                                                StreamProfileSpec("Main", pathOnly.ifBlank { "/stream1" }, "H.264", "", 25, 2048, true)
                                            }
                                        ),
                                        ptzCapability = PtzCapabilitySpec(rep.ptzCapability.status, rep.ptzCapability.status.isAvailable),
                                        zoomCapability = ZoomCapabilitySpec(rep.opticalZoomCapability.status, 0, rep.digitalZoomCapability.status, 0),
                                        audioCapability = AudioCapabilitySpec(rep.audioCapability.status),
                                        eventCapability = EventCapabilitySpec(rep.eventCapability.status),
                                        recordingCapability = RecordingCapabilitySpec(rtspClientRecording = rep.recordingCapability.status),
                                        defaultRtspPort = rtspPort.toIntOrNull() ?: 554,
                                        defaultOnvifPort = onvifPort.toIntOrNull() ?: 80,
                                        isUserDefined = true
                                    )
                                    viewModel.saveUserModelProfile(customProf) { saved ->
                                        saved.onSuccess { modelProfileId = it.modelId }
                                    }
                                }
                            ) {
                                Text("Lưu model '${model}' thành Profile cục bộ")
                            }
                        }
                    }
                }
            }

            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp).align(Alignment.CenterHorizontally))
            }
            if (!feedback.isNullOrBlank()) {
                Text(
                    text = feedback!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feedback!!.contains("OK") || feedback!!.contains("thành công") || feedback!!.startsWith("V4:")) SignalEmerald else TelemetryCyan
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Hủy")
                }
                Button(
                    onClick = {
                        val device = CameraDevice(
                            id = initial?.id ?: 0L,
                            name = name.trim().ifBlank { "Camera ${host.trim()}" },
                            zone = zone.trim().ifBlank { "Mặc định" },
                            siteName = siteName.trim().ifBlank { "Địa điểm chính" },
                            host = host.trim(),
                            rtspPort = rtspPort.toIntOrNull() ?: 554,
                            onvifPort = onvifPort.toIntOrNull() ?: 80,
                            useTls = useTls,
                            connectionType = connType,
                            mainStreamUrl = mainUrl.trim(),
                            subStreamUrl = subUrl.trim(),
                            onvifServiceUrl = onvifUrl.trim(),
                            ptzServiceUrl = ptzUrl.trim(),
                            imagingServiceUrl = imagingUrl.trim(),
                            ptzProtocol = ptzProtocol,
                            vapixBaseUrl = vapixUrl.trim(),
                            vapixChannel = vapixChannel.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            mainProfileToken = mainToken.trim(),
                            subProfileToken = subToken.trim(),
                            videoSourceToken = videoSourceToken.trim(),
                            username = username.trim(),
                            passwordPlain = password,
                            certPinSha256 = certPin.trim(),
                            supportsPtz = supportsPtz || ptzUrl.isNotBlank(),
                            supportsOnvif = connType == ConnectionType.ONVIF || onvifUrl.isNotBlank(),
                            supportsPrivacyMask = supportsPrivacyMask,
                            manufacturer = manufacturer,
                            model = model,
                            firmware = firmware,
                            serialNumber = serial,
                            brandId = brandId,
                            modelProfileId = modelProfileId,
                            detectedProtocol = detectedProtocol,
                            capabilitiesJson = capabilitiesJson,
                            autoReconnect = autoReconnect
                        )
                        viewModel.saveCamera(device) { res ->
                            if (res.isSuccess) onSaved() else feedback = res.exceptionOrNull()?.message
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("save_camera_button")
                ) {
                    Text("Lưu camera")
                }
            }
        }
    }
}
