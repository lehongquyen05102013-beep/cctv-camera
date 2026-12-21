package com.example.ai

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Honest on-device connected-component motion blob detector.
 * Used ONLY when no YOLO .onnx model file has been loaded yet, so ByteTrack and PTZ tracking
 * remain functional on real live frames without ever fabricating fake semantic object classes.
 */
class MotionBlobDetector {
    private var prevLuma: IntArray? = null
    private var prevW = 0
    private var prevH = 0

    fun detect(bitmap: Bitmap, sensitivity: Int): List<Detection> {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 4 || h <= 4) return emptyList()

        val total = w * h
        val pixels = IntArray(total)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val luma = IntArray(total)
        for (i in 0 until total) {
            val c = pixels[i]
            luma[i] = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }

        val prev = prevLuma
        prevLuma = luma
        if (prev == null || prevW != w || prevH != h) {
            prevW = w
            prevH = h
            return emptyList()
        }

        // Map sensitivity 1..10 -> pixel luma delta threshold 54..16
        val sens = sensitivity.coerceIn(1, 10)
        val deltaThreshold = 58 - sens * 4
        val activeMask = BooleanArray(total)
        var activeTotal = 0
        for (i in 0 until total) {
            if (abs(luma[i] - prev[i]) >= deltaThreshold) {
                activeMask[i] = true
                activeTotal++
            }
        }
        // Ignore global lighting flicker (>60% changed pixels)
        if (activeTotal < 8 || activeTotal > total * 0.62f) {
            return emptyList()
        }

        // Group active pixels into coarse grid cells for fast connected-component clustering
        val cellSize = 4
        val gw = (w + cellSize - 1) / cellSize
        val gh = (h + cellSize - 1) / cellSize
        val cellHits = IntArray(gw * gh)
        for (y in 0 until h) {
            val gy = y / cellSize
            val rowOff = y * w
            for (x in 0 until w) {
                if (activeMask[rowOff + x]) {
                    cellHits[gy * gw + (x / cellSize)]++
                }
            }
        }

        val minCellHits = if (sens >= 8) 2 else 3
        val visited = BooleanArray(gw * gh)
        val queue = IntArray(gw * gh)
        val detections = mutableListOf<Detection>()

        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                val startIdx = gy * gw + gx
                if (visited[startIdx] || cellHits[startIdx] < minCellHits) continue

                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                var minX = gx
                var maxX = gx
                var minY = gy
                var maxY = gy
                var blobPixels = 0

                while (head < tail) {
                    val cur = queue[head++]
                    val cy = cur / gw
                    val cx = cur % gw
                    blobPixels += cellHits[cur]
                    minX = min(minX, cx)
                    maxX = max(maxX, cx)
                    minY = min(minY, cy)
                    maxY = max(maxY, cy)

                    for (ny in max(0, cy - 1)..min(gh - 1, cy + 1)) {
                        for (nx in max(0, cx - 1)..min(gw - 1, cx + 1)) {
                            val ni = ny * gw + nx
                            if (!visited[ni] && cellHits[ni] >= minCellHits) {
                                visited[ni] = true
                                queue[tail++] = ni
                            }
                        }
                    }
                }

                if (blobPixels >= 10) {
                    val box = NormBox(
                        x1 = (minX * cellSize).toFloat() / w.toFloat(),
                        y1 = (minY * cellSize).toFloat() / h.toFloat(),
                        x2 = ((maxX + 1) * cellSize).toFloat() / w.toFloat(),
                        y2 = ((maxY + 1) * cellSize).toFloat() / h.toFloat()
                    ).clamped()
                    if (box.area >= 0.004f && box.area <= 0.85f) {
                        // Confidence reflects normalized pixel-density intensity, never fake class probability
                        val strength = (blobPixels.toFloat() / (total * 0.08f)).coerceIn(0.25f, 0.92f)
                        detections.add(
                            Detection(
                                box = box,
                                classId = -1,
                                labelVi = "Chuyển động",
                                labelEn = "motion",
                                category = TargetCategory.OTHER,
                                confidence = strength,
                                source = DetectionSource.MOTION_BLOB
                            )
                        )
                    }
                }
            }
        }

        return detections.sortedByDescending { it.box.area }.take(12)
    }

    fun reset() {
        prevLuma = null
        prevW = 0
        prevH = 0
    }
}
