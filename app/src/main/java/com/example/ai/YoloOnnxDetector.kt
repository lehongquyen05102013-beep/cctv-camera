package com.example.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Real on-device YOLO object detector powered by ONNX Runtime Mobile.
 * Supports:
 *  - YOLOv8 / YOLOv11 transposed output: [1, 4 + numClasses, numBoxes] (up to 512 classes)
 *  - YOLOv5 / YOLOv7 output:            [1, numBoxes, 5 + numClasses] (objectness * class prob)
 *  - End-to-end NMS-free YOLO output:   [1, numBoxes, 6] (x1, y1, x2, y2, score, classId)
 *  - NCHW [1, 3, H, W] and NHWC [1, H, W, 3] inputs, plus hardware bitmap copy safety
 *  - Batch-level coordinate-scale detection (normalized [0..1] vs pixel [0..targetSize])
 */
class YoloOnnxDetector : AutoCloseable {
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputName: String = ""
    private var modelInputSize: Int = 640
    private var isDynamicShape: Boolean = false
    private var isNhwcInput: Boolean = false
    private var loadedPath: String = ""
    private var loadedUseNnapi: Boolean = false
    private var lastErrorMessage: String = ""

    // Reusable letterbox canvas & buffers to avoid GC churn per frame
    private var letterboxBitmap: Bitmap? = null
    private var letterboxPixels: IntArray? = null
    private var inputFloatArray: FloatArray? = null
    private var cachedBufferSize: Int = 0

    val isLoaded: Boolean get() = session != null
    val activeModelPath: String get() = loadedPath
    val activeModelName: String get() = loadedPath.substringAfterLast('/').ifBlank { "" }
    val lastError: String get() = lastErrorMessage

    @Synchronized
    fun ensureLoaded(modelPath: String, useNnapi: Boolean): Boolean {
        if (modelPath.isBlank()) {
            close()
            lastErrorMessage = ""
            return false
        }
        val file = File(modelPath)
        if (!file.exists() || !file.isFile || file.length() < 1024L) {
            close()
            lastErrorMessage = "Tệp model ONNX không tồn tại hoặc quá nhỏ."
            return false
        }
        if (session != null && loadedPath == modelPath && loadedUseNnapi == useNnapi) {
            return true
        }
        close()
        return try {
            val ortEnv = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
                setIntraOpNumThreads(threads)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                if (useNnapi) {
                    runCatching { addNnapi() }
                }
            }
            val ortSession = ortEnv.createSession(modelPath, opts)
            val firstInput = ortSession.inputInfo.entries.firstOrNull()
                ?: throw IllegalStateException("Model ONNX không có đầu vào tensor.")
            val tensorInfo = firstInput.value.info as? TensorInfo
            val shape = tensorInfo?.shape ?: longArrayOf(1, 3, 640, 640)
            val nhwc = shape.size >= 4 && shape[3] == 3L && shape[1] != 3L
            val hDim = if (shape.size >= 4) (if (nhwc) shape[1] else shape[2]) else 640L
            val wDim = if (shape.size >= 4) (if (nhwc) shape[2] else shape[3]) else 640L
            isNhwcInput = nhwc
            isDynamicShape = hDim <= 0L || wDim <= 0L
            modelInputSize = when {
                hDim > 0L -> hDim.toInt().coerceIn(160, 1280)
                else -> 640
            }
            env = ortEnv
            session = ortSession
            inputName = firstInput.key
            loadedPath = modelPath
            loadedUseNnapi = useNnapi
            lastErrorMessage = ""
            true
        } catch (t: Throwable) {
            close()
            lastErrorMessage = "Không thể nạp ONNX: ${t.message ?: t.javaClass.simpleName}"
            false
        }
    }

    @Synchronized
    fun detect(
        bitmap: Bitmap,
        requestedInputSize: Int,
        minConfidence: Float,
        allowedCategories: Set<String>
    ): List<Detection> {
        val activeSession = session ?: return emptyList()
        val activeEnv = env ?: return emptyList()
        val targetSize = if (isDynamicShape) {
            requestedInputSize.coerceIn(320, 640)
        } else {
            modelInputSize
        }

        ensureBuffers(targetSize)
        val lbBmp = letterboxBitmap ?: return emptyList()
        val pixels = letterboxPixels ?: return emptyList()
        val tensorData = inputFloatArray ?: return emptyList()

        // Guard against HARDWARE bitmaps which throw inside Canvas.drawBitmap
        val softBmp = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }

        val srcW = softBmp.width.toFloat().coerceAtLeast(1f)
        val srcH = softBmp.height.toFloat().coerceAtLeast(1f)
        val scale = min(targetSize / srcW, targetSize / srcH)
        val newW = srcW * scale
        val newH = srcH * scale
        val padX = (targetSize - newW) * 0.5f
        val padY = (targetSize - newH) * 0.5f

        val canvas = Canvas(lbBmp)
        canvas.drawColor(Color.rgb(114, 114, 114))
        canvas.drawBitmap(softBmp, null, RectF(padX, padY, padX + newW, padY + newH), null)
        if (softBmp !== bitmap && !softBmp.isRecycled) {
            softBmp.recycle()
        }

        lbBmp.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
        val planeSize = targetSize * targetSize
        val inv255 = 1f / 255f
        if (isNhwcInput) {
            for (i in 0 until planeSize) {
                val c = pixels[i]
                val base = i * 3
                tensorData[base] = ((c shr 16) and 0xFF) * inv255
                tensorData[base + 1] = ((c shr 8) and 0xFF) * inv255
                tensorData[base + 2] = (c and 0xFF) * inv255
            }
        } else {
            for (i in 0 until planeSize) {
                val c = pixels[i]
                tensorData[i] = ((c shr 16) and 0xFF) * inv255
                tensorData[planeSize + i] = ((c shr 8) and 0xFF) * inv255
                tensorData[planeSize * 2 + i] = (c and 0xFF) * inv255
            }
        }

        val tensorShape = if (isNhwcInput) {
            longArrayOf(1L, targetSize.toLong(), targetSize.toLong(), 3L)
        } else {
            longArrayOf(1L, 3L, targetSize.toLong(), targetSize.toLong())
        }
        val rawDetections = ArrayList<Detection>(32)
        val lowGate = (minConfidence * 0.45f).coerceIn(0.12f, 0.35f) // keeps low-conf pool for ByteTrack stage-2

        var inputTensor: OnnxTensor? = null
        var results: OrtSession.Result? = null
        try {
            inputTensor = OnnxTensor.createTensor(activeEnv, FloatBuffer.wrap(tensorData), tensorShape)
            results = activeSession.run(mapOf(inputName to inputTensor))
            val outVal = results.get(0).value
            parseOutput(
                value = outVal,
                targetSize = targetSize.toFloat(),
                padX = padX,
                padY = padY,
                scale = scale,
                srcW = srcW,
                srcH = srcH,
                lowGate = lowGate,
                allowedCategories = allowedCategories,
                out = rawDetections
            )
            lastErrorMessage = ""
        } catch (t: Throwable) {
            lastErrorMessage = "Lỗi suy luận ONNX: ${t.message ?: t.javaClass.simpleName}"
            return emptyList()
        } finally {
            runCatching { results?.close() }
            runCatching { inputTensor?.close() }
        }

        return applyClassAwareNms(rawDetections, iouThreshold = 0.45f, maxDetections = 48)
    }

    private fun parseOutput(
        value: Any?,
        targetSize: Float,
        padX: Float,
        padY: Float,
        scale: Float,
        srcW: Float,
        srcH: Float,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        val batch = value as? Array<*> ?: return
        val first = batch.firstOrNull() as? Array<*> ?: return
        if (first.isEmpty()) return
        val row0 = first[0] as? FloatArray ?: return

        val dim1 = first.size
        val dim2 = row0.size
        if (dim2 <= 0) return

        // Layout A: End-to-end NMS-free YOLO [1, N, 6] => (x1, y1, x2, y2, score, classId)
        if (dim2 == 6) {
            var maxCoord = 0f
            for (i in 0 until dim1) {
                val r = first[i] as? FloatArray ?: continue
                if (r.size < 6) continue
                maxCoord = max(maxCoord, max(r[2], r[3]))
            }
            val factor = if (maxCoord <= 2.0f) targetSize else 1f
            for (i in 0 until dim1) {
                val r = first[i] as? FloatArray ?: continue
                if (r.size < 6) continue
                val score = r[4]
                if (score < lowGate) continue
                val clsId = r[5].toInt()
                val info = CocoLabels.lookup(clsId)
                if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
                val box = unletterboxCorners(r[0] * factor, r[1] * factor, r[2] * factor, r[3] * factor, padX, padY, scale, srcW, srcH)
                if (box.area >= 0.0005f) {
                    out.add(Detection(box, clsId, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
                }
            }
            return
        }

        // Layout B: YOLOv8 / YOLOv11 transposed [1, 4 + C, N] (up to 512 classes)
        if (dim1 in 5..516 && dim2 > dim1) {
            val numClasses = dim1 - 4
            val numAnchors = dim2
            val cxRow = first[0] as? FloatArray ?: return
            val cyRow = first[1] as? FloatArray ?: return
            val wRow = first[2] as? FloatArray ?: return
            val hRow = first[3] as? FloatArray ?: return
            val factor = detectCenterScaleFactor(cxRow, cyRow, wRow, hRow, numAnchors, targetSize)

            for (a in 0 until numAnchors) {
                var bestCls = -1
                var bestScore = lowGate
                for (c in 0 until numClasses) {
                    val clsRow = first[4 + c] as? FloatArray ?: continue
                    val sc = clsRow[a]
                    if (sc > bestScore) {
                        bestScore = sc
                        bestCls = c
                    }
                }
                if (bestCls < 0) continue
                val info = CocoLabels.lookup(bestCls)
                if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
                val box = unletterboxCenter(
                    cxRow[a] * factor, cyRow[a] * factor, wRow[a] * factor, hRow[a] * factor,
                    padX, padY, scale, srcW, srcH
                )
                if (box.area >= 0.0005f) {
                    out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, bestScore.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
                }
            }
            return
        }

        // Layout C: YOLOv5 / YOLOv7 [1, N, 5 + C] (obj * classProb)
        if (dim2 >= 6) {
            val numClasses = dim2 - 5
            var maxCoord = 0f
            val sampleLimit = min(dim1, 256)
            for (i in 0 until sampleLimit) {
                val r = first[i] as? FloatArray ?: continue
                if (r.size < 4) continue
                maxCoord = max(maxCoord, max(max(r[0], r[1]), max(r[2], r[3])))
            }
            val factor = if (maxCoord <= 2.0f) targetSize else 1f

            for (i in 0 until dim1) {
                val r = first[i] as? FloatArray ?: continue
                if (r.size < dim2) continue
                val obj = r[4]
                if (obj < lowGate) continue
                var bestCls = -1
                var bestProb = 0f
                for (c in 0 until numClasses) {
                    val p = r[5 + c]
                    if (p > bestProb) {
                        bestProb = p
                        bestCls = c
                    }
                }
                val score = obj * bestProb
                if (bestCls < 0 || score < lowGate) continue
                val info = CocoLabels.lookup(bestCls)
                if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
                val box = unletterboxCenter(
                    r[0] * factor, r[1] * factor, r[2] * factor, r[3] * factor,
                    padX, padY, scale, srcW, srcH
                )
                if (box.area >= 0.0005f) {
                    out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
                }
            }
        }
    }

    private fun detectCenterScaleFactor(
        cxRow: FloatArray,
        cyRow: FloatArray,
        wRow: FloatArray,
        hRow: FloatArray,
        numAnchors: Int,
        targetSize: Float
    ): Float {
        var maxCoord = 0f
        val step = max(1, numAnchors / 128)
        var i = 0
        while (i < numAnchors) {
            maxCoord = max(maxCoord, max(max(cxRow[i], cyRow[i]), max(wRow[i], hRow[i])))
            if (maxCoord > 2.0f) return 1f
            i += step
        }
        return targetSize
    }

    private fun unletterboxCenter(
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        padX: Float,
        padY: Float,
        scale: Float,
        srcW: Float,
        srcH: Float
    ): NormBox {
        val x1 = ((cx - w * 0.5f) - padX) / scale / srcW
        val y1 = ((cy - h * 0.5f) - padY) / scale / srcH
        val x2 = ((cx + w * 0.5f) - padX) / scale / srcW
        val y2 = ((cy + h * 0.5f) - padY) / scale / srcH
        return NormBox(x1, y1, x2, y2).clamped()
    }

    private fun unletterboxCorners(
        x1Px: Float,
        y1Px: Float,
        x2Px: Float,
        y2Px: Float,
        padX: Float,
        padY: Float,
        scale: Float,
        srcW: Float,
        srcH: Float
    ): NormBox {
        val x1 = (x1Px - padX) / scale / srcW
        val y1 = (y1Px - padY) / scale / srcH
        val x2 = (x2Px - padX) / scale / srcW
        val y2 = (y2Px - padY) / scale / srcH
        return NormBox(x1, y1, x2, y2).clamped()
    }

    private fun applyClassAwareNms(
        detections: List<Detection>,
        iouThreshold: Float,
        maxDetections: Int
    ): List<Detection> {
        if (detections.size <= 1) return detections
        val sorted = detections.sortedByDescending { it.confidence }
        val kept = ArrayList<Detection>(min(sorted.size, maxDetections))
        val suppressed = BooleanArray(sorted.size)
        for (i in sorted.indices) {
            if (suppressed[i]) continue
            val det = sorted[i]
            kept.add(det)
            if (kept.size >= maxDetections) break
            for (j in (i + 1) until sorted.size) {
                if (!suppressed[j] && sorted[j].classId == det.classId) {
                    if (det.box.iou(sorted[j].box) > iouThreshold) {
                        suppressed[j] = true
                    }
                }
            }
        }
        return kept
    }

    private fun ensureBuffers(size: Int) {
        if (cachedBufferSize == size && letterboxBitmap != null) return
        letterboxBitmap?.recycle()
        letterboxBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        letterboxPixels = IntArray(size * size)
        inputFloatArray = FloatArray(3 * size * size)
        cachedBufferSize = size
    }

    @Synchronized
    override fun close() {
        runCatching { session?.close() }
        session = null
        // Do not close OrtEnvironment globally as ONNX Runtime recommends singleton reuse
        loadedPath = ""
        loadedUseNnapi = false
        isNhwcInput = false
        letterboxBitmap?.recycle()
        letterboxBitmap = null
        letterboxPixels = null
        inputFloatArray = null
        cachedBufferSize = 0
    }
}
