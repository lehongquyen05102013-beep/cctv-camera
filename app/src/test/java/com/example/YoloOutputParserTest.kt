package com.example

import com.example.ai.FlatTensor
import com.example.ai.HalfFloatCodec
import com.example.ai.LetterboxInfo
import com.example.ai.TargetCategory
import com.example.ai.YoloClassResolver
import com.example.ai.YoloMetadataParser
import com.example.ai.YoloModelMetadata
import com.example.ai.YoloOutputFormat
import com.example.ai.YoloOutputParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class YoloOutputParserTest {

    private val sqLetterbox = LetterboxInfo(
        inputW = 640f,
        inputH = 640f,
        padX = 0f,
        padY = 0f,
        scale = 1f,
        srcW = 640f,
        srcH = 640f
    )

    @Test
    fun halfFloatRoundTripCoversNormalAndZero() {
        val samples = listOf(0f, 0.25f, 0.5f, 0.78f, 1.0f, 320.5f, -1.5f)
        for (v in samples) {
            val encoded = HalfFloatCodec.fromFloat(v)
            val decoded = HalfFloatCodec.toFloat(encoded)
            assertTrue("Expected close to $v, got $decoded", abs(v - decoded) < 0.05f)
        }
    }

    @Test
    fun metadataParserSupportsPythonDictJsonAndList() {
        val pyDict = YoloMetadataParser.parse(mapOf("names" to "{0: 'person', 1: 'helmet', 2: 'car'}", "task" to "detect"))
        assertEquals(3, pyDict.classCount)
        assertEquals("helmet", pyDict.names[1])
        assertEquals("detect", pyDict.task)

        val jsonDict = YoloMetadataParser.parse(mapOf("names" to """{"0": "motorbike", "1": "dog"}"""))
        assertEquals("motorbike", jsonDict.names[0])
        assertEquals(TargetCategory.MOTORCYCLE, YoloClassResolver.resolve(0, jsonDict).category)
        assertEquals(TargetCategory.ANIMAL, YoloClassResolver.resolve(1, jsonDict).category)

        val listStyle = YoloMetadataParser.parse(mapOf("names" to "['person', 'bicycle']"))
        assertEquals(2, listStyle.classCount)
        assertEquals("Xe đạp", YoloClassResolver.resolve(1, listStyle).labelVi)
    }

    @Test
    fun parsesYoloV8TransposedCustomClassesOver120() {
        // Simulate Objects365-style [1, 4+365, 400] (369 > old 120 cap)
        val numClasses = 365
        val dim1 = 4 + numClasses
        val numAnchors = 400
        val data = FloatArray(dim1 * numAnchors)
        data[0 * numAnchors + 5] = 320f // cx
        data[1 * numAnchors + 5] = 320f // cy
        data[2 * numAnchors + 5] = 160f // w
        data[3 * numAnchors + 5] = 240f // h
        data[(4 + 2) * numAnchors + 5] = 0.88f // class 2 = car

        val out = YoloOutputParser.parse(
            outputs = listOf(FlatTensor("output0", longArrayOf(1, dim1.toLong(), numAnchors.toLong()), data)),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("CAR")
        )
        assertEquals(YoloOutputFormat.YOLO_V8_TRANSPOSED, out.format)
        assertEquals(1, out.detections.size)
        assertEquals(2, out.detections[0].classId)
        assertEquals("Ô tô", out.detections[0].labelVi)
    }

    @Test
    fun parsesYoloV8RowMajorNoObjectness() {
        val rows = 10
        val stride = 84
        val data = FloatArray(rows * stride)
        data[0] = 200f
        data[1] = 200f
        data[2] = 100f
        data[3] = 200f
        data[4 + 0] = 0.91f // person directly at +4 (no objectness)

        val out = YoloOutputParser.parse(
            outputs = listOf(FlatTensor("output0", longArrayOf(1, rows.toLong(), stride.toLong()), data)),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("PERSON")
        )
        assertEquals(YoloOutputFormat.YOLO_V8_ROW_MAJOR, out.format)
        assertEquals(1, out.detections.size)
        assertEquals("Người", out.detections[0].labelVi)
    }

    @Test
    fun parsesYoloV5WithObjectness() {
        val rows = 8
        val stride = 85
        val data = FloatArray(rows * stride)
        data[0] = 300f
        data[1] = 300f
        data[2] = 120f
        data[3] = 180f
        data[4] = 0.9f // objectness
        data[5 + 3] = 0.8f // motorcycle

        val out = YoloOutputParser.parse(
            outputs = listOf(FlatTensor("output0", longArrayOf(1, rows.toLong(), stride.toLong()), data)),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("MOTORCYCLE")
        )
        assertEquals(YoloOutputFormat.YOLO_V5_V7_OBJ, out.format)
        assertEquals(1, out.detections.size)
        assertEquals(0.72f, out.detections[0].confidence, 0.01f)
    }

    @Test
    fun parsesYoloV7End2End7Column() {
        // [batch_id, x1, y1, x2, y2, cls, score]
        val data = floatArrayOf(
            0f, 100f, 120f, 260f, 420f, 0f, 0.86f,
            0f, 300f, 200f, 500f, 400f, 2f, 0.79f
        )
        val out = YoloOutputParser.parse(
            outputs = listOf(FlatTensor("output", longArrayOf(2, 7), data)),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("PERSON", "CAR")
        )
        assertEquals(YoloOutputFormat.YOLO_V7_END2END_7, out.format)
        assertEquals(2, out.detections.size)
    }

    @Test
    fun parsesEfficientNms4Tensors() {
        val numDets = FlatTensor("num_dets", longArrayOf(1, 1), floatArrayOf(1f))
        val boxes = FlatTensor("det_boxes", longArrayOf(1, 4, 4), floatArrayOf(
            80f, 100f, 240f, 380f,
            0f, 0f, 0f, 0f,
            0f, 0f, 0f, 0f,
            0f, 0f, 0f, 0f
        ))
        val scores = FlatTensor("det_scores", longArrayOf(1, 4), floatArrayOf(0.84f, 0f, 0f, 0f))
        val classes = FlatTensor("det_classes", longArrayOf(1, 4), floatArrayOf(2f, 0f, 0f, 0f))

        val out = YoloOutputParser.parse(
            outputs = listOf(numDets, boxes, scores, classes),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("CAR")
        )
        assertEquals(YoloOutputFormat.EFFICIENT_NMS_4, out.format)
        assertEquals(1, out.detections.size)
        assertEquals("Ô tô", out.detections[0].labelVi)
    }

    @Test
    fun parsesYoloSegBboxIgnoringMaskCoefficients() {
        // YOLOv8/v11-seg: output0 [1, 4+80+32=116, 200] + output1 [1, 32, 160, 160]
        val dim1 = 116
        val anchors = 200
        val detData = FloatArray(dim1 * anchors)
        detData[0 * anchors + 3] = 300f
        detData[1 * anchors + 3] = 300f
        detData[2 * anchors + 3] = 120f
        detData[3 * anchors + 3] = 220f
        detData[4 * anchors + 3] = 0.87f // person
        // Mask coeff row > 84 should be ignored
        detData[90 * anchors + 3] = 0.99f

        val proto = FlatTensor("output1", longArrayOf(1, 32, 16, 16), FloatArray(32 * 16 * 16))
        val out = YoloOutputParser.parse(
            outputs = listOf(FlatTensor("output0", longArrayOf(1, dim1.toLong(), anchors.toLong()), detData), proto),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("PERSON")
        )
        assertEquals(YoloOutputFormat.YOLO_SEG_BBOX, out.format)
        assertEquals(1, out.detections.size)
        assertEquals(0, out.detections[0].classId)
    }

    @Test
    fun parsesSplit2TensorRtDetr() {
        val boxes = FlatTensor("pred_boxes", longArrayOf(1, 2, 4), floatArrayOf(
            0.5f, 0.5f, 0.25f, 0.4f,
            0.1f, 0.1f, 0.05f, 0.05f
        ))
        val scores = FlatTensor("pred_logits", longArrayOf(1, 2, 4), floatArrayOf(
            0.05f, 0.1f, 0.82f, 0.02f,
            0.01f, 0.01f, 0.01f, 0.01f
        ))
        val rect = LetterboxInfo(640f, 384f, 0f, 12f, 1f, 640f, 360f)
        val out = YoloOutputParser.parse(
            outputs = listOf(boxes, scores),
            letterbox = rect,
            metadata = YoloModelMetadata(),
            lowGate = 0.2f,
            allowedCategories = setOf("CAR")
        )
        assertEquals(YoloOutputFormat.SPLIT_2_TENSOR, out.format)
        assertEquals(1, out.detections.size)
        assertEquals("Ô tô", out.detections[0].labelVi)
    }

    @Test
    fun parsesYoloPosePersonBbox() {
        // [1, 56, 100] = 4 box + 1 person score + 17*3 keypoints
        val dim1 = 56
        val anchors = 100
        val data = FloatArray(dim1 * anchors)
        data[0 * anchors + 2] = 320f
        data[1 * anchors + 2] = 320f
        data[2 * anchors + 2] = 140f
        data[3 * anchors + 2] = 300f
        data[4 * anchors + 2] = 0.92f
        data[10 * anchors + 2] = 0.99f // keypoint value must not be read as class

        val out = YoloOutputParser.parse(
            outputs = listOf(FlatTensor("output0", longArrayOf(1, dim1.toLong(), anchors.toLong()), data)),
            letterbox = sqLetterbox,
            metadata = YoloModelMetadata(task = "pose"),
            lowGate = 0.2f,
            allowedCategories = setOf("PERSON")
        )
        assertEquals(YoloOutputFormat.YOLO_POSE_BBOX, out.format)
        assertEquals(1, out.detections.size)
        assertEquals(0, out.detections[0].classId)
    }
}
