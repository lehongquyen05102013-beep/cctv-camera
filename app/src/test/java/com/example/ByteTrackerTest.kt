package com.example

import com.example.ai.AiControlZone
import com.example.ai.ByteTracker
import com.example.ai.Detection
import com.example.ai.DetectionSource
import com.example.ai.NormBox
import com.example.ai.SuperAiTrackVerdict
import com.example.ai.TargetCategory
import com.example.ai.TrackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ByteTrackerTest {

    private fun det(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        conf: Float,
        cls: Int = 0,
        labelVi: String = "Người",
        cat: TargetCategory = TargetCategory.PERSON
    ): Detection = Detection(
        box = NormBox(x1, y1, x2, y2),
        classId = cls,
        labelVi = labelVi,
        labelEn = labelVi.lowercase(),
        category = cat,
        confidence = conf,
        source = DetectionSource.YOLO_ONNX
    )

    @Test
    fun maintainsTrackIdAcrossFramesAndRecoversFromLowConfidenceOcclusion() {
        val tracker = ByteTracker(highThreshold = 0.5f, lowThreshold = 0.15f, minHitsToConfirm = 1)

        // Frame 1: high-confidence person
        val (f1, _) = tracker.update(listOf(det(0.20f, 0.20f, 0.35f, 0.60f, 0.90f)))
        assertEquals(1, f1.size)
        val id1 = f1[0].trackId

        // Frame 2: slightly shifted high-confidence person -> same ID
        val (f2, _) = tracker.update(listOf(det(0.22f, 0.20f, 0.37f, 0.60f, 0.88f)))
        assertEquals(1, f2.size)
        assertEquals(id1, f2[0].trackId)
        assertEquals(TrackState.TRACKED, f2[0].state)

        // Frame 3: temporarily occluded -> drops to low confidence (0.25) -> ByteTrack stage 2 keeps ID
        val (f3, _) = tracker.update(listOf(det(0.24f, 0.20f, 0.39f, 0.60f, 0.25f)))
        assertEquals(1, f3.size)
        assertEquals(id1, f3[0].trackId)
        assertEquals(TrackState.TRACKED, f3[0].state)
    }

    @Test
    fun tracksMultipleDistinctObjectsSimultaneously() {
        val tracker = ByteTracker(highThreshold = 0.45f, minHitsToConfirm = 1)
        val (tracks, _) = tracker.update(
            listOf(
                det(0.10f, 0.20f, 0.25f, 0.55f, 0.92f, cls = 0, labelVi = "Người", cat = TargetCategory.PERSON),
                det(0.60f, 0.35f, 0.85f, 0.70f, 0.87f, cls = 2, labelVi = "Ô tô", cat = TargetCategory.CAR)
            ),
            multiObject = true
        )
        assertEquals(2, tracks.size)
        assertTrue(tracks[0].trackId != tracks[1].trackId)
    }

    @Test
    fun controlZoneRestrictsMarginsAccurately() {
        val zone = AiControlZone(left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f)
        assertTrue(zone.containsCenter(NormBox(0.4f, 0.4f, 0.6f, 0.6f)))
        assertFalse(zone.containsCenter(NormBox(0.0f, 0.0f, 0.08f, 0.08f)))
    }

    @Test
    fun recoversFreshlyLostTrackFromLowConfidenceDetection() {
        val tracker = ByteTracker(highThreshold = 0.5f, lowThreshold = 0.15f, minHitsToConfirm = 1)
        val (f1, _) = tracker.update(listOf(det(0.20f, 0.20f, 0.35f, 0.60f, 0.90f)))
        val id1 = f1[0].trackId

        // Frame 2: completely missed -> transitions to LOST
        tracker.update(emptyList())

        // Frame 3: weak detection reappears -> stage 2 rescues freshly LOST track ID
        val (f3, _) = tracker.update(listOf(det(0.21f, 0.20f, 0.36f, 0.60f, 0.22f)))
        assertEquals(1, f3.size)
        assertEquals(id1, f3[0].trackId)
        assertEquals(TrackState.TRACKED, f3[0].state)
    }

    @Test
    fun appliesSuperAiRefinementAndSuppressesFalsePositive() {
        val tracker = ByteTracker(highThreshold = 0.45f, minHitsToConfirm = 1)
        val (f1, _) = tracker.update(
            listOf(
                det(0.10f, 0.20f, 0.25f, 0.55f, 0.60f, cls = 0, labelVi = "Người", cat = TargetCategory.PERSON),
                det(0.60f, 0.35f, 0.85f, 0.70f, 0.52f, cls = 2, labelVi = "Ô tô", cat = TargetCategory.CAR)
            ),
            multiObject = true
        )
        val keepId = f1[0].trackId
        val dropId = f1[1].trackId

        tracker.applySemanticRefinement(
            listOf(
                SuperAiTrackVerdict(
                    trackId = keepId,
                    labelVi = "Nhân viên bảo vệ",
                    category = TargetCategory.PERSON,
                    confidence = 0.95f,
                    isFalsePositive = false,
                    isThreat = true,
                    noteVi = "Người thật đi vào vùng giám sát"
                ),
                SuperAiTrackVerdict(
                    trackId = dropId,
                    labelVi = "Bóng râm",
                    category = TargetCategory.OTHER,
                    confidence = 0.90f,
                    isFalsePositive = true,
                    isThreat = false,
                    noteVi = "Nhiễu ánh sáng"
                )
            )
        )

        val (f2, _) = tracker.update(
            listOf(
                det(0.11f, 0.20f, 0.26f, 0.55f, 0.58f, cls = 0, labelVi = "Chuyển động", cat = TargetCategory.OTHER)
                    .copy(source = DetectionSource.MOTION_BLOB),
                det(0.60f, 0.35f, 0.85f, 0.70f, 0.50f, cls = 2, labelVi = "Ô tô", cat = TargetCategory.CAR)
            ),
            multiObject = true
        )

        assertEquals(1, f2.size)
        assertEquals(keepId, f2[0].trackId)
        assertEquals("Nhân viên bảo vệ", f2[0].labelVi)
        assertEquals(DetectionSource.SUPER_AI_FUSION, f2[0].source)
    }
}
