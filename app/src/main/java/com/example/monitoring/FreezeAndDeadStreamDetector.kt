package com.example.monitoring

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Lightweight frame analyzer comparing sampled luminance signatures on live TextureView frames
 * to detect frozen images and dead/stalled streams in real time.
 */
class FreezeAndDeadStreamDetector(
    private val deadThresholdMs: Long = 8_000L,
    private val freezeSamplesThreshold: Int = 6
) {
    private var lastSignature: Long = -1L
    private var unchangedCount: Int = 0
    private var lastChangeAtMs: Long = 0L

    data class FrameHealth(
        val isDead: Boolean = false,
        val isFrozen: Boolean = false,
        val unchangedTicks: Int = 0
    )

    fun analyzeFrame(bitmap: Bitmap?, lastFrameTimestampMs: Long): FrameHealth {
        val now = System.currentTimeMillis()
        if (lastFrameTimestampMs > 0 && now - lastFrameTimestampMs > deadThresholdMs) {
            return FrameHealth(isDead = true, isFrozen = false, unchangedTicks = unchangedCount)
        }
        if (bitmap == null || bitmap.width < 8 || bitmap.height < 8) {
            return FrameHealth(isDead = false, isFrozen = false, unchangedTicks = unchangedCount)
        }
        val sig = computeLuminanceSignature(bitmap)
        if (sig == lastSignature) {
            unchangedCount++
        } else {
            lastSignature = sig
            unchangedCount = 0
            lastChangeAtMs = now
        }
        val frozen = unchangedCount >= freezeSamplesThreshold
        return FrameHealth(
            isDead = false,
            isFrozen = frozen,
            unchangedTicks = unchangedCount
        )
    }

    fun reset() {
        lastSignature = -1L
        unchangedCount = 0
        lastChangeAtMs = 0L
    }

    private fun computeLuminanceSignature(bitmap: Bitmap): Long {
        var hash = 1125899906842597L
        val stepX = (bitmap.width / 8).coerceAtLeast(1)
        val stepY = (bitmap.height / 8).coerceAtLeast(1)
        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) {
                val pixel = bitmap.getPixel(x, y)
                val luma = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
                // Quantize slightly to tolerate compression noise
                val bucket = luma / 6
                hash = 31L * hash + bucket
            }
        }
        return hash
    }
}
