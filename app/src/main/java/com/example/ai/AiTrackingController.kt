package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Per-camera asynchronous AI Auto Tracking controller.
 * Coordinates:
 *  - Optional ONNX Runtime Mobile YOLO detection (falls back honestly to connected-component MotionBlobDetector)
 *  - Pure-Kotlin ByteTrack multi-object tracking with persistent IDs
 *  - Real Android thermal throttling & CPU/memory telemetry
 *  - Rate-limited PTZ steering command computation restricted to control zone bounds
 */
class AiTrackingController(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val yoloDetector = YoloOnnxDetector()
    private val motionDetector = MotionBlobDetector()
    private val byteTracker = ByteTracker()
    private val thermalMonitor = SystemThermalMonitor(appContext)
    private val busy = AtomicBoolean(false)

    @Volatile
    private var lastAnalyzedAtMs = 0L
    private var lastInferenceMs = 0L
    private var smoothedAiFps = 0f
    private var lastMoveCommandAtMs = 0L
    private var lastTargetSeenAtMs = 0L
    private var returnedHomeForIdle = false
    private var stickyTargetId: Int? = null
    private var lastOutput: AiFrameOutput = AiFrameOutput()

    fun getLastOutput(): AiFrameOutput = lastOutput

    /**
     * Non-blocking single-flight frame processor. Drops frame cleanly if inference is still running
     * or analysis FPS / thermal throttle interval has not elapsed yet.
     */
    suspend fun processFrame(
        bitmap: Bitmap,
        config: AiTrackingConfig,
        cameraSupportsPtz: Boolean
    ): AiFrameOutput? {
        if (!config.enabled) {
            return null
        }
        val nowMs = SystemClock.elapsedRealtime()
        val thermal = thermalMonitor.sample()
        val requestedIntervalMs = (1000L / config.analysisFps.coerceIn(1, 15)).coerceAtLeast(65L)
        val (effectiveIntervalMs, effectiveInputSize) = thermalMonitor.adjustForThermal(
            requestedIntervalMs = requestedIntervalMs,
            requestedInputSize = config.inputSize,
            thermalLevel = thermal.thermalLevel,
            throttleEnabled = config.thermalThrottleEnabled
        )
        if (nowMs - lastAnalyzedAtMs < effectiveIntervalMs) {
            return null
        }
        if (!busy.compareAndSet(false, true)) {
            return null
        }
        lastAnalyzedAtMs = nowMs

        return try {
            val result = withContext(Dispatchers.Default) {
                runPipeline(
                    bitmap = bitmap,
                    config = config,
                    cameraSupportsPtz = cameraSupportsPtz,
                    thermal = thermal,
                    effectiveIntervalMs = effectiveIntervalMs,
                    effectiveInputSize = effectiveInputSize,
                    nowMs = nowMs
                )
            }
            lastOutput = result
            result
        } finally {
            busy.set(false)
        }
    }

    private fun runPipeline(
        bitmap: Bitmap,
        config: AiTrackingConfig,
        cameraSupportsPtz: Boolean,
        thermal: ThermalHealth,
        effectiveIntervalMs: Long,
        effectiveInputSize: Int,
        nowMs: Long
    ): AiFrameOutput {
        val startedNs = System.nanoTime()

        val yoloReady = config.activeModelPath.isNotBlank() &&
            yoloDetector.ensureLoaded(config.activeModelPath, config.useNnapi)

        val engineMode: DetectionSource
        val detections: List<Detection>
        if (yoloReady) {
            engineMode = DetectionSource.YOLO_ONNX
            detections = yoloDetector.detect(
                bitmap = bitmap,
                requestedInputSize = effectiveInputSize,
                minConfidence = config.confidenceThreshold,
                allowedCategories = config.allowedCategories
            )
        } else {
            engineMode = DetectionSource.MOTION_BLOB
            detections = motionDetector.detect(bitmap, config.sensitivity)
        }

        // Update ByteTrack multi-object tracker with instant snap-on at high sensitivity
        val (tracks, newlyConfirmed) = byteTracker.update(
            detections = detections,
            dynamicHighThreshold = if (yoloReady) config.confidenceThreshold else 0.25f,
            multiObject = config.multiObjectTracking,
            preferredPrimaryId = stickyTargetId,
            instantConfirm = config.sensitivity >= 8
        )

        val primary = tracks.firstOrNull { it.isPrimaryTarget } ?: tracks.firstOrNull()
        stickyTargetId = primary?.trackId

        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        lastInferenceMs = elapsedMs
        val instFps = 1000f / maxOf(elapsedMs, effectiveIntervalMs).toFloat()
        smoothedAiFps = if (smoothedAiFps <= 0f) instFps else (smoothedAiFps * 0.7f + instFps * 0.3f)

        val steering = computeSteering(
            primary = primary,
            config = config,
            cameraSupportsPtz = cameraSupportsPtz,
            nowMs = nowMs
        )

        val stats = AiRuntimeStats(
            engineMode = engineMode,
            modelLoaded = yoloReady,
            modelName = if (yoloReady) yoloDetector.activeModelName else "",
            inferenceMs = lastInferenceMs,
            aiFps = smoothedAiFps,
            activeTracks = tracks.count { it.state == TrackState.TRACKED },
            totalDetections = detections.size,
            cpuUsagePct = thermal.cpuUsagePct,
            aiMemoryMb = thermal.aiMemoryMb,
            thermalStatusLabel = thermal.labelVi,
            thermalLevel = thermal.thermalLevel,
            thermalThrottled = thermal.throttled && config.thermalThrottleEnabled,
            effectiveIntervalMs = effectiveIntervalMs,
            effectiveInputSize = effectiveInputSize,
            lastError = yoloDetector.lastError
        )

        return AiFrameOutput(
            tracks = tracks,
            primaryTargetId = primary?.trackId,
            steering = steering,
            stats = stats,
            newlyConfirmedTracks = newlyConfirmed
        )
    }

    private fun computeSteering(
        primary: TrackedObject?,
        config: AiTrackingConfig,
        cameraSupportsPtz: Boolean,
        nowMs: Long
    ): AiSteeringCommand {
        // Strictly enforce: non-PTZ cameras or unpermitted sessions NEVER emit physical PTZ commands
        if (!cameraSupportsPtz) {
            return AiSteeringCommand(reason = "Theo dõi ảnh (camera không PTZ)")
        }
        if (!config.ptzPermissionGranted) {
            return AiSteeringCommand(reason = "Chờ cấp quyền điều khiển PTZ")
        }
        if (!config.ptzAutoTrackEnabled) {
            return AiSteeringCommand(reason = "PTZ Auto Tracking đang tắt")
        }
        if (primary == null || primary.state != TrackState.TRACKED) {
            val idleHome = config.returnHomeSeconds > 0 &&
                !returnedHomeForIdle &&
                lastTargetSeenAtMs > 0L &&
                (nowMs - lastTargetSeenAtMs) >= config.returnHomeSeconds * 1000L
            if (idleHome) {
                returnedHomeForIdle = true
            }
            return AiSteeringCommand(
                shouldReturnHome = idleHome,
                reason = if (idleHome) "Mất mục tiêu — quay về Home" else "Chờ mục tiêu..."
            )
        }

        lastTargetSeenAtMs = nowMs
        returnedHomeForIdle = false

        // Enforce control zone boundaries so camera doesn't chase ignored margins
        if (!config.controlZone.containsCenter(primary.box)) {
            return AiSteeringCommand(
                targetTrackId = primary.trackId,
                reason = "ID #${primary.trackId} ngoài vùng điều khiển"
            )
        }

        // Predictive lead slightly ahead of target velocity like a smart speed dome
        val leadCx = (primary.box.centerX + primary.vx * 1.4f).coerceIn(0f, 1f)
        val leadCy = (primary.box.centerY + primary.vy * 1.4f).coerceIn(0f, 1f)
        // Convert predicted center [0..1] to normalized [-1..+1], +Y = UP (PTZ tilt convention)
        val cx = (leadCx * 2f - 1f).coerceIn(-1f, 1f)
        val cy = (1f - leadCy * 2f).coerceIn(-1f, 1f)
        val dz = config.deadzone.coerceIn(0.05f, 0.45f)

        val rawPan = if (abs(cx) > dz) cx else 0f
        val rawTilt = if (abs(cy) > dz) cy else 0f
        if (rawPan == 0f && rawTilt == 0f) {
            return AiSteeringCommand(
                targetTrackId = primary.trackId,
                reason = "ID #${primary.trackId} đã nằm trong vùng trung tâm"
            )
        }

        // Speed clamping & optional inversion for ceiling-mounted domes
        val maxSpd = config.maxSpeed.coerceIn(0.2f, 1.0f)
        var panCmd = (rawPan * maxSpd).coerceIn(-1f, 1f)
        var tiltCmd = (rawTilt * maxSpd).coerceIn(-1f, 1f)
        if (config.invertPan) panCmd = -panCmd
        if (config.invertTilt) tiltCmd = -tiltCmd

        val cooldown = config.cooldownMs.coerceIn(250L, 4_000L)
        if (nowMs - lastMoveCommandAtMs < cooldown) {
            return AiSteeringCommand(
                targetTrackId = primary.trackId,
                reason = "Đang giãn cách lệnh PTZ (chống quá tải)"
            )
        }

        lastMoveCommandAtMs = nowMs
        return AiSteeringCommand(
            shouldMove = true,
            pan = panCmd,
            tilt = tiltCmd,
            targetTrackId = primary.trackId,
            reason = "Bám ID #${primary.trackId} (${primary.labelVi})"
        )
    }

    fun resetTracking() {
        byteTracker.reset()
        motionDetector.reset()
        stickyTargetId = null
        lastTargetSeenAtMs = 0L
        returnedHomeForIdle = false
        lastOutput = AiFrameOutput()
    }

    override fun close() {
        resetTracking()
        yoloDetector.close()
    }
}
