package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CameraDevice
import com.example.data.PtzPreset
import com.example.data.PtzProtocol
import com.example.media.SnapshotStore
import com.example.ui.components.PtzControlPad
import com.example.ui.components.RtspPlayerView
import com.example.ui.components.SnapshotGrabber
import com.example.ui.components.StreamPlaybackState
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CarbonCard
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vision.EdgeVisionEngine
import com.example.vision.VisionFrameMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LiveCameraScreen(
    camera: CameraDevice,
    canEdit: Boolean,
    canOperatePtz: Boolean,
    isPatrolRunning: Boolean,
    ptzStatus: String,
    ptzStatusSuccess: Boolean?,
    presets: List<PtzPreset>,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleTransport: () -> Unit,
    onMovePtz: (pan: Float, tilt: Float, zoom: Float) -> Unit,
    onStopPtz: () -> Unit,
    onHome: () -> Unit,
    onSetAutoReturn: (Int) -> Unit,
    onTogglePatrol: () -> Unit,
    onRefreshPresets: () -> Unit,
    onGotoPreset: (PtzPreset) -> Unit,
    onSavePreset: (String) -> Unit,
    onStreamState: (Boolean, Boolean) -> Unit,
    onSelfHealStep: (String) -> Unit,
    onVisionMetrics: (VisionFrameMetrics) -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var useSubStream by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var edgeAiEnabled by remember { mutableStateOf(true) }
    var playbackState by remember { mutableStateOf(StreamPlaybackState.CONNECTING) }
    var latestVision by remember { mutableStateOf<VisionFrameMetrics?>(null) }

    val snapshotGrabber = remember { SnapshotGrabber() }
    val visionEngine = remember(camera.id) { EdgeVisionEngine() }

    val snapshotOkMsg = stringResource(R.string.snapshot_saved)
    val snapshotErrMsg = stringResource(R.string.snapshot_error)

    val activeStreamUrl = if (useSubStream && camera.subStreamUrl.isNotBlank()) {
        camera.subStreamUrl
    } else {
        camera.mainStreamUrl
    }

    // Real on-device Edge Computer Vision sampling loop (zero cloud, zero fake boxes!)
    LaunchedEffect(edgeAiEnabled, playbackState, camera.id) {
        if (!edgeAiEnabled || playbackState != StreamPlaybackState.LIVE) {
            return@LaunchedEffect
        }
        visionEngine.reset()
        while (isActive) {
            val bmp = snapshotGrabber.grabBitmap()
            if (bmp != null) {
                val metrics = withContext(Dispatchers.Default) {
                    try {
                        visionEngine.analyze(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
                latestVision = metrics
                onVisionMetrics(metrics)
            }
            delay(650L)
        }
    }

    val takeSnapshot: () -> Unit = {
        val bmp = snapshotGrabber.grabBitmap()
        if (bmp == null) {
            onMessage(snapshotErrMsg)
        } else {
            scope.launch {
                val ok = SnapshotStore.saveSnapshot(context, camera.name, bmp)
                bmp.recycle()
                onMessage(if (ok) snapshotOkMsg else snapshotErrMsg)
            }
        }
    }

    BackHandler {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            onBack()
        }
    }

    @Composable
    fun PlayerWithOverlay(modifier: Modifier) {
        Box(modifier = modifier) {
            RtspPlayerView(
                streamUrl = activeStreamUrl,
                useTcpTransport = camera.useTcpTransport,
                muted = muted,
                enablePinchZoom = true,
                autoHealEnabled = camera.autoHealEnabled,
                snapshotGrabber = snapshotGrabber,
                onStateChanged = { st ->
                    playbackState = st
                    if (st != StreamPlaybackState.CONNECTING) {
                        onStreamState(st == StreamPlaybackState.LIVE, false)
                    }
                },
                onStreamStalled = { onStreamState(true, true) },
                onSelfHealStep = onSelfHealStep,
                modifier = Modifier.fillMaxSize(),
            )
            if (edgeAiEnabled && playbackState == StreamPlaybackState.LIVE) {
                EdgeVisionOverlay(
                    metrics = latestVision,
                    tripwireY = visionEngine.tripwireY,
                    zone = visionEngine.intrusionZone,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (isFullscreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            PlayerWithOverlay(modifier = Modifier.fillMaxSize())
            Surface(
                color = GlassOverlay,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(14.dp),
            ) {
                Row {
                    IconButton(onClick = { edgeAiEnabled = !edgeAiEnabled }) {
                        Icon(Icons.Default.Psychology, contentDescription = "Edge AI", tint = if (edgeAiEnabled) LiveEmerald else TextSecondary)
                    }
                    IconButton(onClick = takeSnapshot) {
                        Icon(Icons.Default.CameraAlt, contentDescription = stringResource(R.string.snapshot_action), tint = TextPrimary)
                    }
                    IconButton(onClick = { muted = !muted }) {
                        Icon(
                            imageVector = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(R.string.audio_toggle),
                            tint = TextPrimary,
                        )
                    }
                    IconButton(onClick = { isFullscreen = false }) {
                        Icon(Icons.Default.FullscreenExit, contentDescription = stringResource(R.string.fullscreen_toggle), tint = TacticalCyan)
                    }
                }
            }
        }
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val isWide = maxWidth >= 600.dp

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.weight(1.3f).fillMaxHeight()) {
                    LiveTopBar(camera, playbackState, canEdit, onBack, onEdit)
                    PlayerWithOverlay(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    StreamControlsRow(
                        camera = camera,
                        useSubStream = useSubStream,
                        muted = muted,
                        edgeAiEnabled = edgeAiEnabled,
                        onToggleSub = { useSubStream = !useSubStream },
                        onToggleTransport = onToggleTransport,
                        onToggleEdgeAi = { edgeAiEnabled = !edgeAiEnabled },
                        onToggleMute = { muted = !muted },
                        onSnapshot = takeSnapshot,
                        onFullscreen = { isFullscreen = true },
                    )
                }

                Surface(
                    color = CarbonCard,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.weight(0.9f).fillMaxHeight(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        PtzControlPad(
                            ptzEnabled = camera.ptzProtocol != PtzProtocol.NONE,
                            canOperatePtz = canOperatePtz,
                            autoReturnHomeSec = camera.autoReturnHomeSec,
                            isPatrolRunning = isPatrolRunning,
                            statusText = ptzStatus,
                            statusSuccess = ptzStatusSuccess,
                            presets = presets,
                            onMove = onMovePtz,
                            onStop = onStopPtz,
                            onHome = onHome,
                            onSetAutoReturn = onSetAutoReturn,
                            onTogglePatrol = onTogglePatrol,
                            onRefreshPresets = onRefreshPresets,
                            onGotoPreset = onGotoPreset,
                            onSavePreset = onSavePreset,
                        )
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                LiveTopBar(camera, playbackState, canEdit, onBack, onEdit)
                PlayerWithOverlay(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                )
                StreamControlsRow(
                    camera = camera,
                    useSubStream = useSubStream,
                    muted = muted,
                    edgeAiEnabled = edgeAiEnabled,
                    onToggleSub = { useSubStream = !useSubStream },
                    onToggleTransport = onToggleTransport,
                    onToggleEdgeAi = { edgeAiEnabled = !edgeAiEnabled },
                    onToggleMute = { muted = !muted },
                    onSnapshot = takeSnapshot,
                    onFullscreen = { isFullscreen = true },
                )
                // Compact real Edge CV telemetry strip
                val m = latestVision
                if (edgeAiEnabled && m != null) {
                    Surface(
                        color = CarbonCard,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Motion ${String.format("%.1f", m.motionPercent)}%" +
                                    if (m.dominantColorName.isNotBlank()) " · ${m.dominantColorName}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (m.hasMotion) SignalAmber else TextSecondary,
                            )
                            Text(
                                text = "Nét ${m.sharpnessScore.toInt()} · ${m.analysisTimeMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    m.isTamperedOrOccluded || m.isBlurred -> RecCrimson
                                    else -> LiveEmerald
                                },
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    PtzControlPad(
                        ptzEnabled = camera.ptzProtocol != PtzProtocol.NONE,
                        canOperatePtz = canOperatePtz,
                        autoReturnHomeSec = camera.autoReturnHomeSec,
                        isPatrolRunning = isPatrolRunning,
                        statusText = ptzStatus,
                        statusSuccess = ptzStatusSuccess,
                        presets = presets,
                        onMove = onMovePtz,
                        onStop = onStopPtz,
                        onHome = onHome,
                        onSetAutoReturn = onSetAutoReturn,
                        onTogglePatrol = onTogglePatrol,
                        onRefreshPresets = onRefreshPresets,
                        onGotoPreset = onGotoPreset,
                        onSavePreset = onSavePreset,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun EdgeVisionOverlay(
    metrics: VisionFrameMetrics?,
    tripwireY: Float,
    zone: com.example.vision.NormalizedRect,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)

        // Intrusion Zone rectangle
        drawRect(
            color = TacticalCyan.copy(alpha = if (metrics?.intrusionActive == true) 0.7f else 0.28f),
            topLeft = Offset(zone.left * w, zone.top * h),
            size = Size((zone.right - zone.left) * w, (zone.bottom - zone.top) * h),
            style = Stroke(width = 2f, pathEffect = dash),
        )

        // Virtual Tripwire Line
        drawLine(
            color = if (metrics?.lineCrossed == true) RecCrimson else SignalAmber.copy(alpha = 0.6f),
            start = Offset(0f, tripwireY * h),
            end = Offset(w, tripwireY * h),
            strokeWidth = if (metrics?.lineCrossed == true) 4f else 2f,
            pathEffect = dash,
        )

        // Real detected motion bounding box
        val box = metrics?.motionBox
        if (box != null) {
            drawRect(
                color = if (metrics.intrusionActive) RecCrimson else LiveEmerald,
                topLeft = Offset(box.left * w, box.top * h),
                size = Size((box.right - box.left) * w, (box.bottom - box.top) * h),
                style = Stroke(width = 3.5f),
            )
        }
    }
}

@Composable
private fun LiveTopBar(
    camera: CameraDevice,
    playbackState: StreamPlaybackState,
    canEdit: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    val dotColor = when (playbackState) {
        StreamPlaybackState.LIVE -> LiveEmerald
        StreamPlaybackState.CONNECTING -> SignalAmber
        StreamPlaybackState.ERROR -> RecCrimson
    }
    val statusLabel = when (playbackState) {
        StreamPlaybackState.LIVE -> stringResource(R.string.stream_live)
        StreamPlaybackState.CONNECTING -> "CONNECT"
        StreamPlaybackState.ERROR -> "OFFLINE"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("live_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = TextPrimary)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(camera.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${camera.brand.shortName} · ${camera.groupName} · ${camera.host}", style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
        }
        Surface(
            color = CarbonCard,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, dotColor.copy(alpha = 0.55f)),
        ) {
            Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                Spacer(modifier = Modifier.width(6.dp))
                Text(statusLabel, style = MaterialTheme.typography.labelSmall, color = dotColor)
            }
        }
        if (canEdit) {
            IconButton(onClick = onEdit, modifier = Modifier.testTag("live_edit_button")) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit), tint = TextPrimary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun StreamControlsRow(
    camera: CameraDevice,
    useSubStream: Boolean,
    muted: Boolean,
    edgeAiEnabled: Boolean,
    onToggleSub: () -> Unit,
    onToggleTransport: () -> Unit,
    onToggleEdgeAi: () -> Unit,
    onToggleMute: () -> Unit,
    onSnapshot: () -> Unit,
    onFullscreen: () -> Unit,
) {
    Surface(
        color = CarbonCard,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = !useSubStream,
                    onClick = { if (useSubStream) onToggleSub() },
                    label = { Text("HD", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TacticalCyan, selectedLabelColor = SlateBg),
                )
                FilterChip(
                    selected = useSubStream,
                    onClick = { if (!useSubStream) onToggleSub() },
                    label = { Text("SD", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TacticalCyan, selectedLabelColor = SlateBg),
                )
                FilterChip(
                    selected = camera.useTcpTransport,
                    onClick = onToggleTransport,
                    label = { Text(if (camera.useTcpTransport) "TCP" else "UDP", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = TacticalCyan.copy(alpha = 0.25f), selectedLabelColor = TacticalCyan),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleEdgeAi, modifier = Modifier.testTag("stream_ai_toggle")) {
                    Icon(Icons.Default.Psychology, contentDescription = "Edge AI", tint = if (edgeAiEnabled) LiveEmerald else TextSecondary, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onToggleMute, modifier = Modifier.testTag("stream_mute_button")) {
                    Icon(
                        imageVector = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(R.string.audio_toggle),
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onSnapshot, modifier = Modifier.testTag("stream_snapshot_button")) {
                    Icon(Icons.Default.CameraAlt, contentDescription = stringResource(R.string.snapshot_action), tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onFullscreen, modifier = Modifier.testTag("stream_fullscreen_button")) {
                    Icon(Icons.Default.Fullscreen, contentDescription = stringResource(R.string.fullscreen_toggle), tint = TacticalCyan, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
