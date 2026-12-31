package com.example.rtsp

import android.content.Context
import android.net.TrafficStats
import android.net.Uri
import android.os.Process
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
import com.example.network.LocalNetworkHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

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
 * Measures real per-stream live bitrate (kbps) from kernel socket RX bytes via TrafficStats,
 * avoiding unreliable Media3 SDP `format.peakBitrate` ceilings (which often report ~50 Mbps).
 */
internal object StreamBitrateTracker {
    private const val MIN_SAMPLE_INTERVAL_MS = 900L
    private const val MAX_SINGLE_STREAM_KBPS = 25_000
    private const val SMOOTHING_WINDOW = 4

    private val uid = Process.myUid()
    private val activeWeights = linkedMapOf<Long, Double>()
    private val smoothedHistory = mutableMapOf<Long, ArrayDeque<Int>>()
    private val currentKbps = mutableMapOf<Long, Int>()

    private var lastSampleTimeMs = 0L
    private var lastTotalRxBytes = TrafficStats.UNSUPPORTED.toLong()
    private var lastTotalKbps = 0

    @Synchronized
    fun updateStream(streamId: Long, isActive: Boolean, width: Int, height: Int, fps: Float) {
        if (!isActive) {
            removeStream(streamId)
            return
        }
        val pixels = if (width > 0 && height > 0) width.toDouble() * height.toDouble() else 921_600.0
        val effFps = if (fps >= 1f) fps.toDouble() else 15.0
        activeWeights[streamId] = (pixels * effFps).coerceAtLeast(1.0)
    }

    @Synchronized
    fun removeStream(streamId: Long) {
        activeWeights.remove(streamId)
        smoothedHistory.remove(streamId)
        currentKbps.remove(streamId)
        if (activeWeights.isEmpty()) {
            lastSampleTimeMs = 0L
            lastTotalRxBytes = TrafficStats.UNSUPPORTED.toLong()
            lastTotalKbps = 0
        }
    }

    /**
     * Returns smoothed kbps for [streamId], or `null` if TrafficStats is unsupported on this device.
     */
    @Synchronized
    fun sampleStreamKbps(streamId: Long, nowMs: Long = System.currentTimeMillis()): Int? {
        val totalRx = TrafficStats.getUidRxBytes(uid)
        if (totalRx == TrafficStats.UNSUPPORTED.toLong() || totalRx < 0L) {
            return null
        }

        if (activeWeights.isEmpty() || !activeWeights.containsKey(streamId)) {
            return 0
        }

        if (lastSampleTimeMs == 0L || lastTotalRxBytes < 0L || totalRx < lastTotalRxBytes) {
            lastSampleTimeMs = nowMs
            lastTotalRxBytes = totalRx
            return currentKbps[streamId] ?: 0
        }

        val elapsedMs = nowMs - lastSampleTimeMs
        if (elapsedMs >= MIN_SAMPLE_INTERVAL_MS) {
            val deltaBytes = totalRx - lastTotalRxBytes
            val totalKbps = ((deltaBytes * 8.0) / elapsedMs.toDouble()).toInt().coerceAtLeast(0)
            lastSampleTimeMs = nowMs
            lastTotalRxBytes = totalRx
            lastTotalKbps = totalKbps

            val sumWeight = activeWeights.values.sum().coerceAtLeast(1.0)
            val maxAllowedTotal = MAX_SINGLE_STREAM_KBPS * activeWeights.size
            if (totalKbps <= maxAllowedTotal) {
                activeWeights.forEach { (id, weight) ->
                    val shareKbps = (totalKbps * (weight / sumWeight))
                        .toInt()
                        .coerceIn(0, MAX_SINGLE_STREAM_KBPS)
                    val deque = smoothedHistory.getOrPut(id) { ArrayDeque() }
                    deque.addLast(shareKbps)
                    while (deque.size > SMOOTHING_WINDOW) deque.removeFirst()
                    val avg = if (deque.isEmpty()) 0 else (deque.sum() / deque.size)
                    currentKbps[id] = avg
                }
            }
        }

        return currentKbps[streamId] ?: 0
    }
}

/**
 * Lifecycle-aware wrapper around a Media3 ExoPlayer configured for low-latency RTSP live streams.
 */
@OptIn(UnstableApi::class)
class RtspStreamController(
    context: Context,
    private val forceTcp: Boolean = true
) {
    private val appContext = context.applicationContext
    private val trackerId = nextId.getAndIncrement()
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
                    val isPlayingNow = isReady && playWhenReady
                    if (!isPlayingNow && !isBuffering) {
                        StreamBitrateTracker.removeStream(trackerId)
                    }
                    _telemetry.value = _telemetry.value.copy(
                        isBuffering = isBuffering,
                        isPlaying = isPlayingNow,
                        bitrateKbps = if (isPlayingNow || isBuffering) _telemetry.value.bitrateKbps else 0,
                        errorMessage = if (isReady) "" else _telemetry.value.errorMessage
                    )
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying) {
                        StreamBitrateTracker.updateStream(
                            streamId = trackerId,
                            isActive = false,
                            width = 0,
                            height = 0,
                            fps = 0f
                        )
                    }
                    _telemetry.value = _telemetry.value.copy(
                        isPlaying = isPlaying,
                        bitrateKbps = if (isPlaying) _telemetry.value.bitrateKbps else 0
                    )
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
                    StreamBitrateTracker.removeStream(trackerId)
                    val friendly = LocalNetworkHelper.friendlyErrorMessage(
                        context = appContext,
                        error = error.cause ?: error,
                        host = currentHost,
                        fallback = error.cause?.message ?: error.message ?: "Lỗi phát luồng RTSP"
                    )
                    _telemetry.value = _telemetry.value.copy(
                        isPlaying = false,
                        isBuffering = false,
                        bitrateKbps = 0,
                        errorMessage = "${error.errorCodeName}: ${friendly.take(140)}"
                    )
                }
            })
        }

    private var currentHost: String = ""

    fun startStream(authenticatedRtspUrl: String) {
        if (authenticatedRtspUrl.isBlank()) {
            StreamBitrateTracker.removeStream(trackerId)
            _telemetry.value = _telemetry.value.copy(
                isPlaying = false,
                isBuffering = false,
                bitrateKbps = 0,
                errorMessage = "Thiếu URL luồng RTSP"
            )
            return
        }
        val host = LocalNetworkHelper.extractHost(authenticatedRtspUrl).orEmpty()
        currentHost = host
        if (LocalNetworkHelper.isLocalHost(host) && !LocalNetworkHelper.hasPermission(appContext)) {
            StreamBitrateTracker.removeStream(trackerId)
            _telemetry.value = _telemetry.value.copy(
                isPlaying = false,
                isBuffering = false,
                bitrateKbps = 0,
                errorMessage = LocalNetworkHelper.friendlyErrorMessage(appContext, null, host)
            )
            return
        }
        val mediaItem = MediaItem.fromUri(Uri.parse(authenticatedRtspUrl))
        val factory = RtspMediaSource.Factory()
            .setForceUseRtpTcp(forceTcp)
            .setTimeoutMs(8_000L)
        LocalNetworkHelper.createSocketFactoryForHost(host, appContext)?.let { sf ->
            factory.setSocketFactory(sf)
        }
        val mediaSource: MediaSource = factory.createMediaSource(mediaItem)

        lastCountersTimeMs = 0L
        lastRenderedBuffers = 0
        StreamBitrateTracker.updateStream(trackerId, isActive = true, width = 0, height = 0, fps = 0f)
        _telemetry.value = _telemetry.value.copy(
            isBuffering = true,
            bitrateKbps = 0,
            errorMessage = ""
        )
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * Pulls real decoder counters (FPS, dropped frames) and kernel-level RX bitrate (kbps).
     */
    fun pollMetrics() {
        val counters = player.videoDecoderCounters
        val format = player.videoFormat
        val now = System.currentTimeMillis()
        val cur = _telemetry.value
        var fps = cur.fps
        var dropped = cur.droppedFrames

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
            dropped = counters.droppedBufferCount
        }

        val active = cur.isPlaying || cur.isBuffering
        StreamBitrateTracker.updateStream(
            streamId = trackerId,
            isActive = active,
            width = cur.width,
            height = cur.height,
            fps = fps
        )

        val measuredKbps = if (active) StreamBitrateTracker.sampleStreamKbps(trackerId, now) else 0
        // Fallback ONLY if TrafficStats is unsupported AND Media3 reports a sane average bitrate (never peakBitrate).
        val bitrateKbps = when {
            measuredKbps != null -> measuredKbps
            !active -> 0
            format != null && format.averageBitrate in SANE_MIN_BPS..SANE_MAX_BPS -> format.averageBitrate / 1000
            else -> cur.bitrateKbps
        }

        _telemetry.value = cur.copy(
            fps = fps,
            bitrateKbps = bitrateKbps,
            droppedFrames = dropped,
            lastFrameTimestampMs = if (fps > 0.2f) now else cur.lastFrameTimestampMs
        )
    }

    fun release() {
        StreamBitrateTracker.removeStream(trackerId)
        runCatching {
            player.stop()
            player.release()
        }
    }

    companion object {
        private val nextId = AtomicLong(1L)
        private const val SANE_MIN_BPS = 32_000
        private const val SANE_MAX_BPS = 16_000_000
    }
}
