package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CameraDevice
import com.example.digitaltwin.DigitalTwinAnalysis
import com.example.ui.theme.BorderActive
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CarbonCardElevated
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TacticalCyanDim
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DigitalTwinScreen(
    cameras: List<CameraDevice>,
    analysis: DigitalTwinAnalysis,
    canEdit: Boolean,
    onUpdatePlacement: (
        camera: CameraDevice,
        twinX: Float,
        twinY: Float,
        headingDeg: Float,
        fovDeg: Float,
        rangeNorm: Float,
    ) -> Unit,
    onMessage: (String) -> Unit,
) {
    var selectedCamId by remember(cameras) {
        mutableStateOf(cameras.firstOrNull()?.id)
    }
    val selectedCam = cameras.firstOrNull { it.id == selectedCamId } ?: cameras.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        // Header
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = "Bản đồ số 2D (Digital Twin)",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
            )
            Text(
                text = "Chọn camera bên dưới và chạm lên sơ đồ để đặt vị trí, phân tích vùng mù & phối hợp góc nhìn.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }

        // KPI Summary Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TwinStatCard(
                label = "Phủ sóng",
                value = "${String.format("%.0f", analysis.coveragePercent)}%",
                accent = LiveEmerald,
                modifier = Modifier.weight(1f),
            )
            TwinStatCard(
                label = "Giao thoa",
                value = "${String.format("%.0f", analysis.overlapPercent)}%",
                accent = TacticalCyan,
                modifier = Modifier.weight(1f),
            )
            TwinStatCard(
                label = "Đã đặt",
                value = "${analysis.placedCount}/${cameras.size}",
                accent = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            TwinStatCard(
                label = "Vùng mù",
                value = "${analysis.blindSpots.size}",
                accent = if (analysis.blindSpots.size > 160) RecCrimson else SignalAmber,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Camera selector chips
        if (cameras.isEmpty()) {
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Chưa có camera nào để dựng sơ đồ",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Thêm camera thật ở tab Tường cam để đặt lên bản đồ số và phân tích vùng mù.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
            return@Column
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(cameras, key = { it.id }) { cam ->
                val isSelected = cam.id == selectedCam?.id
                val isPlaced = cam.twinX in 0f..1f && cam.twinY in 0f..1f
                FilterChip(
                    selected = isSelected,
                    onClick = { selectedCamId = cam.id },
                    label = {
                        Text(
                            text = if (isPlaced) cam.name else "${cam.name} (Chưa đặt)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Place,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (isPlaced) LiveEmerald else TextMuted,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TacticalCyanDim,
                        selectedLabelColor = TacticalCyan,
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Interactive 2D Floorplan Canvas
        Surface(
            color = CarbonCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, BorderActive),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .aspectRatio(1.1f)
                .testTag("digital_twin_canvas_card"),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val placed = cameras.filter { it.twinX in 0f..1f && it.twinY in 0f..1f }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .pointerInput(selectedCam, canEdit) {
                            detectTapGestures { offset ->
                                val cam = selectedCam ?: return@detectTapGestures
                                if (!canEdit) {
                                    onMessage("Cần quyền Admin để thay đổi vị trí camera trên bản đồ.")
                                    return@detectTapGestures
                                }
                                val nx = (offset.x / size.width.toFloat()).coerceIn(0.03f, 0.97f)
                                val ny = (offset.y / size.height.toFloat()).coerceIn(0.03f, 0.97f)
                                onUpdatePlacement(
                                    cam,
                                    nx,
                                    ny,
                                    cam.twinHeadingDeg,
                                    cam.twinFovDeg,
                                    cam.twinRangeNorm,
                                )
                            }
                        },
                ) {
                    val w = size.width
                    val h = size.height

                    // Subtle blueprint grid
                    val step = 16
                    for (i in 1 until step) {
                        val gx = w * i / step
                        val gy = h * i / step
                        drawLine(
                            color = BorderSubtle.copy(alpha = 0.25f),
                            start = Offset(gx, 0f),
                            end = Offset(gx, h),
                            strokeWidth = 1f,
                        )
                        drawLine(
                            color = BorderSubtle.copy(alpha = 0.25f),
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1f,
                        )
                    }

                    // Blind spot subtle dots (sample to keep clean & fast)
                    analysis.blindSpots.forEachIndexed { index, pt ->
                        if (index % 2 == 0) {
                            drawCircle(
                                color = RecCrimson.copy(alpha = 0.18f),
                                radius = 4f,
                                center = Offset(pt.x * w, pt.y * h),
                            )
                        }
                    }

                    // FOV Coverage cones
                    placed.forEach { cam ->
                        val isSel = cam.id == selectedCam?.id
                        val cx = cam.twinX * w
                        val cy = cam.twinY * h
                        val r = cam.twinRangeNorm * minOf(w, h)
                        val startAngle = cam.twinHeadingDeg - cam.twinFovDeg / 2f
                        val coneColor = if (isSel) TacticalCyan else LiveEmerald
                        drawArc(
                            color = coneColor.copy(alpha = if (isSel) 0.28f else 0.18f),
                            startAngle = startAngle,
                            sweepAngle = cam.twinFovDeg,
                            useCenter = true,
                            topLeft = Offset(cx - r, cy - r),
                            size = Size(r * 2f, r * 2f),
                        )
                        drawArc(
                            color = coneColor.copy(alpha = if (isSel) 0.85f else 0.55f),
                            startAngle = startAngle,
                            sweepAngle = cam.twinFovDeg,
                            useCenter = true,
                            topLeft = Offset(cx - r, cy - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(width = if (isSel) 3f else 2f),
                        )
                    }

                    // Cooperation dashed link lines between overlapping cameras
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    analysis.cooperationLinks.forEach { link ->
                        val a = placed.firstOrNull { it.id == link.cameraAId }
                        val b = placed.firstOrNull { it.id == link.cameraBId }
                        if (a != null && b != null) {
                            drawLine(
                                color = SignalAmber.copy(alpha = 0.85f),
                                start = Offset(a.twinX * w, a.twinY * h),
                                end = Offset(b.twinX * w, b.twinY * h),
                                strokeWidth = 2.5f,
                                pathEffect = dash,
                            )
                        }
                    }

                    // Recommended new placement markers (predictive blind spot solver)
                    analysis.recommendedPoints.forEach { pt ->
                        val pos = Offset(pt.x * w, pt.y * h)
                        drawCircle(
                            color = SignalAmber.copy(alpha = 0.25f),
                            radius = 18f,
                            center = pos,
                        )
                        drawCircle(
                            color = SignalAmber,
                            radius = 14f,
                            center = pos,
                            style = Stroke(width = 2.5f),
                        )
                        drawLine(
                            color = SignalAmber,
                            start = Offset(pos.x - 6f, pos.y),
                            end = Offset(pos.x + 6f, pos.y),
                            strokeWidth = 2.5f,
                        )
                        drawLine(
                            color = SignalAmber,
                            start = Offset(pos.x, pos.y - 6f),
                            end = Offset(pos.x, pos.y + 6f),
                            strokeWidth = 2.5f,
                        )
                    }

                    // Camera node pins
                    placed.forEach { cam ->
                        val isSel = cam.id == selectedCam?.id
                        val pos = Offset(cam.twinX * w, cam.twinY * h)
                        drawCircle(
                            color = if (isSel) TacticalCyan else LiveEmerald,
                            radius = if (isSel) 13f else 10f,
                            center = pos,
                        )
                        drawCircle(
                            color = SlateBg,
                            radius = if (isSel) 5f else 4f,
                            center = pos,
                        )
                    }
                }
            }
        }

        // Legend row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LegendDot(color = TacticalCyan, label = "Đang chọn")
            LegendDot(color = LiveEmerald, label = "Vùng phủ")
            LegendDot(color = SignalAmber, label = "Phối hợp / Đề xuất (+)")
            LegendDot(color = RecCrimson, label = "Vùng mù")
        }

        // Controls for selected camera
        if (selectedCam != null) {
            val isPlaced = selectedCam.twinX in 0f..1f && selectedCam.twinY in 0f..1f
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedCam.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = if (isPlaced) {
                                    "Tọa độ (${String.format("%.2f", selectedCam.twinX)}, ${String.format("%.2f", selectedCam.twinY)}) · Hướng ${selectedCam.twinHeadingDeg.toInt()}°"
                                } else {
                                    "Chạm vào sơ đồ phía trên để đặt vị trí camera"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        if (isPlaced && canEdit) {
                            TextButton(
                                onClick = {
                                    onUpdatePlacement(
                                        selectedCam,
                                        -1f,
                                        -1f,
                                        selectedCam.twinHeadingDeg,
                                        selectedCam.twinFovDeg,
                                        selectedCam.twinRangeNorm,
                                    )
                                },
                            ) {
                                Text("Gỡ khỏi bản đồ", color = RecCrimson)
                            }
                        }
                    }

                    if (isPlaced) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TwinSliderRow(
                            label = "Hướng xoay (Heading): ${selectedCam.twinHeadingDeg.toInt()}°",
                            value = selectedCam.twinHeadingDeg,
                            valueRange = 0f..359f,
                            enabled = canEdit,
                            onChange = {
                                onUpdatePlacement(
                                    selectedCam,
                                    selectedCam.twinX,
                                    selectedCam.twinY,
                                    it,
                                    selectedCam.twinFovDeg,
                                    selectedCam.twinRangeNorm,
                                )
                            },
                        )
                        TwinSliderRow(
                            label = "Góc mở ống kính (FOV): ${selectedCam.twinFovDeg.toInt()}°",
                            value = selectedCam.twinFovDeg,
                            valueRange = 25f..150f,
                            enabled = canEdit,
                            onChange = {
                                onUpdatePlacement(
                                    selectedCam,
                                    selectedCam.twinX,
                                    selectedCam.twinY,
                                    selectedCam.twinHeadingDeg,
                                    it,
                                    selectedCam.twinRangeNorm,
                                )
                            },
                        )
                        TwinSliderRow(
                            label = "Tầm quan sát: ${(selectedCam.twinRangeNorm * 100).toInt()}%",
                            value = selectedCam.twinRangeNorm,
                            valueRange = 0.12f..0.70f,
                            enabled = canEdit,
                            onChange = {
                                onUpdatePlacement(
                                    selectedCam,
                                    selectedCam.twinX,
                                    selectedCam.twinY,
                                    selectedCam.twinHeadingDeg,
                                    selectedCam.twinFovDeg,
                                    it,
                                )
                            },
                        )
                    }
                }
            }
        }

        // Cooperation Links & Blind Spot Recommendations
        Spacer(modifier = Modifier.height(12.dp))
        if (analysis.cooperationLinks.isNotEmpty()) {
            Surface(
                color = CarbonCardElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Hub,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Mạng lưới phối hợp góc nhìn (${analysis.cooperationLinks.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    analysis.cooperationLinks.forEach { link ->
                        Text(
                            text = "• ${link.cameraAName} ↔ ${link.cameraBName} (giao thoa ${link.sharedCells} ô lưới)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (analysis.recommendedPoints.isNotEmpty()) {
            Surface(
                color = CarbonCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Đề xuất vị trí lắp thêm camera",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    analysis.recommendedPoints.forEachIndexed { idx, pt ->
                        Text(
                            text = "Điểm #${idx + 1}: tọa độ (${String.format("%.2f", pt.x)}, ${String.format("%.2f", pt.y)}) — mật độ vùng mù cao nhất.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TwinStatCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TwinSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = TacticalCyan,
                activeTrackColor = TacticalCyan,
            ),
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(color),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}
