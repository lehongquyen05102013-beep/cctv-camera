package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Per-camera asynchronous Hybrid AI Auto Tracking controller.
 * Fuses:
 *  - Real-time on-device YOLO ONNX Runtime Mobile (with honest MotionBlob fallback when no .onnx loaded)
 *  - Pure-Kotlin ByteTrack multi-object tracking with persistent IDs & semantic refinement
 *  - Asynchronous multimodal Super AI (Firebase AI Logic / Gemini) track verification,
 *    false-positive suppression, and smart priority target selection
 *  - Real Android thermal throttling & CPU/memory telemetry
 *  - Smooth PD-lite proportional PTZ steering restricted to control zone bounds
 */
class AiTrackingController(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val yoloDetector = YoloOnnxDetector()
    private val motionDetector = MotionBlobDetector()
    private val byteTracker = ByteTracker()
    private val superAiVerifier = SuperAiYoloVerifier()
    private val thermalMonitor = SystemThermalMonitor(appContext)

    private val busy = AtomicBoolean(false)
    private val superAiBusy = AtomicBoolean(false)
    private val pendingFusionRef = AtomicReference<SuperAiFusionResult?>(null)
    private val verifierScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var verifierJob: Job? = null

    @Volatile
    private var lastAnalyzedAtMs = 0L
    private var lastInferenceMs = 0L
    private var smoothedAiFps = 0f
    private var lastMoveCommandAtMs = 0L
    private var lastTargetSeenAtMs = 0L
    private var returnedHomeForIdle = false
    private var stickyTargetId: Int? = null
    private var lastOutput: AiFrameOutput = AiFrameOutput()

    // Super AI runtime status & throttle
    @Volatile private var lastSuperAiCallAtMs = 0L
    @Volatile private var superAiBackoffUntilMs = 0L
    @Volatile private var lastVerifiedSignature = ""
    @Volatile private var superAiStatusText = ""
    @Volatile private var superAiThreatLevel = "NONE"
    @Volatile private var superAiLastError = ""
    @Volatile private var superAiEverSucceeded = false

    fun getLastOutput(): AiFrameOutput = lastOutput

    /**
     * Non-blocking single-flight frame processor. Drops frame cleanly if inference is still running
     * or analysis FPS / thermal throttle interval has not elapsed yet.
     */
    suspend fun processFrame(
        bitmap: Bitmap,
        config: AiTrackingConfig,
        cameraSupportsPtz: Boolean,
        cameraName: String = "Camera",
        onSuperAiFusion: ((SuperAiFusionResult) -> Unit)? = null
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
                    cameraName = cameraName,
                    thermal = thermal,
                    effectiveIntervalMs = effectiveIntervalMs,
                    effectiveInputSize = effectiveInputSize,
                    nowMs = nowMs,
                    onSuperAiFusion = onSuperAiFusion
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
        cameraName: String,
        thermal: ThermalHealth,
        effectiveIntervalMs: Long,
        effectiveInputSize: Int,
        nowMs: Long,
        onSuperAiFusion: ((SuperAiFusionResult) -> Unit)?
    ): AiFrameOutput {
        val startedNs = System.nanoTime()

        // 1. Merge any completed asynchronous Super AI (Gemini) verification into live ByteTrack state
        val pendingFusion = pendingFusionRef.getAndSet(null)
        if (pendingFusion != null) {
            byteTracker.applySemanticRefinement(pendingFusion.verdicts)
            pendingFusion.priorityTrackId?.let { pid ->
                stickyTargetId = pid
            }
        }

        // 2. Run local frame detector (YOLO ONNX preferred, honest MotionBlob fallback)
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

        // 3. Update ByteTrack multi-object tracker with persistent IDs
        val (tracks, newlyConfirmed) = byteTracker.update(
            detections = detections,
            dynamicHighThreshold = if (yoloReady) config.confidenceThreshold else 0.25f,
            multiObject = config.multiObjectTracking,
            preferredPrimaryId = stickyTargetId,
            instantConfirm = config.sensitivity >= 8
        )

        val primary = tracks.firstOrNull { it.isPrimaryTarget } ?: tracks.firstOrNull()
        stickyTargetId = primary?.trackId

        // 4. Fire non-blocking multimodal Super AI (Gemini) verification when meaningful tracks exist
        maybeTriggerSuperAi(
            bitmap = bitmap,
            tracks = tracks,
            engineMode = engineMode,
            cameraName = cameraName,
            nowMs = nowMs,
            thermalThrottled = thermal.throttled && config.thermalThrottleEnabled,
            onSuperAiFusion = onSuperAiFusion
        )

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

        val effectiveEngine = if (tracks.any { it.source == DetectionSource.SUPER_AI_FUSION }) {
            DetectionSource.SUPER_AI_FUSION
        } else {
            engineMode
        }

        val stats = AiRuntimeStats(
            engineMode = effectiveEngine,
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
            lastError = yoloDetector.lastError,
            superAiActive = superAiEverSucceeded || superAiBusy.get(),
            superAiStatus = superAiStatusText,
            superAiThreatLevel = superAiThreatLevel,
            superAiLastError = superAiLastError
        )

        return AiFrameOutput(
            tracks = tracks,
            primaryTargetId = primary?.trackId,
            steering = steering,
            stats = stats,
            newlyConfirmedTracks = newlyConfirmed
        )
    }

    private fun maybeTriggerSuperAi(
        bitmap: Bitmap,
        tracks: List<TrackedObject>,
        engineMode: DetectionSource,
        cameraName: String,
        nowMs: Long,
        thermalThrottled: Boolean,
        onSuperAiFusion: ((SuperAiFusionResult) -> Unit)?
    ) {
        val activeTracks = tracks.filter { it.state == TrackState.TRACKED }
        if (activeTracks.isEmpty()) return
        if (nowMs < superAiBackoffUntilMs) return
        val minIntervalMs = if (thermalThrottled) 15_000L else 7_500L
        val signature = activeTracks.take(4).joinToString(",") { "${it.trackId}:${it.category.code}" }
        val isNewTargetSet = signature != lastVerifiedSignature
        val minRequiredWait = if (isNewTargetSet) 3_500L else minIntervalMs
        if (nowMs - lastSuperAiCallAtMs < minRequiredWait) return
        if (!superAiBusy.compareAndSet(false, true)) return

        // Copy an immutable software snapshot so caller can safely recycle [bitmap] right away
        val snapshot = try {
            val src = if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            src
        } catch (_: Throwable) {
            superAiBusy.set(false)
            return
        }

        lastSuperAiCallAtMs = nowMs
        lastVerifiedSignature = signature
        superAiStatusText = "Siêu AI đang thẩm định ${activeTracks.size} mục tiêu..."

        verifierJob = verifierScope.launch {
            try {
                val res = superAiVerifier.verifyFrameAndTracks(
                    frameBitmap = snapshot,
                    tracks = activeTracks,
                    engineMode = engineMode,
                    cameraName = cameraName,
                    analyzedAtMs = System.currentTimeMillis()
                )
                res.onSuccess { fusion ->
                    superAiEverSucceeded = true
                    superAiLastError = ""
                    superAiThreatLevel = fusion.threatLevel
                    superAiStatusText = fusion.sceneSummaryVi.ifBlank {
                        "Siêu AI đã xác nhận ${fusion.verdicts.size} mục tiêu (${fusion.modelUsed})"
                    }
                    pendingFusionRef.set(fusion)
                    onSuperAiFusion?.invoke(fusion)
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: err.message ?: "Lỗi Siêu AI"
                    superAiLastError = msg
                    superAiStatusText = "Siêu AI tạm gián đoạn — đang giữ YOLO/ByteTrack"
                    val lower = msg.lowercase()
                    val backoffMs = if ("app check" in lower || "403" in lower || "401" in lower) {
                        60_000L
                    } else {
                        15_000L
                    }
                    superAiBackoffUntilMs = SystemClock.elapsedRealtime() + backoffMs
                }
            } finally {
                if (!snapshot.isRecycled) {
                    snapshot.recycle()
                }
                superAiBusy.set(false)
            }
        }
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

        // Predictive lead slightly ahead of target velocity (PD-lite dome anticipation)
        val leadCx = (primary.box.centerX + primary.vx * 1.5f).coerceIn(0f, 1f)
        val leadCy = (primary.box.centerY + primary.vy * 1.5f).coerceIn(0f, 1f)
        // Convert predicted center [0..1] to normalized [-1..+1], +Y = UP (PTZ tilt convention)
        val errX = (leadCx * 2f - 1f).coerceIn(-1f, 1f)
        val errY = (1f - leadCy * 2f).coerceIn(-1f, 1f)
        val dz = config.deadzone.coerceIn(0.05f, 0.45f)

        val maxSpd = config.maxSpeed.coerceIn(0.2f, 1.0f)
        val rawPan = smoothAxisSpeed(errX, dz, maxSpd)
        val rawTilt = smoothAxisSpeed(errY, dz, maxSpd)
        if (rawPan == 0f && rawTilt == 0f) {
            return AiSteeringCommand(
                targetTrackId = primary.trackId,
                reason = "ID #${primary.trackId} đã nằm trong vùng trung tâm"
            )
        }

        var panCmd = rawPan.coerceIn(-1f, 1f)
        var tiltCmd = rawTilt.coerceIn(-1f, 1f)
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

    /**
     * Smooth non-linear proportional curve past deadzone:
     * gentle micro-adjustments near center (zero overshoot) and fast slew at frame edges.
     */
    private fun smoothAxisSpeed(error: Float, deadzone: Float, maxSpeed: Float): Float {
        val mag = abs(error)
        if (mag <= deadzone) return 0f
        val norm = ((mag - deadzone) / (1f - deadzone).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        val shaped = 0.22f + 0.78f * norm.toDouble().pow(1.35).toFloat()
        return sign(error) * (shaped * maxSpeed).coerceIn(0.12f, maxSpeed)
    }

    fun resetTracking() {
        verifierJob?.cancel()
        pendingFusionRef.set(null)
        byteTracker.reset()
        motionDetector.reset()
        stickyTargetId = null
        lastTargetSeenAtMs = 0L
        returnedHomeForIdle = false
        lastVerifiedSignature = ""
        superAiStatusText = ""
        superAiThreatLevel = "NONE"
        lastOutput = AiFrameOutput()
    }

    override fun close() {
        resetTracking()
        verifierScope.cancel()
        yoloDetector.close()
    }
}
