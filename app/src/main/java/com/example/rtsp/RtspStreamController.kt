package com.example.rtsp

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StreamTelemetry(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val resolution: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 0f,
    val bitrateKbps: Int = 0,
    val errorMessage: String = "",
    val lastFrameTimestampMs: Long = 0L,
    val droppedFrames: Int = 0
)

/**
 * Lifecycle-aware wrapper around a Media3 ExoPlayer configured for low-latency RTSP live streams.
 */
@OptIn(UnstableApi::class)
class RtspStreamController(
    context: Context,
    private val forceTcp: Boolean = true
) {
    private val appContext = context.applicationContext
    private var lastCountersTimeMs = 0L
    private var lastRenderedBuffers = 0

    private val _telemetry = MutableStateFlow(StreamTelemetry())
    val telemetry: StateFlow<StreamTelemetry> = _telemetry.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(500, 2500, 250, 500)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        )
        .build()
        .apply {
            playWhenReady = true
            volume = 0f
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    val isBuffering = playbackState == Player.STATE_BUFFERING
                    val isReady = playbackState == Player.STATE_READY
                    _telemetry.value = _telemetry.value.copy(
                        isBuffering = isBuffering,
                        isPlaying = isReady && playWhenReady,
                        errorMessage = if (isReady) "" else _telemetry.value.errorMessage
                    )
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _telemetry.value = _telemetry.value.copy(isPlaying = isPlaying)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        _telemetry.value = _telemetry.value.copy(
                            width = videoSize.width,
                            height = videoSize.height,
                            resolution = "${videoSize.width}×${videoSize.height}",
                            lastFrameTimestampMs = System.currentTimeMillis()
                        )
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val cause = error.cause?.message ?: error.message ?: "Lỗi phát luồng RTSP"
                    _telemetry.value = _telemetry.value.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "${error.errorCodeName}: ${cause.take(120)}"
                    )
                }
            })
        }

    fun startStream(authenticatedRtspUrl: String) {
        if (authenticatedRtspUrl.isBlank()) {
            _telemetry.value = _telemetry.value.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = "Thiếu URL luồng RTSP"
            )
            return
        }
        val mediaItem = MediaItem.fromUri(Uri.parse(authenticatedRtspUrl))
        val mediaSource: MediaSource = RtspMediaSource.Factory()
            .setForceUseRtpTcp(forceTcp)
            .setTimeoutMs(8_000L)
            .createMediaSource(mediaItem)

        _telemetry.value = _telemetry.value.copy(
            isBuffering = true,
            errorMessage = ""
        )
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * Pulls real decoder counters (FPS, dropped frames, format bitrate) from Media3.
     */
    fun pollMetrics() {
        val counters = player.videoDecoderCounters
        val format = player.videoFormat
        val now = System.currentTimeMillis()
        var fps = _telemetry.value.fps
        if (counters != null) {
            counters.ensureUpdated()
            val rendered = counters.renderedOutputBufferCount
            if (lastCountersTimeMs > 0 && now > lastCountersTimeMs) {
                val deltaFrames = (rendered - lastRenderedBuffers).coerceAtLeast(0)
                val deltaSec = (now - lastCountersTimeMs) / 1000f
                if (deltaSec >= 0.5f) {
                    fps = deltaFrames / deltaSec
                    lastRenderedBuffers = rendered
                    lastCountersTimeMs = now
                }
            } else {
                lastRenderedBuffers = rendered
                lastCountersTimeMs = now
            }
            if (fps <= 0.1f && format != null && format.frameRate > 0f) {
                fps = format.frameRate
            }
            val bitrateKbps = when {
                format != null && format.bitrate > 0 -> format.bitrate / 1000
                format != null && format.peakBitrate > 0 -> format.peakBitrate / 1000
                else -> _telemetry.value.bitrateKbps
            }
            _telemetry.value = _telemetry.value.copy(
                fps = fps,
                bitrateKbps = bitrateKbps,
                droppedFrames = counters.droppedBufferCount,
                lastFrameTimestampMs = if (fps > 0.2f) now else _telemetry.value.lastFrameTimestampMs
            )
        }
    }

    fun release() {
        runCatching {
            player.stop()
            player.release()
        }
    }
}
