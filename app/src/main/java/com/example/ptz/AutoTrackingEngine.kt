package com.example.ptz

import android.graphics.Bitmap
import kotlin.math.abs

data class TrackingResult(
    val hasMotion: Boolean = false,
    val motionRatio: Float = 0f,
    /** Normalized centroid in [-1f, 1f], where (0, 0) is frame center. */
    val centroidX: Float = 0f,
    val centroidY: Float = 0f,
    val targetPan: Float = 0f,
    val targetTilt: Float = 0f,
    val shouldMove: Boolean = false,
    val shouldReturnHome: Boolean = false
)

data class AutoTrackingConfig(
    val sensitivity: Int = 6,          // 1 (least sensitive) .. 10 (most sensitive)
    val deadzone: Float = 0.16f,       // 0.08 .. 0.40 fraction of frame center
    val maxSpeed: Float = 0.65f,       // 0.2 .. 1.0
    val cooldownMs: Long = 900L,       // min interval between PTZ move commands
    val invertPan: Boolean = false,
    val invertTilt: Boolean = false,
    val returnHomeSeconds: Int = 0     // 0 = disabled
)

/**
 * Lightweight on-device motion centroid tracker operating on real downscaled live frames.
 * Produces real pan/tilt steering commands only when actual pixel luminance deltas exceed threshold.
 */
class AutoTrackingEngine {
    private var prevLuma: IntArray? = null
    private var prevWidth = 0
    private var prevHeight = 0
    private var lastMoveAtMs = 0L
    private var lastMotionAtMs = 0L
    private var returnedHomeForIdle = false

    fun analyzeFrame(
        bitmap: Bitmap?,
        config: AutoTrackingConfig,
        nowMs: Long = System.currentTimeMillis()
    ): TrackingResult {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
            return TrackingResult()
        }
        val w = bitmap.width
        val h = bitmap.height
        val totalPixels = w * h
        val pixels = IntArray(totalPixels)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(totalPixels)
        for (i in 0 until totalPixels) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (r * 77 + g * 150 + b * 29) shr 8
        }

        val previous = prevLuma
        if (previous == null || prevWidth != w || prevHeight != h) {
            prevLuma = luma
            prevWidth = w
            prevHeight = h
            lastMotionAtMs = nowMs
            return TrackingResult()
        }

        prevLuma = luma

        // Map sensitivity 1..10 -> pixel delta threshold (52..14) and min active ratio (0.045..0.008)
        val sens = config.sensitivity.coerceIn(1, 10)
        val pixelThreshold = 56 - (sens * 4)
        val minMotionRatio = 0.05f - (sens * 0.0042f)

        var activeCount = 0
        var sumX = 0.0
        var sumY = 0.0
        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val diff = abs(luma[idx] - previous[idx])
                if (diff >= pixelThreshold) {
                    activeCount++
                    sumX += x
                    sumY += y
                }
            }
        }

        val ratio = activeCount.toFloat() / totalPixels.toFloat()
        if (activeCount < 6 || ratio < minMotionRatio) {
            val idleHome = config.returnHomeSeconds > 0 &&
                !returnedHomeForIdle &&
                lastMotionAtMs > 0L &&
                (nowMs - lastMotionAtMs) >= config.returnHomeSeconds * 1000L
            if (idleHome) {
                returnedHomeForIdle = true
            }
            return TrackingResult(
                hasMotion = false,
                motionRatio = ratio,
                shouldReturnHome = idleHome
            )
        }

        lastMotionAtMs = nowMs
        returnedHomeForIdle = false

        val avgX = (sumX / activeCount.toDouble()).toFloat()
        val avgY = (sumY / activeCount.toDouble()).toFloat()
        // Normalize to [-1f, +1f] with +Y pointing UP (PTZ tilt convention)
        val cx = ((avgX / w.toFloat()) * 2f - 1f).coerceIn(-1f, 1f)
        val cy = (1f - (avgY / h.toFloat()) * 2f).coerceIn(-1f, 1f)

        val deadzone = config.deadzone.coerceIn(0.06f, 0.45f)
        val rawPan = if (abs(cx) > deadzone) cx else 0f
        val rawTilt = if (abs(cy) > deadzone) cy else 0f

        val maxSpd = config.maxSpeed.coerceIn(0.2f, 1f)
        var panCmd = (rawPan * maxSpd).coerceIn(-1f, 1f)
        var tiltCmd = (rawTilt * maxSpd).coerceIn(-1f, 1f)
        if (config.invertPan) panCmd = -panCmd
        if (config.invertTilt) tiltCmd = -tiltCmd

        val wantsMove = (abs(panCmd) > 0.05f || abs(tiltCmd) > 0.05f)
        val cooldownReady = (nowMs - lastMoveAtMs) >= config.cooldownMs.coerceIn(350L, 4_000L)
        val shouldMove = wantsMove && cooldownReady
        if (shouldMove) {
            lastMoveAtMs = nowMs
        }

        return TrackingResult(
            hasMotion = true,
            motionRatio = ratio,
            centroidX = cx,
            centroidY = cy,
            targetPan = panCmd,
            targetTilt = tiltCmd,
            shouldMove = shouldMove,
            shouldReturnHome = false
        )
    }

    fun reset() {
        prevLuma = null
        prevWidth = 0
        prevHeight = 0
        lastMoveAtMs = 0L
        lastMotionAtMs = 0L
        returnedHomeForIdle = false
    }
}
