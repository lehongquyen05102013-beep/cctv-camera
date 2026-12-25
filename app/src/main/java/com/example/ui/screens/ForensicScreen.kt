package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CameraDevice
import com.example.events.EventSeverity
import com.example.events.IncidentChain
import com.example.events.NaturalLanguageSearch
import com.example.events.VmsEvent
import com.example.events.VmsEventType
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
import com.example.ui.theme.TacticalCyanDim
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ForensicScreen(
    events: List<VmsEvent>,
    cameras: List<CameraDevice>,
    canExport: Boolean,
    canEdit: Boolean,
    onOpenCamera: (CameraDevice) -> Unit,
    onExportCsv: (Int) -> Unit,
    onClearEvents: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<VmsEventType?>(null) }
    var selectedCameraId by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val parsed = remember(query) { NaturalLanguageSearch.parseQuery(query) }
    val filtered = remember(events, query, selectedType, selectedCameraId) {
        NaturalLanguageSearch.filterEvents(
            events = events,
            queryText = query,
            selectedType = selectedType,
            selectedCameraId = selectedCameraId,
        )
    }
    val incidents = remember(filtered) {
        NaturalLanguageSearch.correlateIncidents(filtered, windowMs = 60_000L)
    }

    val timeFmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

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
                    text = "Sự kiện & Tìm kiếm thông minh",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${filtered.size}/${events.size} sự kiện cục bộ · ${incidents.size} chuỗi liên cam",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = {
                        if (!canExport) {
                            onMessage("Chế độ Viewer không có quyền xuất báo cáo CSV.")
                            return@IconButton
                        }
                        if (filtered.isEmpty()) {
                            onMessage("Không có sự kiện nào để xuất báo cáo.")
                            return@IconButton
                        }
                        val csv = NaturalLanguageSearch.exportCsvReport(filtered)
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "CCTV Camera - Báo cáo sự kiện (${filtered.size})")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        onExportCsv(filtered.size)
                        context.startActivity(Intent.createChooser(share, "Xuất báo cáo CSV"))
                    },
                    modifier = Modifier.testTag("forensic_export_csv_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Xuất báo cáo sự kiện CSV",
                        tint = if (canExport) TacticalCyan else TextMuted,
                    )
                }
                IconButton(
                    onClick = {
                        if (!canEdit) {
                            onMessage("Cần quyền Quản trị (Admin) để xóa nhật ký sự kiện.")
                        } else if (events.isNotEmpty()) {
                            confirmClear = true
                        }
                    },
                    modifier = Modifier.testTag("forensic_clear_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Xóa lịch sử sự kiện",
                        tint = if (canEdit && events.isNotEmpty()) RecCrimson else TextMuted,
                    )
                }
            }
        }

        // Natural language query input
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("forensic_search_input"),
            placeholder = {
                Text(
                    "Ví dụ: xâm nhập màu đỏ hôm nay, che ống kính 1h",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = TacticalCyan)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Xóa từ khóa")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
        )

        // Parsed intent chips if natural language matched criteria
        if (parsed.types.isNotEmpty() || parsed.colors.isNotEmpty() || parsed.sinceMs != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                parsed.types.forEach { t ->
                    SmallMetaTag(text = t.label, color = TacticalCyan, bg = TacticalCyanDim)
                }
                parsed.colors.forEach { c ->
                    SmallMetaTag(text = "Màu: $c", color = SignalAmber, bg = SignalAmberDim)
                }
                if (parsed.sinceMs != null) {
                    SmallMetaTag(text = "Lọc theo thời gian", color = LiveEmerald, bg = CarbonCardElevated)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Event type filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { selectedType = null },
                    label = { Text("Tất cả loại") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TacticalCyanDim,
                        selectedLabelColor = TacticalCyan,
                    ),
                )
            }
            items(VmsEventType.entries) { type ->
                FilterChip(
                    selected = selectedType == type,
                    onClick = { selectedType = if (selectedType == type) null else type },
                    label = { Text(type.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TacticalCyanDim,
                        selectedLabelColor = TacticalCyan,
                    ),
                )
            }
        }

        // Camera filter chips (when user has cameras)
        if (cameras.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                item {
                    FilterChip(
                        selected = selectedCameraId == null,
                        onClick = { selectedCameraId = null },
                        label = { Text("Mọi camera") },
                    )
                }
                items(cameras, key = { it.id }) { cam ->
                    FilterChip(
                        selected = selectedCameraId == cam.id,
                        onClick = {
                            selectedCameraId = if (selectedCameraId == cam.id) null else cam.id
                        },
                        label = { Text(cam.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.EventNote,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (events.isEmpty()) {
                            "Chưa có sự kiện nào được ghi nhận"
                        } else {
                            "Không có sự kiện khớp bộ lọc hiện tại"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sự kiện thật sẽ tự lưu cục bộ khi mở luồng camera (chuyển động, vượt vạch, mờ, che ống kính, ngắt kết nối hoặc tự khôi phục). Không suy đoán danh tính cá nhân.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("forensic_event_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (incidents.isNotEmpty()) {
                    item {
                        Text(
                            text = "Chuỗi sự kiện liên camera (60s)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TacticalCyan,
                            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                        )
                    }
                    items(incidents.take(5), key = { "chain_${it.id}" }) { chain ->
                        IncidentChainCard(chain = chain, timeFmt = timeFmt)
                    }
                    item {
                        Text(
                            text = "Dòng thời gian sự kiện",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                        )
                    }
                }

                items(filtered, key = { it.id }) { ev ->
                    val camObj = cameras.firstOrNull { it.id == ev.cameraId }
                    EventRowCard(
                        event = ev,
                        formattedTime = timeFmt.format(Date(ev.timestampMs)),
                        onClick = if (camObj != null) {
                            { onOpenCamera(camObj) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Xóa lịch sử sự kiện?") },
            text = { Text("Thao tác này xóa toàn bộ metadata sự kiện đã lưu trên máy. Không thể hoàn tác.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        onClearEvents()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RecCrimson),
                ) {
                    Text("Xóa tất cả")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Hủy") }
            },
        )
    }
}

@Composable
private fun IncidentChainCard(chain: IncidentChain, timeFmt: SimpleDateFormat) {
    Surface(
        color = CarbonCardElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Hub,
                    contentDescription = null,
                    tint = TacticalCyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = chain.summary,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${timeFmt.format(Date(chain.startMs))} → ${timeFmt.format(Date(chain.endMs))} · ${chain.cameraNames.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Text(
                text = "${chain.events.size} sự kiện liên quan được gom tự động",
                style = MaterialTheme.typography.bodySmall,
                color = TacticalCyan,
            )
        }
    }
}

@Composable
private fun EventRowCard(
    event: VmsEvent,
    formattedTime: String,
    onClick: (() -> Unit)?,
) {
    val accent = when (event.severity) {
        EventSeverity.CRITICAL -> RecCrimson
        EventSeverity.WARNING -> SignalAmber
        EventSeverity.INFO -> LiveEmerald
    }
    val dimBg = when (event.severity) {
        EventSeverity.CRITICAL -> RecCrimsonDim
        EventSeverity.WARNING -> SignalAmberDim
        EventSeverity.INFO -> CarbonCardElevated
    }

    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth(),
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = event.type.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = formattedTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${event.cameraName} (${event.brandShort})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TacticalCyan,
                )
                if (event.detail.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = event.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallMetaTag(
                        text = if (event.isPredictive) "Dự báo AI" else "Sự kiện thực",
                        color = if (event.isPredictive) SignalAmber else accent,
                        bg = dimBg,
                    )
                    if (event.dominantColor.isNotBlank()) {
                        SmallMetaTag(
                            text = "Màu: ${event.dominantColor}",
                            color = TextPrimary,
                            bg = CarbonCardElevated,
                        )
                    }
                    if (event.zoneLabel.isNotBlank()) {
                        SmallMetaTag(
                            text = event.zoneLabel,
                            color = TacticalCyan,
                            bg = TacticalCyanDim,
                        )
                    }
                }
            }
            if (event.severity == EventSeverity.CRITICAL) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Cảnh báo nghiêm trọng",
                    tint = RecCrimson,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SmallMetaTag(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
