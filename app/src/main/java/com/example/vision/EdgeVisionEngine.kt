package com.example.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class VisionFrameMetrics(
    val sharpnessScore: Float = 100f,
    val brightnessMean: Float = 128f,
    val lumaStdDev: Float = 40f,
    val motionPercent: Float = 0f,
    val sceneChangeScore: Float = 0f,
    val isBlurred: Boolean = false,
    val isTamperedOrOccluded: Boolean = false,
    val isSceneShifted: Boolean = false,
    val hasMotion: Boolean = false,
    val motionBox: NormalizedRect? = null,
    val dominantColorName: String = "",
    val lineCrossed: Boolean = false,
    val intrusionActive: Boolean = false,
    val loiteringSeconds: Int = 0,
    val analysisTimeMs: Long = 0L,
)

/**
 * Pure on-device pixel-based Computer Vision engine running on downscaled video frames.
 * Produces real measurements (no cloud, no mock data) for motion, blur, tampering,
 * scene shift, virtual line crossing, intrusion/loitering, and dominant HSV color.
 *
 * Note: Semantic class detection (YOLO11 ONNX person/vehicle labels) is intentionally
 * NOT fabricated here and is tagged separately in the Capability Matrix.
 */
class EdgeVisionEngine(
    private val gridW: Int = 96,
    private val gridH: Int = 54,
) {

    private var prevLuma: FloatArray? = null
    private var baselineLuma: FloatArray? = null
    private var prevCentroidX: Float? = null
    private var prevCentroidY: Float? = null
    private var loiterStartMs: Long = 0L
    private var lastFrameMs: Long = 0L

    // Configurable virtual zones (normalized 0f..1f)
    @Volatile
    var tripwireY: Float = 0.58f

    @Volatile
    var intrusionZone: NormalizedRect = NormalizedRect(0.22f, 0.25f, 0.78f, 0.85f)

    fun reset() {
        prevLuma = null
        baselineLuma = null
        prevCentroidX = null
        prevCentroidY = null
        loiterStartMs = 0L
    }

    fun analyze(bitmap: Bitmap, nowMs: Long = System.currentTimeMillis()): VisionFrameMetrics {
        val startNs = System.nanoTime()
        val scaled = Bitmap.createScaledBitmap(bitmap, gridW, gridH, false)
        val pixels = IntArray(gridW * gridH)
        scaled.getPixels(pixels, 0, gridW, 0, 0, gridW, gridH)
        if (scaled !== bitmap) scaled.recycle()

        val luma = FloatArray(gridW * gridH)
        var sum = 0.0
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = y
            sum += y
        }
        val mean = (sum / luma.size).toFloat()

        // Standard deviation (used for lens occlusion/uniform cover detection)
        var varSum = 0.0
        for (y in luma) {
            val d = y - mean
            varSum += d * d
        }
        val stdDev = sqrt(varSum / luma.size).toFloat()

        // Discrete Laplacian variance for real sharpness / blur detection
        var lapSum = 0.0
        var lapSqSum = 0.0
        var lapCount = 0
        for (row in 1 until gridH - 1) {
            val base = row * gridW
            for (col in 1 until gridW - 1) {
                val i = base + col
                val lap = (
                    luma[i - 1] + luma[i + 1] +
                        luma[i - gridW] + luma[i + gridW] -
                        4f * luma[i]
                    )
                lapSum += lap
                lapSqSum += lap * lap
                lapCount++
            }
        }
        val lapMean = if (lapCount > 0) lapSum / lapCount else 0.0
        val lapVar = if (lapCount > 0) (lapSqSum / lapCount) - lapMean * lapMean else 0.0
        // Typical crisp CCTV scaled 96x54 has lapVar ~ 250..1800; defocused/blurred < 95
        val sharpnessScore = (lapVar / 8.0).toFloat().coerceIn(0f, 100f)
        val isBlurred = lapVar < 90.0 && stdDev > 10f

        // Occlusion / Tampering: covered lens (very flat contrast or near pitch black/white)
        val isTampered = stdDev < 11.5f || mean < 12f || mean > 246f

        // Frame-difference motion & bounding box
        val prev = prevLuma
        var movingPixels = 0
        var minX = gridW
        var minY = gridH
        var maxX = -1
        var maxY = -1
        val colorBuckets = IntArray(COLOR_NAMES.size)

        if (prev != null && prev.size == luma.size) {
            for (row in 0 until gridH) {
                val base = row * gridW
                for (col in 0 until gridW) {
                    val i = base + col
                    if (abs(luma[i] - prev[i]) > 22f) {
                        movingPixels++
                        if (col < minX) minX = col
                        if (col > maxX) maxX = col
                        if (row < minY) minY = row
                        if (row > maxY) maxY = row
                        val bucket = classifyColorBucket(pixels[i])
                        colorBuckets[bucket]++
                    }
                }
            }
        }

        val motionPercent = if (prev != null) {
            (movingPixels * 100f) / luma.size.toFloat()
        } else {
            0f
        }
        val hasMotion = motionPercent in 1.2f..75f && maxX >= minX && maxY >= minY
        val motionBox = if (hasMotion) {
            NormalizedRect(
                left = minX.toFloat() / gridW,
                top = minY.toFloat() / gridH,
                right = (maxX + 1).toFloat() / gridW,
                bottom = (maxY + 1).toFloat() / gridH,
            )
        } else {
            null
        }

        // Dominant color inside active moving region
        val dominantColor = if (hasMotion && movingPixels > 12) {
            var bestIdx = 0
            var bestVal = -1
            for (idx in colorBuckets.indices) {
                if (colorBuckets[idx] > bestVal) {
                    bestVal = colorBuckets[idx]
                    bestIdx = idx
                }
            }
            COLOR_NAMES[bestIdx]
        } else {
            ""
        }

        // Slow rolling baseline for camera shift / scene change detection
        val baseFrame = baselineLuma
        var sceneDeltaSum = 0.0
        if (baseFrame != null && baseFrame.size == luma.size) {
            for (i in luma.indices) {
                sceneDeltaSum += abs(luma[i] - baseFrame[i])
                // Very slow exponential adaptation so sudden shift stays detectable
                baseFrame[i] = baseFrame[i] * 0.96f + luma[i] * 0.04f
            }
        } else {
            baselineLuma = luma.copyOf()
        }
        val sceneChangeScore = if (baseFrame != null) {
            (sceneDeltaSum / luma.size).toFloat().coerceIn(0f, 100f)
        } else {
            0f
        }
        val isSceneShifted = sceneChangeScore > 36f && motionPercent > 55f

        // Virtual Line Crossing (tripwire) & Intrusion/Loitering detection
        var lineCrossed = false
        var intrusionActive = false
        var loiterSeconds = 0
        if (motionBox != null) {
            val cx = motionBox.centerX
            val cy = motionBox.centerY
            val prevY = prevCentroidY
            if (prevY != null) {
                val crossedDown = prevY < tripwireY && cy >= tripwireY
                val crossedUp = prevY > tripwireY && cy <= tripwireY
                val movedEnough = prevCentroidX?.let { hypot(cx - it, cy - prevY) > 0.03f } ?: true
                lineCrossed = (crossedDown || crossedUp) && movedEnough
            }
            val z = intrusionZone
            intrusionActive = cx in z.left..z.right && cy in z.top..z.bottom
            if (intrusionActive) {
                if (loiterStartMs == 0L) loiterStartMs = nowMs
                loiterSeconds = ((nowMs - loiterStartMs) / 1000L).toInt().coerceAtLeast(0)
            } else {
                loiterStartMs = 0L
            }
            prevCentroidX = cx
            prevCentroidY = cy
        } else if (nowMs - lastFrameMs > 2500L) {
            loiterStartMs = 0L
            prevCentroidX = null
            prevCentroidY = null
        }

        prevLuma = luma
        lastFrameMs = nowMs
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        return VisionFrameMetrics(
            sharpnessScore = sharpnessScore,
            brightnessMean = mean,
            lumaStdDev = stdDev,
            motionPercent = motionPercent,
            sceneChangeScore = sceneChangeScore,
            isBlurred = isBlurred,
            isTamperedOrOccluded = isTampered,
            isSceneShifted = isSceneShifted,
            hasMotion = hasMotion,
            motionBox = motionBox,
            dominantColorName = dominantColor,
            lineCrossed = lineCrossed,
            intrusionActive = intrusionActive,
            loiteringSeconds = loiterSeconds,
            analysisTimeMs = elapsedMs,
        )
    }

    private fun classifyColorBucket(argb: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(argb, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        return when {
            v < 0.22f -> 0 // Đen
            s < 0.16f && v > 0.78f -> 1 // Trắng
            s < 0.20f -> 2 // Xám
            h < 18f || h >= 340f -> 3 // Đỏ
            h < 45f -> 4 // Cam
            h < 72f -> 5 // Vàng
            h < 165f -> 6 // Xanh lá
            h < 255f -> 7 // Xanh dương
            else -> 8 // Tím
        }
    }

    companion object {
        private val COLOR_NAMES = listOf(
            "Đen", "Trắng", "Xám", "Đỏ", "Cam", "Vàng", "Xanh lá", "Xanh dương", "Tím",
        )
    }
}
