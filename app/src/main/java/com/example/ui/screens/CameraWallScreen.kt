package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CameraBrand
import com.example.data.CameraDevice
import com.example.data.PtzProtocol
import com.example.data.WallLayoutMode
import com.example.ui.CctvUiState
import com.example.ui.components.RtspPlayerView
import com.example.ui.components.StreamPlaybackState
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.CarbonCardElevated
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TacticalCyanDim
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

// Cap concurrent MediaCodec decoders in dense multi-camera walls to protect RAM & stability
private const val MAX_CONCURRENT_LIVE_DECODERS = 4

@Composable
fun CameraWallScreen(
    state: CctvUiState,
    onOpenScan: () -> Unit,
    onOpenManualAdd: () -> Unit,
    onLayoutChange: (WallLayoutMode) -> Unit,
    onSearchChange: (String) -> Unit,
    onBrandFilterChange: (CameraBrand?) -> Unit,
    onGroupFilterChange: (String?) -> Unit,
    onOpenCamera: (CameraDevice) -> Unit,
    onEditCamera: (CameraDevice) -> Unit,
    onDeleteCamera: (CameraDevice) -> Unit,
    onMoveOrder: (cameraId: String, direction: Int) -> Unit,
    onStreamState: (CameraDevice, Boolean, Boolean) -> Unit,
    onSelfHealStep: (CameraDevice, String) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<CameraDevice?>(null) }

    val filtered = remember(
        state.cameras,
        state.searchQuery,
        state.selectedBrandFilter,
        state.selectedGroupFilter,
    ) {
        val q = state.searchQuery.trim().lowercase()
        state.cameras.filter { cam ->
            val brandOk = state.selectedBrandFilter == null || cam.brand == state.selectedBrandFilter
            val groupOk = state.selectedGroupFilter == null || cam.groupName == state.selectedGroupFilter
            val queryOk = q.isEmpty() ||
                cam.name.lowercase().contains(q) ||
                cam.host.lowercase().contains(q) ||
                cam.groupName.lowercase().contains(q) ||
                cam.brand.displayName.lowercase().contains(q)
            brandOk && groupOk && queryOk
        }
    }

    val presentBrands = remember(state.cameras) { state.cameras.map { it.brand }.distinct() }
    val presentGroups = remember(state.cameras) { state.cameras.map { it.groupName }.distinct() }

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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Surface(
                    color = TacticalCyanDim,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = TacticalCyan,
                        modifier = Modifier.padding(9.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                    )
                    Text(
                        text = "${state.cameras.size}/120 cam · ${state.activeRole.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TacticalCyan,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenScan,
                    modifier = Modifier.testTag("top_scan_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Radar,
                        contentDescription = stringResource(R.string.action_auto_scan),
                        tint = TacticalCyan,
                    )
                }
                IconButton(
                    onClick = onOpenManualAdd,
                    modifier = Modifier.testTag("top_add_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.action_manual_add),
                        tint = TextPrimary,
                    )
                }
            }
        }

        if (!state.hasNetwork && !state.hasLocalLan) {
            Surface(
                color = SignalAmber.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.WifiOff, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.no_internet_banner), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                }
            }
        } else if (!state.hasNetwork && state.hasLocalLan) {
            Surface(
                color = TacticalCyanDim,
                border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Radar, contentDescription = null, tint = TacticalCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.lan_only_banner), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                }
            }
        }

        if (state.cameras.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    color = CarbonCard,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.size(84.dp),
                ) {
                    Icon(Icons.Default.Radar, contentDescription = null, tint = TacticalCyan, modifier = Modifier.padding(22.dp))
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Quét tự động LAN hoặc thêm thủ công 18 hãng từ Axis, Hikvision, Dahua, Hanwha, Bosch, Panasonic, Honeywell, KBVISION, VIGI tới Yoosee.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onOpenScan,
                        colors = ButtonDefaults.buttonColors(containerColor = TacticalCyan, contentColor = SlateBg),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("empty_auto_scan_button"),
                    ) {
                        Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_auto_scan), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenManualAdd,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("empty_manual_add_button"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_manual_add), maxLines = 1)
                    }
                }
            }
        } else {
            // AI Camera Director recommendation banner
            val recCam = state.cameras.firstOrNull { it.id == state.directorRecommendedCamId }
            if (recCam != null && state.directorReason.isNotBlank()) {
                Surface(
                    color = TacticalCyanDim,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, TacticalCyan.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clickable { onOpenCamera(recCam) }
                        .testTag("ai_director_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = TacticalCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI Camera Director (Experimental)", style = MaterialTheme.typography.labelSmall, color = TacticalCyan)
                            Text(state.directorReason, style = MaterialTheme.typography.bodySmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = TacticalCyan, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Search + 1 / 4 / 9 / 16 / List switcher
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("camera_search_input"),
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(WallLayoutMode.entries) { mode ->
                    FilterChip(
                        selected = state.layoutMode == mode,
                        onClick = { onLayoutChange(mode) },
                        label = {
                            Text(
                                text = when (mode) {
                                    WallLayoutMode.SINGLE -> "1 ô"
                                    WallLayoutMode.QUAD_2X2 -> "4 (2×2)"
                                    WallLayoutMode.GRID_3X3 -> "9 (3×3)"
                                    WallLayoutMode.GRID_4X4 -> "16 (4×4)"
                                    WallLayoutMode.LIST -> "Danh sách"
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TacticalCyan,
                            selectedLabelColor = SlateBg,
                        ),
                        modifier = Modifier.testTag("layout_${mode.name.lowercase()}"),
                    )
                }
            }

            if (presentGroups.size > 1 || presentBrands.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (presentGroups.size > 1) {
                        item {
                            FilterChip(
                                selected = state.selectedGroupFilter == null,
                                onClick = { onGroupFilterChange(null) },
                                label = { Text("Tất cả nhóm", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                        items(presentGroups) { g ->
                            FilterChip(
                                selected = state.selectedGroupFilter == g,
                                onClick = { onGroupFilterChange(if (state.selectedGroupFilter == g) null else g) },
                                label = { Text(g, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    items(presentBrands) { brand ->
                        FilterChip(
                            selected = state.selectedBrandFilter == brand,
                            onClick = { onBrandFilterChange(if (state.selectedBrandFilter == brand) null else brand) },
                            label = { Text(brand.shortName, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            when (state.layoutMode) {
                WallLayoutMode.SINGLE -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        listItemsIndexed(filtered, key = { _, cam -> cam.id }) { idx, cam ->
                            WallCameraTile(
                                camera = cam,
                                allowLiveDecoder = idx < MAX_CONCURRENT_LIVE_DECODERS,
                                compact = false,
                                canEdit = state.activeRole.canEdit,
                                onOpen = { onOpenCamera(cam) },
                                onEdit = { onEditCamera(cam) },
                                onDelete = { pendingDelete = cam },
                                onStreamState = { online, stalled -> onStreamState(cam, online, stalled) },
                                onSelfHealStep = { msg -> onSelfHealStep(cam, msg) },
                            )
                        }
                    }
                }

                WallLayoutMode.QUAD_2X2,
                WallLayoutMode.GRID_3X3,
                WallLayoutMode.GRID_4X4,
                -> {
                    val cols = state.layoutMode.maxCols
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(filtered, key = { _, cam -> cam.id }) { idx, cam ->
                            WallCameraTile(
                                camera = cam,
                                allowLiveDecoder = idx < MAX_CONCURRENT_LIVE_DECODERS,
                                compact = true,
                                ultraCompact = cols >= 3,
                                canEdit = state.activeRole.canEdit,
                                onOpen = { onOpenCamera(cam) },
                                onEdit = { onEditCamera(cam) },
                                onDelete = { pendingDelete = cam },
                                onStreamState = { online, stalled -> onStreamState(cam, online, stalled) },
                                onSelfHealStep = { msg -> onSelfHealStep(cam, msg) },
                            )
                        }
                    }
                }

                WallLayoutMode.LIST -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        listItemsIndexed(filtered, key = { _, cam -> cam.id }) { idx, cam ->
                            CameraListRow(
                                camera = cam,
                                canEdit = state.activeRole.canEdit,
                                isFirst = idx == 0,
                                isLast = idx == filtered.lastIndex,
                                healthScore = state.healthMap[cam.id]?.healthScore,
                                onMoveUp = { onMoveOrder(cam.id, -1) },
                                onMoveDown = { onMoveOrder(cam.id, 1) },
                                onOpen = { onOpenCamera(cam) },
                                onEdit = { onEditCamera(cam) },
                                onDelete = { pendingDelete = cam },
                            )
                        }
                    }
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = CarbonCard,
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = { Text(stringResource(R.string.confirm_delete_body, toDelete.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteCamera(toDelete)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.delete), color = RecCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel), color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun WallCameraTile(
    camera: CameraDevice,
    allowLiveDecoder: Boolean,
    compact: Boolean,
    ultraCompact: Boolean = false,
    canEdit: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onStreamState: (Boolean, Boolean) -> Unit,
    onSelfHealStep: (String) -> Unit,
) {
    var streamState by remember { mutableStateOf(StreamPlaybackState.CONNECTING) }
    val streamUrl = if (compact && camera.subStreamUrl.isNotBlank()) camera.subStreamUrl else camera.mainStreamUrl

    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(if (ultraCompact) 8.dp else if (compact) 12.dp else 16.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("camera_card_${camera.id}"),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(CarbonCardElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (allowLiveDecoder) {
                    RtspPlayerView(
                        streamUrl = streamUrl,
                        useTcpTransport = camera.useTcpTransport,
                        muted = true,
                        compactMode = compact,
                        autoHealEnabled = camera.autoHealEnabled,
                        onStateChanged = { st ->
                            streamState = st
                            if (st != StreamPlaybackState.CONNECTING) {
                                onStreamState(st == StreamPlaybackState.LIVE, false)
                            }
                        },
                        onStreamStalled = { onStreamState(true, true) },
                        onSelfHealStep = onSelfHealStep,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(4.dp)) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = TacticalCyan.copy(alpha = 0.7f),
                            modifier = Modifier.size(if (ultraCompact) 18.dp else 26.dp),
                        )
                        if (!ultraCompact) {
                            Text(
                                text = "Chạm để mở luồng",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (!ultraCompact) {
                    Surface(
                        color = GlassOverlay,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val dot = if (!allowLiveDecoder) {
                                TextSecondary
                            } else {
                                when (streamState) {
                                    StreamPlaybackState.LIVE -> LiveEmerald
                                    StreamPlaybackState.CONNECTING -> SignalAmber
                                    StreamPlaybackState.ERROR -> RecCrimson
                                }
                            }
                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dot))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(camera.brand.shortName, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (ultraCompact) 4.dp else 10.dp, vertical = if (ultraCompact) 3.dp else 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = camera.name,
                        style = if (ultraCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!compact) {
                        Text(
                            text = "${camera.groupName} · ${camera.host}:${camera.rtspPort}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
                if (!compact && canEdit) {
                    Row {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit), tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete), tint = RecCrimson, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onOpen) {
                            Icon(Icons.Default.OpenInFull, contentDescription = stringResource(R.string.fullscreen_toggle), tint = TacticalCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraListRow(
    camera: CameraDevice,
    canEdit: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    healthScore: Int?,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = CarbonCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canEdit) {
                Column {
                    IconButton(onClick = onMoveUp, enabled = !isFirst) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "Lên", tint = if (isFirst) TextSecondary.copy(0.3f) else TextSecondary, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onMoveDown, enabled = !isLast) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "Xuống", tint = if (isLast) TextSecondary.copy(0.3f) else TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(camera.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1)
                Text("${camera.groupName} · ${camera.brand.shortName} · ${camera.host}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                val capsText = buildString {
                    append(if (camera.capabilities.resolution.isNotBlank()) camera.capabilities.resolution else "RTSP:${camera.rtspPort}")
                    if (camera.capabilities.codec.isNotBlank()) append(" · ${camera.capabilities.codec}")
                    if (camera.ptzProtocol != PtzProtocol.NONE) append(" · PTZ")
                    if (healthScore != null) append(" · HP $healthScore%")
                }
                Text(capsText, style = MaterialTheme.typography.labelSmall, color = TacticalCyan, maxLines = 1)
            }
            if (canEdit) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit), tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete), tint = RecCrimson, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
