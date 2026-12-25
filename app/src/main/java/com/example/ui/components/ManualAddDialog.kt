package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CameraBrand
import com.example.data.CameraCapabilities
import com.example.data.CameraDevice
import com.example.data.CameraUrlBuilder
import com.example.data.DiscoveredCamera
import com.example.data.OnvifProbeResult
import com.example.data.PtzProtocol
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CarbonCardElevated
import com.example.ui.theme.DividerHairline
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualAddSheet(
    editingCamera: CameraDevice?,
    prefillDiscovered: DiscoveredCamera?,
    isProbingOnvif: Boolean,
    probeResult: OnvifProbeResult?,
    onProbeOnvif: (CameraDevice) -> Unit,
    onSave: (CameraDevice) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val initialBrand = editingCamera?.brand ?: prefillDiscovered?.detectedBrand ?: CameraBrand.HIKVISION
    var name by remember {
        mutableStateOf(
            editingCamera?.name ?: prefillDiscovered?.label?.ifBlank { initialBrand.displayName } ?: "",
        )
    }
    var brand by remember { mutableStateOf(initialBrand) }
    var groupName by remember { mutableStateOf(editingCamera?.groupName ?: "Mặc định") }
    var host by remember { mutableStateOf(editingCamera?.host ?: prefillDiscovered?.host ?: "") }
    var onvifPortText by remember {
        mutableStateOf(
            (editingCamera?.onvifPort ?: prefillDiscovered?.onvifPort ?: initialBrand.defaultOnvifPort).toString(),
        )
    }
    var rtspPortText by remember {
        mutableStateOf(
            (editingCamera?.rtspPort ?: prefillDiscovered?.rtspPort ?: initialBrand.defaultRtspPort).toString(),
        )
    }
    var channelText by remember { mutableStateOf((editingCamera?.channel ?: 1).toString()) }
    var username by remember { mutableStateOf(editingCamera?.username ?: initialBrand.defaultUsername) }
    var password by remember { mutableStateOf(editingCamera?.password ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }
    var ptzProtocol by remember { mutableStateOf(editingCamera?.ptzProtocol ?: PtzProtocol.AUTO) }
    var mainUrl by remember { mutableStateOf(editingCamera?.mainStreamUrl ?: "") }
    var subUrl by remember { mutableStateOf(editingCamera?.subStreamUrl ?: "") }
    var useTcp by remember { mutableStateOf(editingCamera?.useTcpTransport ?: true) }
    var autoHeal by remember { mutableStateOf(editingCamera?.autoHealEnabled ?: true) }
    var detectedCaps by remember { mutableStateOf(editingCamera?.capabilities ?: CameraCapabilities()) }

    var onvifMediaUrl by remember { mutableStateOf(editingCamera?.onvifMediaUrl ?: "") }
    var onvifPtzUrl by remember { mutableStateOf(editingCamera?.onvifPtzUrl ?: "") }
    var onvifProfileToken by remember { mutableStateOf(editingCamera?.onvifProfileToken ?: "") }
    var manufacturerInfo by remember { mutableStateOf(editingCamera?.manufacturerInfo ?: "") }
    var modelInfo by remember { mutableStateOf(editingCamera?.modelInfo ?: "") }

    var brandExpanded by remember { mutableStateOf(false) }
    var ptzExpanded by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    // Apply live ONVIF probe results automatically when successful
    LaunchedEffect(probeResult) {
        if (probeResult != null && probeResult.success) {
            onvifMediaUrl = probeResult.mediaUrl
            onvifPtzUrl = probeResult.ptzUrl
            onvifProfileToken = probeResult.profileToken
            manufacturerInfo = probeResult.manufacturer
            modelInfo = probeResult.model
            detectedCaps = CameraCapabilities(
                resolution = probeResult.resolution,
                codec = probeResult.codec,
                fps = probeResult.fps,
                hasAudio = probeResult.hasAudio,
                hasPtz = probeResult.hasPtz,
                hasAnalytics = probeResult.hasAnalytics,
                hasEvents = probeResult.hasEvents,
                onvifProfiles = probeResult.profileCount,
                firmware = probeResult.firmware,
            )
            if (probeResult.mainRtspUrl.isNotBlank()) mainUrl = probeResult.mainRtspUrl
            if (probeResult.subRtspUrl.isNotBlank()) subUrl = probeResult.subRtspUrl
            if (name.isBlank() && probeResult.model.isNotBlank()) {
                name = "${probeResult.manufacturer} ${probeResult.model}".trim()
            }
            val detected = CameraUrlBuilder.guessBrandFromText("${probeResult.manufacturer} ${probeResult.model}")
            if (detected != CameraBrand.GENERIC) {
                brand = detected
            }
        }
    }

    val buildDraft: () -> CameraDevice = {
        val oPort = onvifPortText.toIntOrNull()?.coerceIn(1, 65535) ?: brand.defaultOnvifPort
        val rPort = rtspPortText.toIntOrNull()?.coerceIn(1, 65535) ?: brand.defaultRtspPort
        val ch = channelText.toIntOrNull()?.coerceIn(1, 64) ?: 1
        val resolvedMain = mainUrl.trim().ifBlank {
            if (host.isNotBlank()) {
                CameraUrlBuilder.buildStreamUrl(brand, host, rPort, username.trim(), password, ch, isSubStream = false)
            } else {
                ""
            }
        }
        val resolvedSub = subUrl.trim().ifBlank {
            if (host.isNotBlank()) {
                CameraUrlBuilder.buildStreamUrl(brand, host, rPort, username.trim(), password, ch, isSubStream = true)
            } else {
                ""
            }
        }
        CameraDevice(
            id = editingCamera?.id ?: java.util.UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "${brand.shortName} ${host.trim()}" },
            groupName = groupName.trim().ifBlank { "Mặc định" },
            brand = brand,
            host = host.trim(),
            onvifPort = oPort,
            rtspPort = rPort,
            username = username.trim(),
            password = password,
            channel = ch,
            ptzProtocol = ptzProtocol,
            mainStreamUrl = resolvedMain,
            subStreamUrl = resolvedSub,
            useTcpTransport = useTcp,
            autoHealEnabled = autoHeal,
            autoReturnHomeSec = editingCamera?.autoReturnHomeSec ?: 0,
            onvifMediaUrl = onvifMediaUrl,
            onvifPtzUrl = onvifPtzUrl,
            onvifProfileToken = onvifProfileToken,
            manufacturerInfo = manufacturerInfo,
            modelInfo = modelInfo,
            capabilities = detectedCaps,
            sortOrder = editingCamera?.sortOrder ?: 0,
            twinX = editingCamera?.twinX ?: -1f,
            twinY = editingCamera?.twinY ?: -1f,
            twinHeadingDeg = editingCamera?.twinHeadingDeg ?: 0f,
            twinFovDeg = editingCamera?.twinFovDeg ?: 75f,
            twinRangeNorm = editingCamera?.twinRangeNorm ?: 0.28f,
        )
    }

    val hostErrorMsg = stringResource(R.string.error_host_required)
    val urlErrorMsg = stringResource(R.string.error_rtsp_invalid)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonCard,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        if (editingCamera != null) R.string.edit_dialog_title else R.string.add_dialog_title,
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("add_dialog_close"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = TextSecondary,
                    )
                }
            }

            // Brand Selector
            ExposedDropdownMenuBox(
                expanded = brandExpanded,
                onExpandedChange = { brandExpanded = it },
            ) {
                OutlinedTextField(
                    value = brand.displayName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.label_brand)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = brandExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .testTag("brand_dropdown"),
                )
                ExposedDropdownMenu(
                    expanded = brandExpanded,
                    onDismissRequest = { brandExpanded = false },
                    containerColor = CarbonCardElevated,
                ) {
                    CameraBrand.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(option.displayName, color = TextPrimary)
                                    Text(
                                        "ONVIF:${option.defaultOnvifPort} · RTSP:${option.defaultRtspPort}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                    )
                                }
                            },
                            onClick = {
                                brand = option
                                onvifPortText = option.defaultOnvifPort.toString()
                                rtspPortText = option.defaultRtspPort.toString()
                                if (editingCamera == null) {
                                    username = option.defaultUsername
                                }
                                if (host.isNotBlank()) {
                                    val rPort = option.defaultRtspPort
                                    val ch = channelText.toIntOrNull() ?: 1
                                    mainUrl = CameraUrlBuilder.buildStreamUrl(option, host, rPort, username.trim(), password, ch, false)
                                    subUrl = CameraUrlBuilder.buildStreamUrl(option, host, rPort, username.trim(), password, ch, true)
                                }
                                brandExpanded = false
                            },
                        )
                    }
                }
            }

            // Brand tip
            Surface(
                color = SlateBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = brand.setupHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(10.dp),
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.label_name)) },
                placeholder = { Text("${brand.shortName} Cổng trước") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_name_input"),
            )

            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it },
                label = { Text("Nhóm / Khu vực (VD: Cổng, Kho, Tầng 1)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_group_input"),
            )

            OutlinedTextField(
                value = host,
                onValueChange = {
                    host = it
                    validationError = null
                },
                label = { Text(stringResource(R.string.label_host)) },
                placeholder = { Text("192.168.1.100 hoặc cam.domain.com") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_host_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = onvifPortText,
                    onValueChange = { onvifPortText = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.label_onvif_port)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("camera_onvif_port_input"),
                )
                OutlinedTextField(
                    value = rtspPortText,
                    onValueChange = { rtspPortText = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.label_rtsp_port)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("camera_rtsp_port_input"),
                )
                OutlinedTextField(
                    value = channelText,
                    onValueChange = { channelText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.label_channel)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .weight(0.75f)
                        .testTag("camera_channel_input"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.label_username)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("camera_username_input"),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.label_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Hiện/Ẩn mật khẩu",
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("camera_password_input"),
                )
            }

            // Probe ONVIF & Autofill URL buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (host.isBlank()) {
                            validationError = hostErrorMsg
                        } else {
                            validationError = null
                            onProbeOnvif(buildDraft())
                        }
                    },
                    enabled = !isProbingOnvif,
                    border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("probe_onvif_button"),
                ) {
                    if (isProbingOnvif) {
                        CircularProgressIndicator(
                            color = TacticalCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.NetworkCheck,
                            contentDescription = null,
                            tint = TacticalCyan,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.btn_test_onvif),
                        style = MaterialTheme.typography.labelMedium,
                        color = TacticalCyan,
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (host.isBlank()) {
                            validationError = hostErrorMsg
                        } else {
                            val rPort = rtspPortText.toIntOrNull() ?: brand.defaultRtspPort
                            val ch = channelText.toIntOrNull() ?: 1
                            mainUrl = CameraUrlBuilder.buildStreamUrl(brand, host, rPort, username.trim(), password, ch, false)
                            subUrl = CameraUrlBuilder.buildStreamUrl(brand, host, rPort, username.trim(), password, ch, true)
                            validationError = null
                        }
                    },
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("autofill_url_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.btn_autofill_url),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }

            if (probeResult != null) {
                Surface(
                    color = if (probeResult.success) LiveEmerald.copy(alpha = 0.14f) else RecCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (probeResult.success) LiveEmerald.copy(alpha = 0.5f) else RecCrimson.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (probeResult.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (probeResult.success) LiveEmerald else RecCrimson,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (probeResult.success) {
                                stringResource(R.string.onvif_probe_ok, probeResult.message, probeResult.profileCount)
                            } else {
                                probeResult.message
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                    }
                }
            }

            HorizontalDivider(color = DividerHairline)

            // PTZ Protocol Selector
            ExposedDropdownMenuBox(
                expanded = ptzExpanded,
                onExpandedChange = { ptzExpanded = it },
            ) {
                OutlinedTextField(
                    value = ptzProtocol.label,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.label_ptz_protocol)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = ptzExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .testTag("ptz_protocol_dropdown"),
                )
                ExposedDropdownMenu(
                    expanded = ptzExpanded,
                    onDismissRequest = { ptzExpanded = false },
                    containerColor = CarbonCardElevated,
                ) {
                    PtzProtocol.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label, color = TextPrimary) },
                            onClick = {
                                ptzProtocol = option
                                ptzExpanded = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = mainUrl,
                onValueChange = {
                    mainUrl = it
                    validationError = null
                },
                label = { Text(stringResource(R.string.label_rtsp_main)) },
                placeholder = { Text("rtsp://user:pass@ip:554/...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_main_url_input"),
            )

            OutlinedTextField(
                value = subUrl,
                onValueChange = { subUrl = it },
                label = { Text(stringResource(R.string.label_rtsp_sub)) },
                placeholder = { Text("rtsp://user:pass@ip:554/...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_sub_url_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.label_transport_tcp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = useTcp,
                    onCheckedChange = { useTcp = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = SlateBg,
                        checkedTrackColor = TacticalCyan,
                    ),
                    modifier = Modifier.testTag("tcp_transport_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Tự khôi phục luồng khi mất kết nối (Self-Healing)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = autoHeal,
                    onCheckedChange = { autoHeal = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = SlateBg,
                        checkedTrackColor = LiveEmerald,
                    ),
                    modifier = Modifier.testTag("auto_heal_switch"),
                )
            }

            if (validationError != null) {
                Text(
                    text = validationError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = RecCrimson,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = {
                    val draft = buildDraft()
                    if (!CameraUrlBuilder.isValidHost(draft.host) && !CameraUrlBuilder.isValidStreamUrl(draft.mainStreamUrl)) {
                        validationError = hostErrorMsg
                        return@Button
                    }
                    if (!CameraUrlBuilder.isValidStreamUrl(draft.mainStreamUrl)) {
                        validationError = urlErrorMsg
                        return@Button
                    }
                    onSave(draft)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = TacticalCyan,
                    contentColor = SlateBg,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_camera_button"),
            ) {
                Text(
                    text = stringResource(R.string.save),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}
