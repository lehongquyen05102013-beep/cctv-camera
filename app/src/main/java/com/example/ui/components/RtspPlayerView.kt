package com.example.ui.components

import android.graphics.Bitmap
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.R
import com.example.ui.theme.RecCrimson
import com.example.ui.theme.SlateBg
import com.example.ui.theme.TacticalCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

enum class StreamPlaybackState {
    CONNECTING,
    LIVE,
    ERROR,
}

class SnapshotGrabber {
    internal var textureView: TextureView? = null

    fun grabBitmap(): Bitmap? {
        return try {
            textureView?.bitmap
        } catch (_: Exception) {
            null
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun RtspPlayerView(
    streamUrl: String,
    useTcpTransport: Boolean,
    muted: Boolean,
    enablePinchZoom: Boolean = false,
    compactMode: Boolean = false,
    autoHealEnabled: Boolean = true,
    snapshotGrabber: SnapshotGrabber? = null,
    onStateChanged: (StreamPlaybackState) -> Unit = {},
    onStreamStalled: () -> Unit = {},
    onSelfHealStep: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var playbackState by remember { mutableStateOf(StreamPlaybackState.CONNECTING) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryCounter by remember { mutableIntStateOf(0) }
    var healAttempt by remember { mutableIntStateOf(0) }
    var effectiveTcp by remember(useTcpTransport) { mutableStateOf(useTcpTransport) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(700, 3200, 350, 700)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
            }
    }

    LaunchedEffect(muted, exoPlayer) {
        exoPlayer.volume = if (muted) 0f else 1f
    }

    LaunchedEffect(streamUrl, effectiveTcp, retryCounter) {
        if (streamUrl.isBlank()) {
            playbackState = StreamPlaybackState.ERROR
            errorMessage = "URL luồng trống"
            onStateChanged(StreamPlaybackState.ERROR)
            return@LaunchedEffect
        }
        playbackState = StreamPlaybackState.CONNECTING
        errorMessage = null
        onStateChanged(StreamPlaybackState.CONNECTING)
        try {
            val mediaItem = MediaItem.fromUri(streamUrl)
            val source = when {
                streamUrl.startsWith("rtsp://", ignoreCase = true) ||
                    streamUrl.startsWith("rtsps://", ignoreCase = true) -> {
                    val host = com.example.network.LocalNetworkHelper.extractHostFromUrl(streamUrl)
                    val lanFactory = com.example.network.LocalNetworkHelper.socketFactoryForHost(host)
                    val rtspFactory = RtspMediaSource.Factory()
                        .setForceUseRtpTcp(effectiveTcp)
                        .setTimeoutMs(6500L)
                    if (lanFactory != null) {
                        rtspFactory.setSocketFactory(lanFactory)
                    }
                    rtspFactory.createMediaSource(mediaItem)
                }

                streamUrl.contains(".m3u8", ignoreCase = true) -> {
                    val dataSourceFactory = DefaultHttpDataSource.Factory()
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(6000)
                        .setReadTimeoutMs(6000)
                    HlsMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(mediaItem)
                }

                else -> {
                    DefaultMediaSourceFactory(context).createMediaSource(mediaItem)
                }
            }
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (e: Exception) {
            playbackState = StreamPlaybackState.ERROR
            errorMessage = e.localizedMessage ?: "Lỗi khởi tạo luồng"
            onStateChanged(StreamPlaybackState.ERROR)
        }
    }

    // Safe Self-Healing recovery loop with exponential backoff & TCP/UDP fallback
    LaunchedEffect(playbackState, autoHealEnabled) {
        if (playbackState == StreamPlaybackState.LIVE) {
            healAttempt = 0
        } else if (playbackState == StreamPlaybackState.ERROR && autoHealEnabled && streamUrl.isNotBlank() && healAttempt < 3) {
            val attempt = healAttempt + 1
            val backoffMs = (2500L * attempt).coerceAtMost(8000L)
            delay(backoffMs)
            healAttempt = attempt
            if (attempt == 2 && streamUrl.startsWith("rtsp://", ignoreCase = true)) {
                effectiveTcp = !effectiveTcp
                onSelfHealStep("Thử lại lần $attempt (tự chuyển RTSP sang ${if (effectiveTcp) "TCP" else "UDP"})")
            } else {
                onSelfHealStep("Tự kết nối lại lần $attempt")
            }
            retryCounter++
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        playbackState = StreamPlaybackState.LIVE
                        errorMessage = null
                        onStateChanged(StreamPlaybackState.LIVE)
                    }

                    Player.STATE_BUFFERING -> {
                        if (playbackState == StreamPlaybackState.LIVE) {
                            onStreamStalled()
                        }
                        playbackState = StreamPlaybackState.CONNECTING
                        onStateChanged(StreamPlaybackState.CONNECTING)
                    }

                    Player.STATE_ENDED -> {
                        playbackState = StreamPlaybackState.ERROR
                        errorMessage = "Luồng đã ngắt"
                        onStateChanged(StreamPlaybackState.ERROR)
                    }

                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackState = StreamPlaybackState.ERROR
                errorMessage = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Không kết nối được tới camera"
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Hết thời gian chờ (Timeout)"
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                    -> "Định dạng luồng không hỗ trợ"
                    else -> error.localizedMessage ?: "Lỗi phát luồng RTSP"
                }
                onStateChanged(StreamPlaybackState.ERROR)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            snapshotGrabber?.textureView = null
            exoPlayer.release()
        }
    }

    val gestureModifier = if (enablePinchZoom) {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                zoomScale = newScale
                if (newScale <= 1.01f) {
                    offsetX = 0f
                    offsetY = 0f
                } else {
                    val maxX = (size.width * (newScale - 1f)) / 2f
                    val maxY = (size.height * (newScale - 1f)) / 2f
                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                    offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .clipToBounds()
            .then(gestureModifier),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    exoPlayer.setVideoTextureView(this)
                    snapshotGrabber?.textureView = this
                }
            },
            update = { view ->
                snapshotGrabber?.textureView = view
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = offsetX
                    translationY = offsetY
                },
        )

        if (playbackState == StreamPlaybackState.CONNECTING) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .background(SlateBg.copy(alpha = 0.55f))
                    .fillMaxSize(),
            ) {
                CircularProgressIndicator(
                    color = TacticalCyan,
                    strokeWidth = if (compactMode) 2.dp else 3.dp,
                    modifier = Modifier.size(if (compactMode) 22.dp else 34.dp),
                )
                if (!compactMode) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (healAttempt > 0) "Đang tự khôi phục (#$healAttempt)..." else stringResource(R.string.stream_connecting),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                    )
                }
            }
        } else if (playbackState == StreamPlaybackState.ERROR) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .background(SlateBg.copy(alpha = 0.88f))
                    .fillMaxSize()
                    .padding(if (compactMode) 6.dp else 20.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.VideocamOff,
                    contentDescription = null,
                    tint = RecCrimson,
                    modifier = Modifier.size(if (compactMode) 20.dp else 34.dp),
                )
                if (!compactMode) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorMessage ?: stringResource(R.string.stream_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            healAttempt = 0
                            retryCounter++
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TacticalCyan,
                            contentColor = SlateBg,
                        ),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "  ${stringResource(R.string.retry)}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}
