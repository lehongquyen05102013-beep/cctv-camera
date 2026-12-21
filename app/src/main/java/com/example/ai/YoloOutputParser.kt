package com.example.ai

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin IEEE-754 half-precision (FP16) <-> single-precision (FP32) converter.
 * Lets ONNX Runtime Mobile run FP16-exported YOLO models (common for s/m/l/x sizes)
 * without requiring extra native dependencies.
 */
object HalfFloatCodec {
    fun toFloat(bits: Short): Float {
        val h = bits.toInt() and 0xFFFF
        val sign = (h ushr 15) and 0x1
        var exp = (h ushr 10) and 0x1F
        var mant = h and 0x3FF

        val outSign = sign shl 31
        return when (exp) {
            0 -> {
                if (mant == 0) {
                    Float.fromBits(outSign)
                } else {
                    // Subnormal FP16 -> normalized FP32
                    exp = 1
                    while ((mant and 0x400) == 0) {
                        mant = mant shl 1
                        exp--
                    }
                    mant = mant and 0x3FF
                    val outExp = (exp + (127 - 15)) shl 23
                    val outMant = mant shl 13
                    Float.fromBits(outSign or outExp or outMant)
                }
            }
            31 -> {
                val outExp = 0xFF shl 23
                val outMant = if (mant != 0) (mant shl 13) or 1 else 0
                Float.fromBits(outSign or outExp or outMant)
            }
            else -> {
                val outExp = (exp + (127 - 15)) shl 23
                val outMant = mant shl 13
                Float.fromBits(outSign or outExp or outMant)
            }
        }
    }

    fun fromFloat(value: Float): Short {
        val fbits = value.toRawBits()
        val sign = (fbits ushr 16) and 0x8000
        var exp = ((fbits ushr 23) and 0xFF) - 127 + 15
        var mant = fbits and 0x007FFFFF

        return when {
            exp <= 0 -> {
                if (exp < -10) {
                    sign.toShort()
                } else {
                    mant = mant or 0x00800000
                    val shift = 14 - exp
                    val halfMant = (mant + (1 shl (shift - 1))) ushr shift
                    (sign or halfMant).toShort()
                }
            }
            exp >= 31 -> {
                if (mant != 0 && ((fbits ushr 23) and 0xFF) == 0xFF) {
                    (sign or 0x7E00).toShort() // NaN
                } else {
                    (sign or 0x7C00).toShort() // Inf
                }
            }
            else -> {
                val rounded = (mant + 0x00001000)
                if ((rounded and 0x00800000) != 0) {
                    exp += 1
                    mant = 0
                } else {
                    mant = rounded
                }
                if (exp >= 31) {
                    (sign or 0x7C00).toShort()
                } else {
                    (sign or (exp shl 10) or (mant ushr 13)).toShort()
                }
            }
        }
    }
}

/**
 * Metadata extracted from ONNX model customMetadataMap (Ultralytics, Roboflow, YOLOv5/v8/v11/v12/v26).
 */
data class YoloModelMetadata(
    val names: Map<Int, String> = emptyMap(),
    val task: String = "",
    val end2End: Boolean = false
) {
    val classCount: Int get() = names.size
}

object YoloMetadataParser {
    private val dictEntryRegex = Regex("""["']?(\d+)["']?\s*:\s*(?:'([^']*)'|"([^"]*)")""")
    private val listEntryRegex = Regex("""'([^']*)'|"([^"]*)"""")

    fun parse(rawMap: Map<String, String>): YoloModelMetadata {
        if (rawMap.isEmpty()) return YoloModelMetadata()
        val task = rawMap["task"].orEmpty().trim().lowercase()
        val end2End = rawMap["end2end"].orEmpty().equals("true", ignoreCase = true) ||
            rawMap["nms"].orEmpty().equals("true", ignoreCase = true)
        val rawNames = rawMap["names"] ?: rawMap["labels"] ?: rawMap["classes"] ?: ""
        val names = parseNames(rawNames)
        return YoloModelMetadata(names = names, task = task, end2End = end2End)
    }

    fun parseNames(raw: String): Map<Int, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyMap()

        // Dict style: {0: 'person', 1: 'bicycle', ...} or {"0": "person", ...}
        if (trimmed.startsWith("{")) {
            val out = LinkedHashMap<Int, String>()
            for (m in dictEntryRegex.findAll(trimmed)) {
                val id = m.groupValues[1].toIntOrNull() ?: continue
                val label = m.groupValues[2].ifEmpty { m.groupValues[3] }.trim()
                if (label.isNotEmpty()) out[id] = label
            }
            if (out.isNotEmpty()) return out
        }

        // List style: ['person', 'bicycle', ...]
        if (trimmed.startsWith("[")) {
            val out = LinkedHashMap<Int, String>()
            var idx = 0
            for (m in listEntryRegex.findAll(trimmed)) {
                val label = m.groupValues[1].ifEmpty { m.groupValues[2] }.trim()
                if (label.isNotEmpty()) {
                    out[idx] = label
                    idx++
                }
            }
            if (out.isNotEmpty()) return out
        }

        // Plain newline / comma separated fallback
        val lines = if (trimmed.contains('\n')) trimmed.lines() else trimmed.split(',')
        if (lines.size >= 1) {
            val out = LinkedHashMap<Int, String>()
            lines.forEachIndexed { idx, line ->
                val clean = line.trim().trim('"', '\'')
                if (clean.isNotEmpty() && !clean.contains(':')) {
                    out[idx] = clean
                }
            }
            if (out.isNotEmpty()) return out
        }
        return emptyMap()
    }
}

object YoloClassResolver {
    private val cocoByEnglish: Map<String, CocoClassInfo> by lazy {
        CocoLabels.classes.associateBy { it.labelEn.lowercase() }
    }

    fun resolve(classId: Int, metadata: YoloModelMetadata): CocoClassInfo {
        val metaName = metadata.names[classId]
        if (!metaName.isNullOrBlank()) {
            val norm = metaName.trim().lowercase().replace('_', ' ').replace('-', ' ')
            cocoByEnglish[norm]?.let { coco ->
                return CocoClassInfo(classId, metaName, coco.labelVi, coco.category)
            }
            return classifyCustomLabel(classId, metaName, norm)
        }
        if (metadata.names.isEmpty()) {
            return CocoLabels.lookup(classId)
        }
        return CocoClassInfo(classId, "class_$classId", "Đối tượng #$classId", TargetCategory.OTHER)
    }

    private fun classifyCustomLabel(classId: Int, raw: String, norm: String): CocoClassInfo {
        return when {
            norm in setOf("person", "human", "pedestrian", "people", "man", "woman", "child", "worker", "nguoi") ->
                CocoClassInfo(classId, raw, "Người", TargetCategory.PERSON)
            norm in setOf("car", "automobile", "sedan", "suv", "taxi", "hatchback", "jeep", "vehicle", "oto", "xe hoi") ->
                CocoClassInfo(classId, raw, "Ô tô", TargetCategory.CAR)
            norm in setOf("motorcycle", "motorbike", "moto", "scooter", "moped", "xe may") ->
                CocoClassInfo(classId, raw, "Xe máy", TargetCategory.MOTORCYCLE)
            norm in setOf("bicycle", "bike", "cyclist", "xe dap") ->
                CocoClassInfo(classId, raw, "Xe đạp", TargetCategory.BICYCLE)
            norm in setOf("bus", "truck", "van", "pickup", "lorry", "trailer", "train", "boat", "ambulance", "fire truck") ->
                CocoClassInfo(classId, raw, raw.replaceFirstChar { it.uppercase() }, TargetCategory.VEHICLE_OTHER)
            norm in setOf("dog", "cat", "bird", "horse", "cow", "sheep", "animal", "pet", "bear", "deer", "goat", "pig", "chicken") ->
                CocoClassInfo(classId, raw, raw.replaceFirstChar { it.uppercase() }, TargetCategory.ANIMAL)
            else ->
                CocoClassInfo(classId, raw, raw, TargetCategory.OTHER)
        }
    }
}

enum class YoloOutputFormat(val labelVi: String) {
    UNKNOWN("Chưa rõ"),
    YOLO_V8_TRANSPOSED("YOLOv8/v9/v11/v12 [1,4+C,N]"),
    YOLO_V8_ROW_MAJOR("YOLOv8/v9/v11/v12 [1,N,4+C]"),
    YOLO_V5_V7_OBJ("YOLOv5/v6/v7/YOLOX [1,N,5+C]"),
    YOLO_END2END_6("YOLO NMS-free [N,6]"),
    YOLO_V7_END2END_7("YOLOv7 End-to-End [N,7]"),
    YOLO_SEG_BBOX("YOLO-Seg (lấy hộp) [1,4+C+M,N]"),
    YOLO_POSE_BBOX("YOLO-Pose (người) [1,5+3K,N]"),
    SPLIT_2_TENSOR("DETR/RT-DETR/YOLO-NAS (2 đầu ra)"),
    SPLIT_3_TENSOR("Split-NMS (3 đầu ra)"),
    EFFICIENT_NMS_4("EfficientNMS (4 đầu ra)")
}

data class FlatTensor(
    val name: String,
    val shape: LongArray,
    val data: FloatArray
) {
    val rank: Int get() = shape.size
    val totalElements: Int get() = data.size

    fun dim(index: Int): Int {
        if (index < 0 || index >= shape.size) return 0
        return shape[index].toInt()
    }
}

data class LetterboxInfo(
    val inputW: Float,
    val inputH: Float,
    val padX: Float,
    val padY: Float,
    val scale: Float,
    val srcW: Float,
    val srcH: Float
)

data class YoloParseResult(
    val detections: List<Detection>,
    val format: YoloOutputFormat,
    val alreadyNmsFiltered: Boolean
)

/**
 * Multi-format YOLO ONNX output parser supporting:
 *  - YOLOv3/v4/v5/v6/v7/YOLOX/Darknet: [1,N,5+C] / [N,5+C]
 *  - YOLOv8/v9/v10/v11/v12/v26:       [1,4+C,N] / [4+C,N] / [1,N,4+C] / [N,4+C]
 *  - End-to-end NMS-free:             [1,N,6] / [N,6] (both score,cls and cls,score orders)
 *  - YOLOv7 end-to-end:               [N,7] / [1,N,7] (batch,x1,y1,x2,y2,cls,score)
 *  - YOLO-Seg bbox extraction:        [1,4+C+M,N] + [1,M,mh,mw]
 *  - YOLO-Pose person bbox:           [1,5+3K,N] (e.g. 56 = 4+1+17*3)
 *  - RT-DETR / DETR / YOLO-NAS split: [1,N,4] + [1,N,C]
 *  - 3-output Split-NMS:              boxes + scores + classes
 *  - 4-output TensorRT EfficientNMS:  num_dets + boxes + scores + classes
 */
object YoloOutputParser {

    fun parse(
        outputs: List<FlatTensor>,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        maxDetections: Int = 40
    ): YoloParseResult {
        if (outputs.isEmpty()) {
            return YoloParseResult(emptyList(), YoloOutputFormat.UNKNOWN, false)
        }
        val out = ArrayList<Detection>(32)

        // 1) 4-output EfficientNMS / YOLO-NAS / YOLOv7 TensorRT
        if (outputs.size >= 4) {
            parseEfficientNms4(outputs, letterbox, metadata, lowGate, allowedCategories, out)?.let { fmt ->
                return YoloParseResult(out.take(maxDetections), fmt, alreadyNmsFiltered = true)
            }
        }

        // 2) 3-output Split-NMS: boxes [N,4] + scores [N] + classes [N]
        if (outputs.size >= 3) {
            parseSplitNms3(outputs, letterbox, metadata, lowGate, allowedCategories, out)?.let { fmt ->
                return YoloParseResult(out.take(maxDetections), fmt, alreadyNmsFiltered = true)
            }
        }

        // 3) 2-output YOLO-Seg: output0 [1,4+C+M,N] + output1 [1,M,mh,mw] (rank 4 mask proto)
        if (outputs.size >= 2) {
            val proto = outputs.firstOrNull { it.rank == 4 }
            val detTensor = outputs.firstOrNull { it.rank in 2..3 && it !== proto }
            if (proto != null && detTensor != null) {
                val maskChannels = proto.dim(1).coerceAtLeast(1)
                if (parseTransposedWithMaskOrCls(detTensor, maskChannels, letterbox, metadata, lowGate, allowedCategories, out)) {
                    val kept = applyClassAwareNms(out, 0.45f, maxDetections)
                    return YoloParseResult(kept, YoloOutputFormat.YOLO_SEG_BBOX, alreadyNmsFiltered = false)
                }
            }
        }

        // 4) 2-output DETR / RT-DETR / YOLO-NAS / YOLOv6-split: boxes [1,N,4] + scores [1,N,C]
        if (outputs.size >= 2) {
            parseSplit2Tensor(outputs, letterbox, metadata, lowGate, allowedCategories, out)?.let { fmt ->
                val kept = applyClassAwareNms(out, 0.45f, maxDetections)
                return YoloParseResult(kept, fmt, alreadyNmsFiltered = false)
            }
        }

        // 5) Primary single-tensor layouts
        val primary = outputs[0]
        val shape = primary.shape
        val (dim1, dim2) = when {
            shape.size >= 3 -> shape[1].toInt() to shape[2].toInt()
            shape.size == 2 -> shape[0].toInt() to shape[1].toInt()
            else -> return YoloParseResult(emptyList(), YoloOutputFormat.UNKNOWN, false)
        }
        if (dim1 <= 0 || dim2 <= 0) {
            return YoloParseResult(emptyList(), YoloOutputFormat.UNKNOWN, false)
        }
        val data = primary.data
        if (data.size < dim1 * dim2) {
            return YoloParseResult(emptyList(), YoloOutputFormat.UNKNOWN, false)
        }

        // 5a) YOLOv7 end-to-end [N, 7] or [1, N, 7]
        if (dim2 == 7) {
            parseEnd2End7(data, dim1, letterbox, metadata, lowGate, allowedCategories, out)
            return YoloParseResult(out.take(maxDetections), YoloOutputFormat.YOLO_V7_END2END_7, alreadyNmsFiltered = true)
        }

        // 5b) End-to-end NMS-free [N, 6] or [1, N, 6]
        if (dim2 == 6) {
            parseEnd2End6(data, dim1, letterbox, metadata, lowGate, allowedCategories, out)
            return YoloParseResult(out.take(maxDetections), YoloOutputFormat.YOLO_END2END_6, alreadyNmsFiltered = true)
        }

        // 5c) Pose model (e.g. YOLOv8/v11-pose [1, 56, 8400])
        if (metadata.task == "pose" || (dim1 in 20..80 && dim2 > dim1 && (dim1 - 5) % 3 == 0 && metadata.classCount <= 1 && dim1 == 56)) {
            parsePoseTransposed(data, dim1, dim2, letterbox, metadata, lowGate, allowedCategories, out)
            val kept = applyClassAwareNms(out, 0.45f, maxDetections)
            return YoloParseResult(kept, YoloOutputFormat.YOLO_POSE_BBOX, alreadyNmsFiltered = false)
        }

        val rowMajorNoObjMatch = (metadata.classCount > 0 && dim2 == 4 + metadata.classCount) ||
            (dim2 == 84 && dim1 != 4 && dim1 != 5)
        val rowMajorWithObjMatch = (metadata.classCount > 0 && dim2 == 5 + metadata.classCount) ||
            (dim2 == 85 && dim1 != 4 && dim1 != 5)
        val isTransposedShape = dim1 >= 5 && dim2 > dim1 && !rowMajorNoObjMatch && !rowMajorWithObjMatch

        // 5d) Transposed YOLOv8/v9/v10/v11/v12/v26 [1, 4+C, N] (any class count C >= 1!)
        if (isTransposedShape) {
            // Segment fallback if metadata says segment even without 2nd tensor passed
            val extraChannels = if (metadata.task == "segment" && dim1 > 36) 32 else 0
            val numClasses = (dim1 - 4 - extraChannels).coerceAtLeast(1)
            parseTransposed(data, dim1, dim2, numClasses, letterbox, metadata, lowGate, allowedCategories, out)
            val kept = applyClassAwareNms(out, 0.45f, maxDetections)
            val fmt = if (extraChannels > 0) YoloOutputFormat.YOLO_SEG_BBOX else YoloOutputFormat.YOLO_V8_TRANSPOSED
            return YoloParseResult(kept, fmt, alreadyNmsFiltered = false)
        }

        // 5e) Row-major [N, 4+C] (YOLOv8/v11 non-transposed) vs [N, 5+C] (YOLOv5/v6/v7/YOLOX)
        if (dim2 >= 5) {
            val isNoObj = when {
                metadata.classCount > 0 && dim2 == 4 + metadata.classCount -> true
                metadata.classCount > 0 && dim2 == 5 + metadata.classCount -> false
                dim2 == 84 -> true  // Standard COCO 80-class YOLOv8/v11/v12 row-major
                dim2 == 85 -> false // Standard COCO 80-class YOLOv5/v7/YOLOX
                else -> false
            }
            if (isNoObj) {
                val numClasses = dim2 - 4
                parseRowMajorNoObj(data, dim1, dim2, numClasses, letterbox, metadata, lowGate, allowedCategories, out)
                val kept = applyClassAwareNms(out, 0.45f, maxDetections)
                return YoloParseResult(kept, YoloOutputFormat.YOLO_V8_ROW_MAJOR, alreadyNmsFiltered = false)
            } else if (dim2 >= 6) {
                val numClasses = dim2 - 5
                parseRowMajorWithObj(data, dim1, dim2, numClasses, letterbox, metadata, lowGate, allowedCategories, out)
                val kept = applyClassAwareNms(out, 0.45f, maxDetections)
                return YoloParseResult(kept, YoloOutputFormat.YOLO_V5_V7_OBJ, alreadyNmsFiltered = false)
            }
        }

        return YoloParseResult(emptyList(), YoloOutputFormat.UNKNOWN, false)
    }

    private fun parseEfficientNms4(
        outputs: List<FlatTensor>,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ): YoloOutputFormat? {
        val boxesTensor = outputs.firstOrNull {
            val last = it.shape.lastOrNull()?.toInt() ?: 0
            last == 4 && it.totalElements >= 4
        } ?: return null
        val numDetsTensor = outputs.firstOrNull { it !== boxesTensor && it.totalElements <= 4 } ?: return null
        val rest = outputs.filter { it !== boxesTensor && it !== numDetsTensor }
        if (rest.size < 2) return null

        val countN = (boxesTensor.totalElements / 4).coerceAtLeast(1)
        val candidates = rest.filter { it.totalElements == countN }
        if (candidates.size < 2) return null

        val scoresTensor = candidates.firstOrNull { it.name.contains("score", true) || it.name.contains("conf", true) }
            ?: candidates.firstOrNull { looksLikeScores(it.data, countN) }
            ?: candidates[0]
        val classesTensor = candidates.firstOrNull { it !== scoresTensor } ?: return null

        val validCount = numDetsTensor.data[0].toInt().coerceIn(0, countN)
        val boxes = boxesTensor.data
        val scores = scoresTensor.data
        val classes = classesTensor.data
        val isXyxy = looksLikeXyxy(boxes, validCount.coerceAtLeast(1).coerceAtMost(countN))

        for (i in 0 until validCount) {
            val score = scores[i]
            if (score < lowGate) continue
            val clsId = classes[i].roundToInt().coerceAtLeast(0)
            val info = YoloClassResolver.resolve(clsId, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val b = i * 4
            val box = if (isXyxy) {
                unletterboxCorners(boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], letterbox)
            } else {
                unletterboxCenter(boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], letterbox)
            }
            if (box.area >= 0.0005f) {
                out.add(Detection(box, clsId, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
        return YoloOutputFormat.EFFICIENT_NMS_4
    }

    private fun parseSplitNms3(
        outputs: List<FlatTensor>,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ): YoloOutputFormat? {
        val boxesTensor = outputs.firstOrNull { (it.shape.lastOrNull()?.toInt() ?: 0) == 4 && it.totalElements >= 4 }
            ?: return null
        val countN = boxesTensor.totalElements / 4
        val rest = outputs.filter { it !== boxesTensor && it.totalElements == countN }
        if (rest.size < 2) return null
        val scoresTensor = rest.firstOrNull { it.name.contains("score", true) || it.name.contains("conf", true) }
            ?: rest.firstOrNull { looksLikeScores(it.data, countN) }
            ?: rest[0]
        val classesTensor = rest.firstOrNull { it !== scoresTensor } ?: return null

        val boxes = boxesTensor.data
        val scores = scoresTensor.data
        val classes = classesTensor.data
        val isXyxy = looksLikeXyxy(boxes, min(countN, 32))

        for (i in 0 until countN) {
            val score = scores[i]
            if (score < lowGate) continue
            val clsId = classes[i].roundToInt().coerceAtLeast(0)
            val info = YoloClassResolver.resolve(clsId, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val b = i * 4
            val box = if (isXyxy) {
                unletterboxCorners(boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], letterbox)
            } else {
                unletterboxCenter(boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], letterbox)
            }
            if (box.area >= 0.0005f) {
                out.add(Detection(box, clsId, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
        return YoloOutputFormat.SPLIT_3_TENSOR
    }

    private fun parseSplit2Tensor(
        outputs: List<FlatTensor>,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ): YoloOutputFormat? {
        val boxesTensor = outputs.firstOrNull { (it.shape.lastOrNull()?.toInt() ?: 0) == 4 && it.rank in 2..3 }
            ?: return null
        val nBoxes = boxesTensor.totalElements / 4
        if (nBoxes <= 0) return null
        val scoresTensor = outputs.firstOrNull {
            it !== boxesTensor && it.rank in 2..3 &&
                ((it.rank == 3 && it.dim(1) == nBoxes) || (it.rank == 2 && it.dim(0) == nBoxes))
        } ?: return null

        val numClasses = scoresTensor.shape.last().toInt()
        if (numClasses <= 0 || scoresTensor.totalElements < nBoxes * numClasses) return null

        val boxes = boxesTensor.data
        val scores = scoresTensor.data
        val isXyxy = looksLikeXyxy(boxes, min(nBoxes, 32))

        for (i in 0 until nBoxes) {
            val sBase = i * numClasses
            var bestCls = -1
            var bestScore = lowGate
            for (c in 0 until numClasses) {
                val sc = scores[sBase + c]
                if (sc > bestScore) {
                    bestScore = sc
                    bestCls = c
                }
            }
            if (bestCls < 0) continue
            val info = YoloClassResolver.resolve(bestCls, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val b = i * 4
            val box = if (isXyxy) {
                unletterboxCorners(boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], letterbox)
            } else {
                unletterboxCenter(boxes[b], boxes[b + 1], boxes[b + 2], boxes[b + 3], letterbox)
            }
            if (box.area >= 0.0005f) {
                out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, bestScore.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
        return YoloOutputFormat.SPLIT_2_TENSOR
    }

    private fun parseTransposedWithMaskOrCls(
        detTensor: FlatTensor,
        maskChannels: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ): Boolean {
        val (dim1, dim2) = if (detTensor.rank >= 3) {
            detTensor.dim(1) to detTensor.dim(2)
        } else {
            detTensor.dim(0) to detTensor.dim(1)
        }
        val numClasses = dim1 - 4 - maskChannels
        if (numClasses <= 0 || dim2 <= dim1 || detTensor.totalElements < dim1 * dim2) return false
        parseTransposed(detTensor.data, dim1, dim2, numClasses, letterbox, metadata, lowGate, allowedCategories, out)
        return true
    }

    private fun parseEnd2End6(
        data: FloatArray,
        numRows: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        // Auto-detect whether layout is (x1,y1,x2,y2,score,cls) or (x1,y1,x2,y2,cls,score)
        var col4IsClsVotes = 0
        var col5IsClsVotes = 0
        val sampleLimit = min(numRows, 32)
        for (i in 0 until sampleLimit) {
            val base = i * 6
            val c4 = data[base + 4]
            val c5 = data[base + 5]
            if (c4 > 1.01f && c5 in 0f..1.01f) col4IsClsVotes++
            if (c5 > 1.01f && c4 in 0f..1.01f) col5IsClsVotes++
        }
        val clsFirst = col4IsClsVotes > col5IsClsVotes

        for (i in 0 until numRows) {
            val base = i * 6
            val score = if (clsFirst) data[base + 5] else data[base + 4]
            if (score < lowGate) continue
            val clsId = (if (clsFirst) data[base + 4] else data[base + 5]).roundToInt().coerceAtLeast(0)
            val info = YoloClassResolver.resolve(clsId, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val box = unletterboxCorners(data[base], data[base + 1], data[base + 2], data[base + 3], letterbox)
            if (box.area >= 0.0005f) {
                out.add(Detection(box, clsId, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
    }

    private fun parseEnd2End7(
        data: FloatArray,
        numRows: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        // YOLOv7 end-to-end: (batch_id, x1, y1, x2, y2, class_id, score)
        for (i in 0 until numRows) {
            val base = i * 7
            val col5 = data[base + 5]
            val col6 = data[base + 6]
            val (clsId, score) = if (col6 <= 1.01f && (col5 >= 1.0f || abs(col5 - col5.roundToInt()) < 1e-4f)) {
                col5.roundToInt().coerceAtLeast(0) to col6
            } else {
                col6.roundToInt().coerceAtLeast(0) to col5
            }
            if (score < lowGate) continue
            val info = YoloClassResolver.resolve(clsId, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val box = unletterboxCorners(data[base + 1], data[base + 2], data[base + 3], data[base + 4], letterbox)
            if (box.area >= 0.0005f) {
                out.add(Detection(box, clsId, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
    }

    private fun parseTransposed(
        data: FloatArray,
        dim1: Int,
        numAnchors: Int,
        numClasses: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        val cxOff = 0
        val cyOff = numAnchors
        val wOff = numAnchors * 2
        val hOff = numAnchors * 3
        for (a in 0 until numAnchors) {
            var bestCls = -1
            var bestScore = lowGate
            for (c in 0 until numClasses) {
                val sc = data[(4 + c) * numAnchors + a]
                if (sc > bestScore) {
                    bestScore = sc
                    bestCls = c
                }
            }
            if (bestCls < 0) continue
            val info = YoloClassResolver.resolve(bestCls, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val box = unletterboxCenter(data[cxOff + a], data[cyOff + a], data[wOff + a], data[hOff + a], letterbox)
            if (box.area >= 0.0005f) {
                out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, bestScore.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
    }

    private fun parsePoseTransposed(
        data: FloatArray,
        dim1: Int,
        numAnchors: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        val info = YoloClassResolver.resolve(0, metadata)
        if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) return
        val cxOff = 0
        val cyOff = numAnchors
        val wOff = numAnchors * 2
        val hOff = numAnchors * 3
        val scoreOff = numAnchors * 4
        if (dim1 < 5) return
        for (a in 0 until numAnchors) {
            val score = data[scoreOff + a]
            if (score < lowGate) continue
            val box = unletterboxCenter(data[cxOff + a], data[cyOff + a], data[wOff + a], data[hOff + a], letterbox)
            if (box.area >= 0.0005f) {
                out.add(Detection(box, 0, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
    }

    private fun parseRowMajorNoObj(
        data: FloatArray,
        numRows: Int,
        stride: Int,
        numClasses: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        for (i in 0 until numRows) {
            val base = i * stride
            var bestCls = -1
            var bestScore = lowGate
            for (c in 0 until numClasses) {
                val sc = data[base + 4 + c]
                if (sc > bestScore) {
                    bestScore = sc
                    bestCls = c
                }
            }
            if (bestCls < 0) continue
            val info = YoloClassResolver.resolve(bestCls, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val box = unletterboxCenter(data[base], data[base + 1], data[base + 2], data[base + 3], letterbox)
            if (box.area >= 0.0005f) {
                out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, bestScore.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
    }

    private fun parseRowMajorWithObj(
        data: FloatArray,
        numRows: Int,
        stride: Int,
        numClasses: Int,
        letterbox: LetterboxInfo,
        metadata: YoloModelMetadata,
        lowGate: Float,
        allowedCategories: Set<String>,
        out: MutableList<Detection>
    ) {
        for (i in 0 until numRows) {
            val base = i * stride
            val obj = data[base + 4]
            if (obj < lowGate) continue
            var bestCls = -1
            var bestProb = 0f
            for (c in 0 until numClasses) {
                val p = data[base + 5 + c]
                if (p > bestProb) {
                    bestProb = p
                    bestCls = c
                }
            }
            val score = obj * bestProb
            if (bestCls < 0 || score < lowGate) continue
            val info = YoloClassResolver.resolve(bestCls, metadata)
            if (allowedCategories.isNotEmpty() && info.category.code !in allowedCategories) continue
            val box = unletterboxCenter(data[base], data[base + 1], data[base + 2], data[base + 3], letterbox)
            if (box.area >= 0.0005f) {
                out.add(Detection(box, bestCls, info.labelVi, info.labelEn, info.category, score.coerceIn(0f, 1f), DetectionSource.YOLO_ONNX))
            }
        }
    }

    private fun looksLikeScores(arr: FloatArray, count: Int): Boolean {
        val sample = min(count, 32)
        if (sample <= 0) return false
        var hasFraction = false
        for (i in 0 until sample) {
            val v = arr[i]
            if (v < -0.01f || v > 1.01f) return false
            if (v > 0.001f && v < 0.999f) hasFraction = true
        }
        return hasFraction
    }

    private fun looksLikeXyxy(boxes: FloatArray, sampleBoxes: Int): Boolean {
        var xyxyVotes = 0
        var cxcywhVotes = 0
        val limit = min(sampleBoxes, 32)
        for (i in 0 until limit) {
            val b = i * 4
            if (b + 3 >= boxes.size) break
            val a0 = boxes[b]
            val a1 = boxes[b + 1]
            val a2 = boxes[b + 2]
            val a3 = boxes[b + 3]
            if (a0 == 0f && a1 == 0f && a2 == 0f && a3 == 0f) continue
            if (a2 > a0 && a3 > a1) xyxyVotes++
            if (a2 < a0 || a3 < a1) cxcywhVotes++
        }
        return xyxyVotes >= cxcywhVotes
    }

    private fun unletterboxCenter(
        cxRaw: Float,
        cyRaw: Float,
        wRaw: Float,
        hRaw: Float,
        lb: LetterboxInfo
    ): NormBox {
        val isNorm = wRaw <= 1.5f && hRaw <= 1.5f && cxRaw <= 1.5f && cyRaw <= 1.5f
        val cx = if (isNorm) cxRaw * lb.inputW else cxRaw
        val cy = if (isNorm) cyRaw * lb.inputH else cyRaw
        val w = if (isNorm) wRaw * lb.inputW else wRaw
        val h = if (isNorm) hRaw * lb.inputH else hRaw
        val x1 = ((cx - w * 0.5f) - lb.padX) / lb.scale / lb.srcW
        val y1 = ((cy - h * 0.5f) - lb.padY) / lb.scale / lb.srcH
        val x2 = ((cx + w * 0.5f) - lb.padX) / lb.scale / lb.srcW
        val y2 = ((cy + h * 0.5f) - lb.padY) / lb.scale / lb.srcH
        return NormBox(x1, y1, x2, y2).clamped()
    }

    private fun unletterboxCorners(
        x1Raw: Float,
        y1Raw: Float,
        x2Raw: Float,
        y2Raw: Float,
        lb: LetterboxInfo
    ): NormBox {
        val isNorm = x2Raw <= 1.5f && y2Raw <= 1.5f && x1Raw <= 1.5f && y1Raw <= 1.5f
        val x1p = if (isNorm) x1Raw * lb.inputW else x1Raw
        val y1p = if (isNorm) y1Raw * lb.inputH else y1Raw
        val x2p = if (isNorm) x2Raw * lb.inputW else x2Raw
        val y2p = if (isNorm) y2Raw * lb.inputH else y2Raw
        val x1 = (x1p - lb.padX) / lb.scale / lb.srcW
        val y1 = (y1p - lb.padY) / lb.scale / lb.srcH
        val x2 = (x2p - lb.padX) / lb.scale / lb.srcW
        val y2 = (y2p - lb.padY) / lb.scale / lb.srcH
        return NormBox(x1, y1, x2, y2).clamped()
    }

    fun applyClassAwareNms(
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
}
