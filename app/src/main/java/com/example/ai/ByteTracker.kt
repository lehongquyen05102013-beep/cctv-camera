package com.example.ai

import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin ByteTrack multi-object tracker with constant-velocity Kalman-style state prediction
 * and two-stage optimal IoU association (high-confidence first, then low-confidence recovery).
 */
class ByteTracker(
    private val highThreshold: Float = 0.45f,
    private val lowThreshold: Float = 0.10f,
    private val matchIouThreshold: Float = 0.18f,
    private val secondStageIouThreshold: Float = 0.25f,
    private val maxLostFrames: Int = 28,
    private val minHitsToConfirm: Int = 2
) {
    private class KalmanTrack(
        val trackId: Int,
        det: Detection
    ) {
        var cx: Float = det.box.centerX
        var cy: Float = det.box.centerY
        var w: Float = det.box.width.coerceAtLeast(0.01f)
        var h: Float = det.box.height.coerceAtLeast(0.01f)
        var vx: Float = 0f
        var vy: Float = 0f
        var vw: Float = 0f
        var vh: Float = 0f

        var classId: Int = det.classId
        var labelVi: String = det.labelVi
        var labelEn: String = det.labelEn
        var category: TargetCategory = det.category
        var confidence: Float = det.confidence
        var source: DetectionSource = det.source

        var state: TrackState = TrackState.TRACKED
        var hits: Int = 1
        var age: Int = 1
        var timeSinceUpdate: Int = 0
        var confirmedEmitted: Boolean = false
        var suppressedFalsePositive: Boolean = false
        var superAiVerified: Boolean = false

        fun predict() {
            cx = (cx + vx).coerceIn(0f, 1f)
            cy = (cy + vy).coerceIn(0f, 1f)
            w = (w + vw).coerceIn(0.01f, 1f)
            h = (h + vh).coerceIn(0.01f, 1f)
            // Gently damp velocity while occluded so boxes don't drift off screen
            if (timeSinceUpdate > 0) {
                vx *= 0.85f
                vy *= 0.85f
                vw *= 0.7f
                vh *= 0.7f
            }
            age++
            timeSinceUpdate++
        }

        fun update(det: Detection) {
            val measCx = det.box.centerX
            val measCy = det.box.centerY
            val measW = det.box.width.coerceAtLeast(0.01f)
            val measH = det.box.height.coerceAtLeast(0.01f)

            val dx = measCx - cx
            val dy = measCy - cy
            val dw = measW - w
            val dh = measH - h

            // Adaptive gain: rock-steady on small jitter, snappy zero-lag on fast movement
            val disp = kotlin.math.sqrt(dx * dx + dy * dy)
            val alpha = when {
                disp > 0.08f -> 0.82f
                disp > 0.03f -> 0.68f
                else -> 0.54f
            }
            val beta = if (disp > 0.06f) 0.48f else 0.32f

            cx = (cx + alpha * dx).coerceIn(0f, 1f)
            cy = (cy + alpha * dy).coerceIn(0f, 1f)
            w = (w + alpha * dw).coerceIn(0.01f, 1f)
            h = (h + alpha * dh).coerceIn(0.01f, 1f)

            vx = vx * (1f - beta) + dx * beta
            vy = vy * (1f - beta) + dy * beta
            vw = vw * (1f - beta) + dw * beta
            vh = vh * (1f - beta) + dh * beta

            // Preserve Gemini Super AI or strong YOLO semantic label over transient MotionBlob labels
            val keepStrongSemantic = source == DetectionSource.SUPER_AI_FUSION && det.source == DetectionSource.MOTION_BLOB
            if (!keepStrongSemantic && (det.confidence >= confidence * 0.8f || source == DetectionSource.MOTION_BLOB)) {
                classId = det.classId
                labelVi = det.labelVi
                labelEn = det.labelEn
                category = det.category
                source = det.source
            }
            confidence = if (keepStrongSemantic) max(confidence * 0.96f, det.confidence) else det.confidence
            state = TrackState.TRACKED
            hits++
            timeSinceUpdate = 0
        }

        fun toNormBox(): NormBox = NormBox(
            x1 = cx - w * 0.5f,
            y1 = cy - h * 0.5f,
            x2 = cx + w * 0.5f,
            y2 = cy + h * 0.5f
        ).clamped()

        fun toSnapshot(isPrimary: Boolean): TrackedObject = TrackedObject(
            trackId = trackId,
            box = toNormBox(),
            classId = classId,
            labelVi = labelVi,
            labelEn = labelEn,
            category = category,
            confidence = confidence,
            state = state,
            hits = hits,
            age = age,
            timeSinceUpdate = timeSinceUpdate,
            vx = vx,
            vy = vy,
            isPrimaryTarget = isPrimary,
            source = source
        )
    }

    private var nextTrackId = 1
    private val tracks = mutableListOf<KalmanTrack>()

    /**
     * Updates tracker with detections for the current frame.
     * Returns pair of (visible active/occluded tracks, newly confirmed tracks this frame).
     */
    fun update(
        detections: List<Detection>,
        dynamicHighThreshold: Float = highThreshold,
        multiObject: Boolean = true,
        preferredPrimaryId: Int? = null,
        instantConfirm: Boolean = false
    ): Pair<List<TrackedObject>, List<TrackedObject>> {
        val effHigh = dynamicHighThreshold.coerceIn(0.12f, 0.95f)
        val effLow = min(lowThreshold, effHigh * 0.45f)

        // 1. Predict all existing tracks forward
        tracks.forEach { it.predict() }

        // 2. Partition detections into high-score and low-score pools (ByteTrack core rule)
        val highDets = detections.filter { it.confidence >= effHigh }
        val lowDets = detections.filter { it.confidence in effLow..<effHigh }

        val activeIndices = tracks.indices.filter { tracks[it].state == TrackState.TRACKED }
        val lostIndices = tracks.indices.filter { tracks[it].state == TrackState.LOST }
        val poolIndices = activeIndices + lostIndices

        // Stage 1: match high-confidence detections with tracked + lost pool
        val (matches1, unmatchedPool1, unmatchedHighDets) = matchLinear(
            trackIndices = poolIndices,
            detections = highDets,
            iouThreshold = matchIouThreshold
        )
        matches1.forEach { (trackIdx, detIdx) ->
            tracks[trackIdx].update(highDets[detIdx])
        }

        // Stage 2: match remaining TRACKED and freshly LOST (<=2 frames) tracks with low-confidence detections
        val remainingPool = unmatchedPool1.filter { idx ->
            tracks[idx].state == TrackState.TRACKED ||
                (tracks[idx].state == TrackState.LOST && tracks[idx].timeSinceUpdate <= 2)
        }
        val (matches2, unmatchedTracked2, _) = matchLinear(
            trackIndices = remainingPool,
            detections = lowDets,
            iouThreshold = secondStageIouThreshold
        )
        matches2.forEach { (trackIdx, detIdx) ->
            tracks[trackIdx].update(lowDets[detIdx])
        }

        // Mark unmatched active tracks as LOST
        unmatchedTracked2.forEach { idx ->
            tracks[idx].state = TrackState.LOST
        }

        // Spawn new tracks for unmatched high-confidence detections
        unmatchedHighDets.forEach { detIdx ->
            val det = highDets[detIdx]
            tracks.add(KalmanTrack(nextTrackId++, det))
        }

        // Prune expired lost tracks
        tracks.removeAll { it.timeSinceUpdate > maxLostFrames }

        val newlyConfirmed = mutableListOf<TrackedObject>()
        val snapConfirmScore = max(0.45f, effHigh + 0.08f)
        val visibleTracks = tracks.filter {
            if (it.suppressedFalsePositive) return@filter false
            val isConfirmedNow = it.hits >= minHitsToConfirm ||
                instantConfirm ||
                it.confidence >= snapConfirmScore ||
                detections.size <= 3
            (it.state == TrackState.TRACKED && isConfirmedNow) ||
                (it.state == TrackState.LOST && it.hits >= minHitsToConfirm && it.timeSinceUpdate <= 8)
        }

        // Pick primary target (keep sticky lock on preferredPrimaryId while present)
        val primaryTrackId = when {
            preferredPrimaryId != null && visibleTracks.any { it.trackId == preferredPrimaryId } -> preferredPrimaryId
            else -> visibleTracks
                .filter { it.state == TrackState.TRACKED }
                .maxByOrNull { it.confidence * 0.6f + it.toNormBox().area.coerceAtMost(0.4f) * 1.5f }
                ?.trackId
        }

        val outputTracks = visibleTracks
            .let { list ->
                if (multiObject) list
                else list.filter { it.trackId == primaryTrackId }
            }
            .map { tr ->
                val snap = tr.toSnapshot(isPrimary = tr.trackId == primaryTrackId)
                val readyForHistory = tr.hits >= minHitsToConfirm || (instantConfirm && tr.confidence >= snapConfirmScore)
                if (!tr.confirmedEmitted && readyForHistory && tr.state == TrackState.TRACKED) {
                    tr.confirmedEmitted = true
                    newlyConfirmed.add(snap)
                }
                snap
            }

        return outputTracks to newlyConfirmed
    }

    /**
     * Applies semantic verdicts returned asynchronously by Super AI (Gemini) onto live ByteTrack IDs.
     * Upgrades labels/categories, boosts verified detections, and suppresses confirmed false positives.
     */
    fun applySemanticRefinement(verdicts: List<SuperAiTrackVerdict>) {
        if (verdicts.isEmpty()) return
        val byId = verdicts.associateBy { it.trackId }
        tracks.forEach { tr ->
            val v = byId[tr.trackId] ?: return@forEach
            if (v.isFalsePositive && v.confidence >= 0.55f) {
                tr.suppressedFalsePositive = true
                return@forEach
            }
            tr.suppressedFalsePositive = false
            tr.labelVi = v.labelVi
            tr.category = v.category
            tr.confidence = max(tr.confidence * 0.45f + v.confidence * 0.55f, v.confidence * 0.85f).coerceIn(0f, 1f)
            tr.source = DetectionSource.SUPER_AI_FUSION
            tr.superAiVerified = true
        }
    }

    fun reset() {
        tracks.clear()
        nextTrackId = 1
    }

    private data class MatchResult(
        val matches: List<Pair<Int, Int>>,
        val unmatchedTracks: List<Int>,
        val unmatchedDets: List<Int>
    )

    /**
     * Optimal IoU assignment using Kuhn-Munkres (Hungarian) algorithm when compact,
     * falling back to greedy global-max IoU for unusually large crowds.
     * Includes normalized center-proximity rescue so fast-moving targets don't lose IDs.
     */
    private fun matchLinear(
        trackIndices: List<Int>,
        detections: List<Detection>,
        iouThreshold: Float
    ): MatchResult {
        if (trackIndices.isEmpty() || detections.isEmpty()) {
            return MatchResult(emptyList(), trackIndices, detections.indices.toList())
        }

        val n = trackIndices.size
        val m = detections.size
        val iouMatrix = Array(n) { r ->
            val tr = tracks[trackIndices[r]]
            val predBox = tr.toNormBox()
            val predDiag = kotlin.math.sqrt(predBox.width * predBox.width + predBox.height * predBox.height)
                .coerceAtLeast(0.06f)
            FloatArray(m) { c ->
                val det = detections[c]
                val sameCategory = tr.category == det.category
                val baseIou = predBox.iou(det.box)
                if (baseIou >= iouThreshold * 0.5f && sameCategory) {
                    (baseIou + 0.05f).coerceAtMost(1f)
                } else if (baseIou < iouThreshold && sameCategory) {
                    // Rescue fast-moving targets whose box jumped between frames
                    val dcx = predBox.centerX - det.box.centerX
                    val dcy = predBox.centerY - det.box.centerY
                    val centerDist = kotlin.math.sqrt(dcx * dcx + dcy * dcy)
                    val maxRadius = (predDiag * 1.15f).coerceIn(0.08f, 0.24f)
                    if (centerDist <= maxRadius) {
                        val sizeRatio = min(predBox.area, det.box.area) /
                            max(predBox.area, det.box.area).coerceAtLeast(1e-5f)
                        if (sizeRatio >= 0.35f) {
                            (1f - centerDist / maxRadius) * 0.42f
                        } else {
                            baseIou
                        }
                    } else {
                        baseIou
                    }
                } else {
                    baseIou
                }
            }
        }

        val assignedPairs = if (n <= 40 && m <= 40) {
            hungarianAssign(iouMatrix, n, m, iouThreshold)
        } else {
            greedyAssign(iouMatrix, n, m, iouThreshold)
        }

        val matchedTrackLocal = BooleanArray(n)
        val matchedDetLocal = BooleanArray(m)
        val matches = mutableListOf<Pair<Int, Int>>()
        assignedPairs.forEach { (r, c) ->
            matchedTrackLocal[r] = true
            matchedDetLocal[c] = true
            matches.add(trackIndices[r] to c)
        }

        val unmatchedTracks = trackIndices.indices.filter { !matchedTrackLocal[it] }.map { trackIndices[it] }
        val unmatchedDets = detections.indices.filter { !matchedDetLocal[it] }
        return MatchResult(matches, unmatchedTracks, unmatchedDets)
    }

    private fun hungarianAssign(
        iou: Array<FloatArray>,
        n: Int,
        m: Int,
        minIou: Float
    ): List<Pair<Int, Int>> {
        val dim = max(n, m)
        val cost = Array(dim + 1) { r ->
            FloatArray(dim + 1) { c ->
                if (r in 1..n && c in 1..m) 1f - iou[r - 1][c - 1] else 1f
            }
        }
        val u = FloatArray(dim + 1)
        val v = FloatArray(dim + 1)
        val p = IntArray(dim + 1)
        val way = IntArray(dim + 1)

        for (i in 1..dim) {
            p[0] = i
            var j0 = 0
            val minv = FloatArray(dim + 1) { Float.POSITIVE_INFINITY }
            val used = BooleanArray(dim + 1)
            do {
                used[j0] = true
                val i0 = p[j0]
                var delta = Float.POSITIVE_INFINITY
                var j1 = 0
                for (j in 1..dim) {
                    if (!used[j]) {
                        val cur = cost[i0][j] - u[i0] - v[j]
                        if (cur < minv[j]) {
                            minv[j] = cur
                            way[j] = j0
                        }
                        if (minv[j] < delta) {
                            delta = minv[j]
                            j1 = j
                        }
                    }
                }
                for (j in 0..dim) {
                    if (used[j]) {
                        u[p[j]] += delta
                        v[j] -= delta
                    } else {
                        minv[j] -= delta
                    }
                }
                j0 = j1
            } while (p[j0] != 0)
            do {
                val j1 = way[j0]
                p[j0] = p[j1]
                j0 = j1
            } while (j0 != 0)
        }

        val result = mutableListOf<Pair<Int, Int>>()
        for (j in 1..m) {
            val i = p[j]
            if (i in 1..n && iou[i - 1][j - 1] >= minIou) {
                result.add((i - 1) to (j - 1))
            }
        }
        return result
    }

    private fun greedyAssign(
        iou: Array<FloatArray>,
        n: Int,
        m: Int,
        minIou: Float
    ): List<Pair<Int, Int>> {
        val candidates = ArrayList<Triple<Float, Int, Int>>()
        for (r in 0 until n) {
            for (c in 0 until m) {
                if (iou[r][c] >= minIou) {
                    candidates.add(Triple(iou[r][c], r, c))
                }
            }
        }
        candidates.sortByDescending { it.first }
        val usedR = BooleanArray(n)
        val usedC = BooleanArray(m)
        val out = mutableListOf<Pair<Int, Int>>()
        for ((_, r, c) in candidates) {
            if (!usedR[r] && !usedC[c]) {
                usedR[r] = true
                usedC[c] = true
                out.add(r to c)
            }
        }
        return out
    }
}
