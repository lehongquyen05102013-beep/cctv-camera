package com.example.ai

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.min

/**
 * Multi-variant on-device YOLO detector powered by ONNX Runtime Mobile.
 *
 * Supported model families & exports:
 *  - YOLOv3 / v4 / v5 / v6 / v7 / YOLOX / Darknet ([1, N, 5+C])
 *  - YOLOv8 / v9 / v10 / v11 / v12 / v26 (n/s/m/l/x/c/e): [1, 4+C, N] or [1, N, 4+C]
 *  - End-to-end NMS-free: [1, N, 6], [N, 6], [N, 7] (YOLOv7 end2end)
 *  - YOLO-Seg (bbox extraction): [1, 4+C+M, N] + [1, M, mh, mw]
 *  - YOLO-Pose (person bbox): [1, 5+3K, N]
 *  - RT-DETR / DETR / YOLO-NAS (2-tensor split): boxes + scores
 *  - 3-tensor Split-NMS & 4-tensor TensorRT EfficientNMS
 *
 * Supported input formats:
 *  - FP32, FP16, and UINT8 quantized inputs
 *  - NCHW [1, 3, H, W] and NHWC [1, H, W, 3]
 *  - Square, rectangular (e.g. 384x640), and dynamic input shapes
 *  - Embedded ONNX metadata class names (Ultralytics / Roboflow)
 */
class YoloOnnxDetector : AutoCloseable {
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputName: String = ""
    private var extraInputSpecs: List<Pair<String, TensorInfo>> = emptyList()
    private var inputType: OnnxJavaType = OnnxJavaType.FLOAT
    private var isNhwc: Boolean = false
    private var fixedInputH: Int = 640
    private var fixedInputW: Int = 640
    private var isDynamicShape: Boolean = false
    private var metadata: YoloModelMetadata = YoloModelMetadata()
    private var loadedPath: String = ""
    private var loadedUseNnapi: Boolean = false
    private var lastErrorMessage: String = ""
    private var detectedFormat: YoloOutputFormat = YoloOutputFormat.UNKNOWN

    // Reusable letterbox canvas & buffers to avoid per-frame GC churn
    private var letterboxBitmap: Bitmap? = null
    private var letterboxPixels: IntArray? = null
    private var floatArray: FloatArray? = null
    private var halfArray: ShortArray? = null
    private var byteArray: ByteArray? = null
    private var cachedW: Int = 0
    private var cachedH: Int = 0

    val isLoaded: Boolean get() = session != null
    val activeModelPath: String get() = loadedPath
    val activeModelName: String get() = loadedPath.substringAfterLast('/').ifBlank { "" }
    val activeFormatLabel: String get() = detectedFormat.labelVi
    val activeModelDetail: String
        get() {
            if (session == null) return ""
            val dtype = when (inputType) {
                OnnxJavaType.FLOAT16 -> "FP16"
                OnnxJavaType.UINT8 -> "UINT8"
                else -> "FP32"
            }
            val layout = if (isNhwc) "NHWC" else "NCHW"
            val dims = if (isDynamicShape) "Dynamic" else "${fixedInputW}×$fixedInputH"
            val clsLabel = if (metadata.classCount > 0) "${metadata.classCount} lớp" else "COCO/auto"
            return "$dtype • $layout • $dims • $clsLabel"
        }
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

            // Parse embedded metadata (Ultralytics / Roboflow class names, task, end2end)
            val customMeta = runCatching { ortSession.metadata.customMetadata }.getOrDefault(emptyMap())
            val parsedMeta = YoloMetadataParser.parse(customMeta)
            if (parsedMeta.task == "classify") {
                runCatching { ortSession.close() }
                lastErrorMessage = "Model này là bản phân loại ảnh (classify), không hỗ trợ khoanh vùng tracking."
                return false
            }

            val inputs = ortSession.inputInfo.entries.toList()
            if (inputs.isEmpty()) {
                runCatching { ortSession.close() }
                throw IllegalStateException("Model ONNX không có đầu vào tensor.")
            }

            // Pick the 4D image input tensor (supports RT-DETR models that also have orig_target_sizes!)
            val imageEntry = inputs.firstOrNull { (_, node) ->
                val info = node.info as? TensorInfo
                info != null && info.shape.size == 4
            } ?: inputs.first()

            val tensorInfo = imageEntry.value.info as? TensorInfo
            val shape = tensorInfo?.shape ?: longArrayOf(1, 3, 640, 640)
            val nhwc = shape.size >= 4 && shape[3] == 3L && shape[1] != 3L
            val hDim = when {
                shape.size < 4 -> 640L
                nhwc -> shape[1]
                else -> shape[2]
            }
            val wDim = when {
                shape.size < 4 -> 640L
                nhwc -> shape[2]
                else -> shape[3]
            }

            val dtype = tensorInfo?.type ?: OnnxJavaType.FLOAT
            if (dtype != OnnxJavaType.FLOAT && dtype != OnnxJavaType.FLOAT16 && dtype != OnnxJavaType.UINT8) {
                runCatching { ortSession.close() }
                lastErrorMessage = "Kiểu dữ liệu đầu vào $dtype chưa được hỗ trợ (hỗ trợ FP32, FP16, UINT8)."
                return false
            }

            val extras = inputs
                .filter { it.key != imageEntry.key }
                .mapNotNull { (k, v) -> (v.info as? TensorInfo)?.let { k to it } }

            env = ortEnv
            session = ortSession
            inputName = imageEntry.key
            extraInputSpecs = extras
            inputType = dtype
            isNhwc = nhwc
            isDynamicShape = hDim <= 0L || wDim <= 0L
            fixedInputH = if (hDim > 0L) hDim.toInt().coerceIn(160, 1280) else 640
            fixedInputW = if (wDim > 0L) wDim.toInt().coerceIn(160, 1280) else 640
            metadata = parsedMeta
            loadedPath = modelPath
            loadedUseNnapi = useNnapi
            detectedFormat = YoloOutputFormat.UNKNOWN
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

        val targetW = if (isDynamicShape) requestedInputSize.coerceIn(320, 640) else fixedInputW
        val targetH = if (isDynamicShape) requestedInputSize.coerceIn(320, 640) else fixedInputH

        ensureBuffers(targetW, targetH)
        val lbBmp = letterboxBitmap ?: return emptyList()
        val pixels = letterboxPixels ?: return emptyList()

        // Letterbox resize preserving aspect ratio (supports non-square models like 384x640)
        val srcW = bitmap.width.toFloat().coerceAtLeast(1f)
        val srcH = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = min(targetW / srcW, targetH / srcH)
        val newW = srcW * scale
        val newH = srcH * scale
        val padX = (targetW - newW) * 0.5f
        val padY = (targetH - newH) * 0.5f

        val canvas = Canvas(lbBmp)
        canvas.drawColor(Color.rgb(114, 114, 114))
        canvas.drawBitmap(bitmap, null, RectF(padX, padY, padX + newW, padY + newH), null)
        lbBmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

        val letterbox = LetterboxInfo(
            inputW = targetW.toFloat(),
            inputH = targetH.toFloat(),
            padX = padX,
            padY = padY,
            scale = scale,
            srcW = srcW,
            srcH = srcH
        )
        val lowGate = (minConfidence * 0.45f).coerceIn(0.12f, 0.35f) // keeps low-conf pool for ByteTrack stage-2

        val feedMap = LinkedHashMap<String, OnnxTensor>()
        var results: OrtSession.Result? = null
        return try {
            val mainTensor = createImageInputTensor(activeEnv, pixels, targetW, targetH)
            feedMap[inputName] = mainTensor

            // Populate auxiliary inputs for models like RT-DETR (orig_target_sizes)
            for ((extraName, extraInfo) in extraInputSpecs) {
                buildAuxiliaryTensor(activeEnv, extraName, extraInfo, targetW, targetH)?.let {
                    feedMap[extraName] = it
                }
            }

            results = activeSession.run(feedMap)
            val flatOutputs = extractFlatOutputs(results)
            val parsed = YoloOutputParser.parse(
                outputs = flatOutputs,
                letterbox = letterbox,
                metadata = metadata,
                lowGate = lowGate,
                allowedCategories = allowedCategories,
                maxDetections = 40
            )
            detectedFormat = parsed.format
            if (parsed.format == YoloOutputFormat.UNKNOWN) {
                val shapesDesc = flatOutputs.joinToString { "${it.name}${it.shape.contentToString()}" }
                lastErrorMessage = "Cấu trúc đầu ra ONNX chưa hỗ trợ: $shapesDesc"
            } else {
                lastErrorMessage = ""
            }
            parsed.detections
        } catch (t: Throwable) {
            lastErrorMessage = "Lỗi suy luận ONNX: ${t.message ?: t.javaClass.simpleName}"
            emptyList()
        } finally {
            runCatching { results?.close() }
            feedMap.values.forEach { t -> runCatching { t.close() } }
        }
    }

    private fun createImageInputTensor(
        activeEnv: OrtEnvironment,
        pixels: IntArray,
        w: Int,
        h: Int
    ): OnnxTensor {
        val planeSize = w * h
        val shape = if (isNhwc) {
            longArrayOf(1L, h.toLong(), w.toLong(), 3L)
        } else {
            longArrayOf(1L, 3L, h.toLong(), w.toLong())
        }
        val inv255 = 1f / 255f

        return when (inputType) {
            OnnxJavaType.FLOAT16 -> {
                val dst = halfArray ?: ShortArray(3 * planeSize).also { halfArray = it }
                if (isNhwc) {
                    var idx = 0
                    for (i in 0 until planeSize) {
                        val c = pixels[i]
                        dst[idx++] = HalfFloatCodec.fromFloat(((c shr 16) and 0xFF) * inv255)
                        dst[idx++] = HalfFloatCodec.fromFloat(((c shr 8) and 0xFF) * inv255)
                        dst[idx++] = HalfFloatCodec.fromFloat((c and 0xFF) * inv255)
                    }
                } else {
                    for (i in 0 until planeSize) {
                        val c = pixels[i]
                        dst[i] = HalfFloatCodec.fromFloat(((c shr 16) and 0xFF) * inv255)
                        dst[planeSize + i] = HalfFloatCodec.fromFloat(((c shr 8) and 0xFF) * inv255)
                        dst[planeSize * 2 + i] = HalfFloatCodec.fromFloat((c and 0xFF) * inv255)
                    }
                }
                OnnxTensor.createTensor(activeEnv, ShortBuffer.wrap(dst), shape, OnnxJavaType.FLOAT16)
            }
            OnnxJavaType.UINT8 -> {
                val dst = byteArray ?: ByteArray(3 * planeSize).also { byteArray = it }
                if (isNhwc) {
                    var idx = 0
                    for (i in 0 until planeSize) {
                        val c = pixels[i]
                        dst[idx++] = ((c shr 16) and 0xFF).toByte()
                        dst[idx++] = ((c shr 8) and 0xFF).toByte()
                        dst[idx++] = (c and 0xFF).toByte()
                    }
                } else {
                    for (i in 0 until planeSize) {
                        val c = pixels[i]
                        dst[i] = ((c shr 16) and 0xFF).toByte()
                        dst[planeSize + i] = ((c shr 8) and 0xFF).toByte()
                        dst[planeSize * 2 + i] = (c and 0xFF).toByte()
                    }
                }
                OnnxTensor.createTensor(activeEnv, ByteBuffer.wrap(dst), shape, OnnxJavaType.UINT8)
            }
            else -> {
                val dst = floatArray ?: FloatArray(3 * planeSize).also { floatArray = it }
                if (isNhwc) {
                    var idx = 0
                    for (i in 0 until planeSize) {
                        val c = pixels[i]
                        dst[idx++] = ((c shr 16) and 0xFF) * inv255
                        dst[idx++] = ((c shr 8) and 0xFF) * inv255
                        dst[idx++] = (c and 0xFF) * inv255
                    }
                } else {
                    for (i in 0 until planeSize) {
                        val c = pixels[i]
                        dst[i] = ((c shr 16) and 0xFF) * inv255
                        dst[planeSize + i] = ((c shr 8) and 0xFF) * inv255
                        dst[planeSize * 2 + i] = (c and 0xFF) * inv255
                    }
                }
                OnnxTensor.createTensor(activeEnv, FloatBuffer.wrap(dst), shape)
            }
        }
    }

    private fun buildAuxiliaryTensor(
        activeEnv: OrtEnvironment,
        name: String,
        info: TensorInfo,
        targetW: Int,
        targetH: Int
    ): OnnxTensor? {
        // Support RT-DETR / DETR exports requiring orig_target_sizes = [[H, W]] or [[W, H]]
        val total = info.shape.fold(1L) { acc, d -> acc * if (d <= 0L) 1L else d }.toInt()
        if (total != 2) return null
        val isSizeHint = name.contains("size", ignoreCase = true) || name.contains("shape", ignoreCase = true)
        if (!isSizeHint) return null
        val shape = info.shape.map { if (it <= 0L) 1L else it }.toLongArray()
        val firstVal = targetH
        val secondVal = targetW
        return when (info.type) {
            OnnxJavaType.INT64 -> OnnxTensor.createTensor(activeEnv, java.nio.LongBuffer.wrap(longArrayOf(firstVal.toLong(), secondVal.toLong())), shape)
            OnnxJavaType.INT32 -> OnnxTensor.createTensor(activeEnv, java.nio.IntBuffer.wrap(intArrayOf(firstVal, secondVal)), shape)
            OnnxJavaType.FLOAT -> OnnxTensor.createTensor(activeEnv, FloatBuffer.wrap(floatArrayOf(firstVal.toFloat(), secondVal.toFloat())), shape)
            else -> null
        }
    }

    private fun extractFlatOutputs(results: OrtSession.Result): List<FlatTensor> {
        val list = ArrayList<FlatTensor>(results.size())
        val activeSession = session
        val outputNames = activeSession?.outputNames?.toList().orEmpty()
        for (i in 0 until results.size()) {
            val tensor = results.get(i) as? OnnxTensor ?: continue
            val info = tensor.info ?: continue
            val shape = info.shape ?: continue
            val count = shape.fold(1L) { acc, d -> acc * if (d <= 0L) 0L else d }.toInt()
            if (count <= 0) continue

            val buf = tensor.byteBuffer?.duplicate()?.order(ByteOrder.nativeOrder()) ?: continue
            buf.rewind()
            val floats = FloatArray(count)
            when (info.type) {
                OnnxJavaType.FLOAT -> {
                    val fb = buf.asFloatBuffer()
                    val n = min(count, fb.remaining())
                    fb.get(floats, 0, n)
                }
                OnnxJavaType.FLOAT16 -> {
                    val sb = buf.asShortBuffer()
                    val n = min(count, sb.remaining())
                    for (k in 0 until n) {
                        floats[k] = HalfFloatCodec.toFloat(sb.get(k))
                    }
                }
                OnnxJavaType.INT64 -> {
                    val lb = buf.asLongBuffer()
                    val n = min(count, lb.remaining())
                    for (k in 0 until n) {
                        floats[k] = lb.get(k).toFloat()
                    }
                }
                OnnxJavaType.INT32 -> {
                    val ib = buf.asIntBuffer()
                    val n = min(count, ib.remaining())
                    for (k in 0 until n) {
                        floats[k] = ib.get(k).toFloat()
                    }
                }
                OnnxJavaType.DOUBLE -> {
                    val db = buf.asDoubleBuffer()
                    val n = min(count, db.remaining())
                    for (k in 0 until n) {
                        floats[k] = db.get(k).toFloat()
                    }
                }
                OnnxJavaType.UINT8 -> {
                    val n = min(count, buf.remaining())
                    for (k in 0 until n) {
                        floats[k] = (buf.get(k).toInt() and 0xFF).toFloat()
                    }
                }
                else -> continue
            }
            val name = outputNames.getOrElse(i) { "output_$i" }
            list.add(FlatTensor(name = name, shape = shape, data = floats))
        }
        return list
    }

    private fun ensureBuffers(w: Int, h: Int) {
        if (cachedW == w && cachedH == h && letterboxBitmap != null) return
        letterboxBitmap?.recycle()
        letterboxBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val total = w * h
        letterboxPixels = IntArray(total)
        floatArray = null
        halfArray = null
        byteArray = null
        cachedW = w
        cachedH = h
    }

    @Synchronized
    override fun close() {
        runCatching { session?.close() }
        session = null
        // Do not close OrtEnvironment globally as ONNX Runtime recommends singleton reuse
        extraInputSpecs = emptyList()
        metadata = YoloModelMetadata()
        detectedFormat = YoloOutputFormat.UNKNOWN
        loadedPath = ""
        loadedUseNnapi = false
        letterboxBitmap?.recycle()
        letterboxBitmap = null
        letterboxPixels = null
        floatArray = null
        halfArray = null
        byteArray = null
        cachedW = 0
        cachedH = 0
    }
}
