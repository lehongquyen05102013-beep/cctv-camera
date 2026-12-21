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
 *  - YOLOv8 / YOLOv11 transposed output: [1, 4 + numClasses, numBoxes]
 *  - YOLOv5 / YOLOv7 output:            [1, numBoxes, 5 + numClasses] (objectness * class prob)
 *  - End-to-end NMS-free YOLO output:   [1, numBoxes, 6] (x1, y1, x2, y2, score, classId)
 */
class YoloOnnxDetector : AutoCloseable {
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputName: String = ""
    private var modelInputSize: Int = 640
    private var isDynamicShape: Boolean = false
    private var loadedPath: String = ""
    private var loadedUseNnapi: Boolean = false
    private var lastErrorMessage: String = ""

    // Reusable letterbox canvas & buffers to avoid GC churn per frame
    private var letterboxBitmap: Bitmap? = null
    private var letterboxPixels: IntArray? = null
    private var chwArray: FloatArray? = null
    private var cachedBufferSize: Int = 0
    private val filterPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    val isLoaded: Boolean get() = session != null
    val activeModelPath: String get() = loadedPath
    val activeModelName: String get() = loadedPath.substringAfterLast('/').ifBlank { "" }
    val lastError: String get() = lastErrorMessage

    @Synchronized
    fun ensureLoaded(modelPath: String, useNnapi: Boolean): Boolean {
        if (modelPath.isBlank()) {
            close()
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
            val hDim = if (shape.size >= 4) shape[2] else 640L
            val wDim = if (shape.size >= 4) shape[3] else 640L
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
        val chw = chwArray ?: return emptyList()

        // Letterbox resize preserving aspect ratio with bilinear filtering for distant targets
        val srcW = bitmap.width.toFloat().coerceAtLeast(1f)
        val srcH = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = min(targetSize / srcW, targetSize / srcH)
        val newW = srcW * scale
        val newH = srcH * scale
        val padX = (targetSize - newW) * 0.5f
        val padY = (targetSize - newH) * 0.5f

        val canvas = Canvas(lbBmp)
        canvas.drawColor(Color.rgb(114, 114, 114))
        canvas.drawBitmap(bitmap, null, RectF(padX, padY, padX + newW, padY + newH), filterPaint)

        lbBmp.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
        val planeSize = targetSize * targetSize
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = pixels[i]
            chw[i] = ((c shr 16) and 0xFF) * inv255
            chw[planeSize + i] = ((c shr 8) and 0xFF) * inv255
            chw[planeSize * 2 + i] = (c and 0xFF) * inv255
        }

        val tensorShape = longArrayOf(1L, 3L, targetSize.toLong(), targetSize.toLong())
        val rawDetections = mutableListOf<Detection>()
        // Keep low-conf pool for ByteTrack stage-2 occlusion/distant recovery
        val lowGate = (minConfidence * 0.45f).coerceIn(0.08f, 0.30f)

        var inputTensor: OnnxTensor? = null
        var results: OrtSession.Result? = null
        try {
            inputTensor = OnnxTensor.createTensor(activeEnv, FloatBuffer.wrap(chw), tensorShape)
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

        return applyClassAwareNms(rawDetections, iouThreshold = 0.50f, maxDetections = 60)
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

        val filterByClass = allowedCategories.isNotEmpty() && allowedCategories.size < TargetCategory.entries.size
        val minArea = 0.00020f

        // Layout A: End-to-end NMS-free YOLO [1, N, 6] => (x1, y1, x2, y2, score, classId)
        if (dim2 == 6) {
            for (i in 0 until dim1) {
                val r = first[i] as? FloatArray ?: continue
                val score = r[4]
                if (score < lowGate) continue
                val clsId = r[5].toInt()
                val info = CocoLabels.lookup(clsId)
                if (filterByClass && info.category.code !in allowedCategories) continue
                val box = unletterboxCorners(r[0], r[1], r[2], r[3], targetSize, padX, padY, scale, srcW, srcH)
                if (box.area >= minArea) {
                    out.add(Detection(box, clsId, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
                }
            }
            return
        }

        // Layout B: YOLOv8 / YOLOv11 transposed [1, 4 + C, N]
        if (dim1 in 5..120 && dim2 > dim1) {
            val numClasses = dim1 - 4
            val numAnchors = dim2
            val cxRow = first[0] as FloatArray
            val cyRow = first[1] as FloatArray
            val wRow = first[2] as FloatArray
            val hRow = first[3] as FloatArray
            // Pre-compute class rows & active class indices once per frame instead of 8,400x
            val activeClassIds = (0 until numClasses).filter { c ->
                !filterByClass || CocoLabels.lookup(c).category.code in allowedCategories
            }.toIntArray()
            if (activeClassIds.isEmpty()) return
            val classRows = Array(numClasses) { c -> first[4 + c] as FloatArray }

            for (a in 0 until numAnchors) {
                var bestCls = -1
                var bestScore = lowGate
                for (c in activeClassIds) {
                    val sc = classRows[c][a]
                    if (sc > bestScore) {
                        bestScore = sc
                        bestCls = c
                    }
                }
                if (bestCls < 0) continue
                val info = CocoLabels.lookup(bestCls)
                val box = unletterboxCenter(cxRow[a], cyRow[a], wRow[a], hRow[a], targetSize, padX, padY, scale, srcW, srcH)
                if (box.area >= minArea) {
                    out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, bestScore.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
                }
            }
            return
        }

        // Layout C: YOLOv5 / YOLOv7 [1, N, 5 + C] (obj * classProb)
        if (dim2 >= 6) {
            val numClasses = dim2 - 5
            val activeClassIds = (0 until numClasses).filter { c ->
                !filterByClass || CocoLabels.lookup(c).category.code in allowedCategories
            }.toIntArray()
            if (activeClassIds.isEmpty()) return

            for (i in 0 until dim1) {
                val r = first[i] as? FloatArray ?: continue
                val obj = r[4]
                if (obj < lowGate) continue
                var bestCls = -1
                var bestProb = 0f
                for (c in activeClassIds) {
                    val p = r[5 + c]
                    if (p > bestProb) {
                        bestProb = p
                        bestCls = c
                    }
                }
                val score = obj * bestProb
                if (bestCls < 0 || score < lowGate) continue
                val info = CocoLabels.lookup(bestCls)
                val box = unletterboxCenter(r[0], r[1], r[2], r[3], targetSize, padX, padY, scale, srcW, srcH)
                if (box.area >= minArea) {
                    out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
                }
            }
        }
    }

    private fun unletterboxCenter(
        cxRaw: Float,
        cyRaw: Float,
        wRaw: Float,
        hRaw: Float,
        targetSize: Float,
        padX: Float,
        padY: Float,
        scale: Float,
        srcW: Float,
        srcH: Float
    ): NormBox {
        // Support models that output normalized [0..1] OR pixel [0..targetSize]
        val factor = if (wRaw <= 1.5f && hRaw <= 1.5f && cxRaw <= 1.5f && cyRaw <= 1.5f) targetSize else 1f
        val cx = cxRaw * factor
        val cy = cyRaw * factor
        val w = wRaw * factor
        val h = hRaw * factor
        val x1 = ((cx - w * 0.5f) - padX) / scale / srcW
        val y1 = ((cy - h * 0.5f) - padY) / scale / srcH
        val x2 = ((cx + w * 0.5f) - padX) / scale / srcW
        val y2 = ((cy + h * 0.5f) - padY) / scale / srcH
        return NormBox(x1, y1, x2, y2).clamped()
    }

    private fun unletterboxCorners(
        x1Raw: Float,
        y1Raw: Float,
        x2Raw: Float,
        y2Raw: Float,
        targetSize: Float,
        padX: Float,
        padY: Float,
        scale: Float,
        srcW: Float,
        srcH: Float
    ): NormBox {
        val factor = if (x2Raw <= 1.5f && y2Raw <= 1.5f) targetSize else 1f
        val x1 = (x1Raw * factor - padX) / scale / srcW
        val y1 = (y1Raw * factor - padY) / scale / srcH
        val x2 = (x2Raw * factor - padX) / scale / srcW
        val y2 = (y2Raw * factor - padY) / scale / srcH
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
        chwArray = FloatArray(3 * size * size)
        cachedBufferSize = size
    }

    @Synchronized
    override fun close() {
        runCatching { session?.close() }
        session = null
        // Do not close OrtEnvironment globally as ONNX Runtime recommends singleton reuse
        loadedPath = ""
        loadedUseNnapi = false
        letterboxBitmap?.recycle()
        letterboxBitmap = null
        letterboxPixels = null
        chwArray = null
        cachedBufferSize = 0
    }
}
