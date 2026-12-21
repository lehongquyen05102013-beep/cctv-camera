package com.example.ai

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Adaptive EMA background + frame-difference connected-component motion detector.
 * Used when no YOLO .onnx model file has been loaded yet, keeping ByteTrack and PTZ tracking
 * responsive on slow, fast, and distant moving targets without fabricating semantic class labels.
 */
class MotionBlobDetector {
    private var prevLuma: IntArray? = null
    private var bgLuma: IntArray? = null
    private var prevW = 0
    private var prevH = 0
    private var warmupFrames = 0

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
        val bg = bgLuma
        if (prev == null || bg == null || prevW != w || prevH != h) {
            prevLuma = luma
            bgLuma = luma.copyOf()
            prevW = w
            prevH = h
            warmupFrames = 1
            return emptyList()
        }

        // Map sensitivity 1..10 -> delta threshold 46..10
        val sens = sensitivity.coerceIn(1, 10)
        val frameDeltaThr = 50 - sens * 4
        val bgDeltaThr = (frameDeltaThr * 1.15f).toInt().coerceAtLeast(12)
        val activeMask = BooleanArray(total)
        var activeTotal = 0

        for (i in 0 until total) {
            val dFrame = abs(luma[i] - prev[i])
            val dBg = abs(luma[i] - bg[i])
            if (dFrame >= frameDeltaThr || dBg >= bgDeltaThr) {
                activeMask[i] = true
                activeTotal++
            }
        }

        prevLuma = luma

        // Handle sudden lighting / IR-cut / keyframe flashes by re-adapting background cleanly
        if (activeTotal > total * 0.55f) {
            for (i in 0 until total) {
                bg[i] = (bg[i] + luma[i]) ushr 1
            }
            return emptyList()
        }

        // Update background slowly on foreground pixels so slow/paused targets stay locked,
        // and faster on static pixels so lighting drift adapts quickly.
        for (i in 0 until total) {
            bg[i] = if (activeMask[i]) {
                (bg[i] * 31 + luma[i]) shr 5
            } else {
                (bg[i] * 7 + luma[i]) shr 3
            }
        }

        if (warmupFrames < 2) {
            warmupFrames++
        }
        if (activeTotal < 5) {
            return emptyList()
        }

        // Finer grid at high sensitivity for distant walkers / small vehicles
        val cellSize = if (sens >= 7) 3 else 4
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
        val minBlobPixels = if (sens >= 8) 6 else 10
        val minArea = if (sens >= 7) 0.0012f else 0.003f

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

                if (blobPixels >= minBlobPixels) {
                    val box = NormBox(
                        x1 = (minX * cellSize).toFloat() / w.toFloat(),
                        y1 = (minY * cellSize).toFloat() / h.toFloat(),
                        x2 = ((maxX + 1) * cellSize).toFloat() / w.toFloat(),
                        y2 = ((maxY + 1) * cellSize).toFloat() / h.toFloat()
                    ).clamped()
                    if (box.area >= minArea && box.area <= 0.85f) {
                        val densityScale = if (sens >= 8) 0.045f else 0.07f
                        val strength = (blobPixels.toFloat() / (total * densityScale)).coerceIn(0.28f, 0.94f)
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

        return detections.sortedByDescending { it.box.area }.take(16)
    }

    fun reset() {
        prevLuma = null
        bgLuma = null
        prevW = 0
        prevH = 0
        warmupFrames = 0
    }
}
