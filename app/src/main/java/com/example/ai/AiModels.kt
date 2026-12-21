package com.example.ai

import kotlin.math.abs

enum class DetectionSource(val labelVi: String) {
    YOLO_ONNX("YOLO ONNX"),
    MOTION_BLOB("Chuyển động"),
    SUPER_AI_FUSION("Siêu AI + YOLO")
}

enum class TargetCategory(val labelVi: String, val code: String) {
    PERSON("Người", "PERSON"),
    CAR("Ô tô", "CAR"),
    MOTORCYCLE("Xe máy", "MOTORCYCLE"),
    BICYCLE("Xe đạp", "BICYCLE"),
    VEHICLE_OTHER("Xe lớn", "VEHICLE_OTHER"),
    ANIMAL("Động vật", "ANIMAL"),
    OTHER("Khác", "OTHER");

    companion object {
        val DEFAULT_CODES = setOf("PERSON", "CAR", "MOTORCYCLE", "BICYCLE", "VEHICLE_OTHER", "ANIMAL")

        fun fromCsv(csv: String): Set<String> {
            val parsed = csv.split(",")
                .map { it.trim().uppercase() }
                .filter { it.isNotEmpty() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_CODES else parsed
        }
    }
}

data class CocoClassInfo(
    val id: Int,
    val labelEn: String,
    val labelVi: String,
    val category: TargetCategory
)

object CocoLabels {
    val classes: List<CocoClassInfo> = listOf(
        CocoClassInfo(0, "person", "Người", TargetCategory.PERSON),
        CocoClassInfo(1, "bicycle", "Xe đạp", TargetCategory.BICYCLE),
        CocoClassInfo(2, "car", "Ô tô", TargetCategory.CAR),
        CocoClassInfo(3, "motorcycle", "Xe máy", TargetCategory.MOTORCYCLE),
        CocoClassInfo(4, "airplane", "Máy bay", TargetCategory.OTHER),
        CocoClassInfo(5, "bus", "Xe buýt", TargetCategory.VEHICLE_OTHER),
        CocoClassInfo(6, "train", "Tàu hỏa", TargetCategory.VEHICLE_OTHER),
        CocoClassInfo(7, "truck", "Xe tải", TargetCategory.VEHICLE_OTHER),
        CocoClassInfo(8, "boat", "Thuyền", TargetCategory.VEHICLE_OTHER),
        CocoClassInfo(9, "traffic light", "Đèn GT", TargetCategory.OTHER),
        CocoClassInfo(10, "fire hydrant", "Trụ nước", TargetCategory.OTHER),
        CocoClassInfo(11, "stop sign", "Biển dừng", TargetCategory.OTHER),
        CocoClassInfo(12, "parking meter", "Đồng hồ đỗ xe", TargetCategory.OTHER),
        CocoClassInfo(13, "bench", "Ghế dài", TargetCategory.OTHER),
        CocoClassInfo(14, "bird", "Chim", TargetCategory.ANIMAL),
        CocoClassInfo(15, "cat", "Mèo", TargetCategory.ANIMAL),
        CocoClassInfo(16, "dog", "Chó", TargetCategory.ANIMAL),
        CocoClassInfo(17, "horse", "Ngựa", TargetCategory.ANIMAL),
        CocoClassInfo(18, "sheep", "Cừu", TargetCategory.ANIMAL),
        CocoClassInfo(19, "cow", "Bò", TargetCategory.ANIMAL),
        CocoClassInfo(20, "elephant", "Voi", TargetCategory.ANIMAL),
        CocoClassInfo(21, "bear", "Gấu", TargetCategory.ANIMAL),
        CocoClassInfo(22, "zebra", "Ngựa vằn", TargetCategory.ANIMAL),
        CocoClassInfo(23, "giraffe", "Hươu cao cổ", TargetCategory.ANIMAL),
        CocoClassInfo(24, "backpack", "Ba lô", TargetCategory.OTHER),
        CocoClassInfo(25, "umbrella", "Ô/Dù", TargetCategory.OTHER),
        CocoClassInfo(26, "handbag", "Túi xách", TargetCategory.OTHER),
        CocoClassInfo(27, "tie", "Cà vạt", TargetCategory.OTHER),
        CocoClassInfo(28, "suitcase", "Vali", TargetCategory.OTHER),
        CocoClassInfo(29, "frisbee", "Đĩa bay", TargetCategory.OTHER),
        CocoClassInfo(30, "skis", "Ván trượt", TargetCategory.OTHER),
        CocoClassInfo(31, "snowboard", "Ván tuyết", TargetCategory.OTHER),
        CocoClassInfo(32, "sports ball", "Bóng", TargetCategory.OTHER),
        CocoClassInfo(33, "kite", "Diều", TargetCategory.OTHER),
        CocoClassInfo(34, "baseball bat", "Gậy", TargetCategory.OTHER),
        CocoClassInfo(35, "baseball glove", "Găng tay", TargetCategory.OTHER),
        CocoClassInfo(36, "skateboard", "Ván trượt", TargetCategory.OTHER),
        CocoClassInfo(37, "surfboard", "Ván lướt", TargetCategory.OTHER),
        CocoClassInfo(38, "tennis racket", "Vợt", TargetCategory.OTHER),
        CocoClassInfo(39, "bottle", "Chai", TargetCategory.OTHER),
        CocoClassInfo(40, "wine glass", "Ly", TargetCategory.OTHER),
        CocoClassInfo(41, "cup", "Cốc", TargetCategory.OTHER),
        CocoClassInfo(42, "fork", "Nĩa", TargetCategory.OTHER),
        CocoClassInfo(43, "knife", "Dao", TargetCategory.OTHER),
        CocoClassInfo(44, "spoon", "Thìa", TargetCategory.OTHER),
        CocoClassInfo(45, "bowl", "Bát", TargetCategory.OTHER),
        CocoClassInfo(46, "banana", "Chuối", TargetCategory.OTHER),
        CocoClassInfo(47, "apple", "Táo", TargetCategory.OTHER),
        CocoClassInfo(48, "sandwich", "Bánh mì", TargetCategory.OTHER),
        CocoClassInfo(49, "orange", "Cam", TargetCategory.OTHER),
        CocoClassInfo(50, "broccoli", "Bông cải", TargetCategory.OTHER),
        CocoClassInfo(51, "carrot", "Cà rốt", TargetCategory.OTHER),
        CocoClassInfo(52, "hot dog", "Xúc xích", TargetCategory.OTHER),
        CocoClassInfo(53, "pizza", "Pizza", TargetCategory.OTHER),
        CocoClassInfo(54, "donut", "Bánh rán", TargetCategory.OTHER),
        CocoClassInfo(55, "cake", "Bánh ngọt", TargetCategory.OTHER),
        CocoClassInfo(56, "chair", "Ghế", TargetCategory.OTHER),
        CocoClassInfo(57, "couch", "Sofa", TargetCategory.OTHER),
        CocoClassInfo(58, "potted plant", "Cây cảnh", TargetCategory.OTHER),
        CocoClassInfo(59, "bed", "Giường", TargetCategory.OTHER),
        CocoClassInfo(60, "dining table", "Bàn", TargetCategory.OTHER),
        CocoClassInfo(61, "toilet", "Toilet", TargetCategory.OTHER),
        CocoClassInfo(62, "tv", "TV", TargetCategory.OTHER),
        CocoClassInfo(63, "laptop", "Laptop", TargetCategory.OTHER),
        CocoClassInfo(64, "mouse", "Chuột", TargetCategory.OTHER),
        CocoClassInfo(65, "remote", "Điều khiển", TargetCategory.OTHER),
        CocoClassInfo(66, "keyboard", "Bàn phím", TargetCategory.OTHER),
        CocoClassInfo(67, "cell phone", "Điện thoại", TargetCategory.OTHER),
        CocoClassInfo(68, "microwave", "Lò vi sóng", TargetCategory.OTHER),
        CocoClassInfo(69, "oven", "Lò nướng", TargetCategory.OTHER),
        CocoClassInfo(70, "toaster", "Máy nướng", TargetCategory.OTHER),
        CocoClassInfo(71, "sink", "Bồn rửa", TargetCategory.OTHER),
        CocoClassInfo(72, "refrigerator", "Tủ lạnh", TargetCategory.OTHER),
        CocoClassInfo(73, "book", "Sách", TargetCategory.OTHER),
        CocoClassInfo(74, "clock", "Đồng hồ", TargetCategory.OTHER),
        CocoClassInfo(75, "vase", "Bình hoa", TargetCategory.OTHER),
        CocoClassInfo(76, "scissors", "Kéo", TargetCategory.OTHER),
        CocoClassInfo(77, "teddy bear", "Gấu bông", TargetCategory.OTHER),
        CocoClassInfo(78, "hair drier", "Máy sấy", TargetCategory.OTHER),
        CocoClassInfo(79, "toothbrush", "Bàn chải", TargetCategory.OTHER)
    )

    fun lookup(classId: Int): CocoClassInfo {
        return classes.getOrNull(classId)
            ?: CocoClassInfo(classId, "object_$classId", "Đối tượng #$classId", TargetCategory.OTHER)
    }
}

/**
 * Axis-aligned bounding box in normalized [0f..1f] frame coordinates.
 */
data class NormBox(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float
) {
    val width: Float get() = (x2 - x1).coerceAtLeast(0f)
    val height: Float get() = (y2 - y1).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (x1 + x2) * 0.5f
    val centerY: Float get() = (y1 + y2) * 0.5f

    fun clamped(): NormBox {
        val nx1 = x1.coerceIn(0f, 1f)
        val ny1 = y1.coerceIn(0f, 1f)
        val nx2 = x2.coerceIn(nx1, 1f)
        val ny2 = y2.coerceIn(ny1, 1f)
        return NormBox(nx1, ny1, nx2, ny2)
    }

    fun iou(other: NormBox): Float {
        val ix1 = maxOf(x1, other.x1)
        val iy1 = maxOf(y1, other.y1)
        val ix2 = minOf(x2, other.x2)
        val iy2 = minOf(y2, other.y2)
        val iw = (ix2 - ix1).coerceAtLeast(0f)
        val ih = (iy2 - iy1).coerceAtLeast(0f)
        val inter = iw * ih
        val union = area + other.area - inter
        return if (union <= 1e-6f) 0f else inter / union
    }
}

data class Detection(
    val box: NormBox,
    val classId: Int,
    val labelVi: String,
    val labelEn: String,
    val category: TargetCategory,
    val confidence: Float,
    val source: DetectionSource
)

enum class TrackState(val labelVi: String) {
    TRACKED("Đang bám"),
    LOST("Tạm khuất")
}

data class TrackedObject(
    val trackId: Int,
    val box: NormBox,
    val classId: Int,
    val labelVi: String,
    val labelEn: String,
    val category: TargetCategory,
    val confidence: Float,
    val state: TrackState,
    val hits: Int,
    val age: Int,
    val timeSinceUpdate: Int,
    val vx: Float,
    val vy: Float,
    val isPrimaryTarget: Boolean = false,
    val source: DetectionSource
) {
    val speedNorm: Float get() = kotlin.math.sqrt(vx * vx + vy * vy)
    val inMotion: Boolean get() = abs(vx) > 0.004f || abs(vy) > 0.004f
}

data class AiControlZone(
    val left: Float = 0.05f,
    val top: Float = 0.05f,
    val right: Float = 0.95f,
    val bottom: Float = 0.95f
) {
    fun containsCenter(box: NormBox): Boolean {
        val cx = box.centerX
        val cy = box.centerY
        return cx in left..right && cy in top..bottom
    }
}

data class AiSteeringCommand(
    val shouldMove: Boolean = false,
    val pan: Float = 0f,
    val tilt: Float = 0f,
    val targetTrackId: Int? = null,
    val shouldReturnHome: Boolean = false,
    val reason: String = ""
)

data class AiRuntimeStats(
    val engineMode: DetectionSource = DetectionSource.MOTION_BLOB,
    val modelLoaded: Boolean = false,
    val modelName: String = "",
    val inferenceMs: Long = 0L,
    val aiFps: Float = 0f,
    val activeTracks: Int = 0,
    val totalDetections: Int = 0,
    val cpuUsagePct: Float = 0f,
    val aiMemoryMb: Float = 0f,
    val thermalStatusLabel: String = "Bình thường",
    val thermalLevel: Int = 0,
    val thermalThrottled: Boolean = false,
    val effectiveIntervalMs: Long = 250L,
    val effectiveInputSize: Int = 320,
    val lastError: String = "",
    val superAiActive: Boolean = false,
    val superAiStatus: String = "",
    val superAiThreatLevel: String = "NONE",
    val superAiLastError: String = ""
)

data class AiFrameOutput(
    val tracks: List<TrackedObject> = emptyList(),
    val primaryTargetId: Int? = null,
    val steering: AiSteeringCommand = AiSteeringCommand(),
    val stats: AiRuntimeStats = AiRuntimeStats(),
    val newlyConfirmedTracks: List<TrackedObject> = emptyList()
)

data class AiTrackingConfig(
    val enabled: Boolean = false,
    val ptzAutoTrackEnabled: Boolean = false,
    val ptzPermissionGranted: Boolean = false,
    val multiObjectTracking: Boolean = true,
    val allowedCategories: Set<String> = TargetCategory.DEFAULT_CODES,
    val confidenceThreshold: Float = 0.45f,
    val sensitivity: Int = 6,
    val analysisFps: Int = 4,
    val inputSize: Int = 320,
    val useNnapi: Boolean = false,
    val activeModelPath: String = "",
    val thermalThrottleEnabled: Boolean = true,
    val deadzone: Float = 0.16f,
    val maxSpeed: Float = 0.6f,
    val cooldownMs: Long = 900L,
    val invertPan: Boolean = false,
    val invertTilt: Boolean = false,
    val returnHomeSeconds: Int = 0,
    val controlZone: AiControlZone = AiControlZone(),
    val showOverlay: Boolean = true
)
