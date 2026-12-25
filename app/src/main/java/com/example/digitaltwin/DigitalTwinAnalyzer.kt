package com.example.digitaltwin

import com.example.data.CameraDevice
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class BlindSpotPoint(val x: Float, val y: Float)

data class CooperationLink(
    val cameraAId: String,
    val cameraBId: String,
    val cameraAName: String,
    val cameraBName: String,
    val sharedCells: Int,
)

data class DigitalTwinAnalysis(
    val coveragePercent: Float,
    val overlapPercent: Float,
    val blindSpots: List<BlindSpotPoint>,
    val recommendedPoints: List<BlindSpotPoint>,
    val cooperationLinks: List<CooperationLink>,
    val placedCount: Int,
)

object DigitalTwinAnalyzer {

    /**
     * Evaluates a normalized 16x16 site grid against every camera's FOV cone
     * to compute real geometric coverage %, overlapping cooperation links,
     * blind spots, and optimal candidate positions for adding a new camera.
     */
    fun analyze(cameras: List<CameraDevice>, gridSize: Int = 16): DigitalTwinAnalysis {
        val placed = cameras.filter { it.twinX in 0f..1f && it.twinY in 0f..1f }
        if (placed.isEmpty()) {
            return DigitalTwinAnalysis(
                coveragePercent = 0f,
                overlapPercent = 0f,
                blindSpots = emptyList(),
                recommendedPoints = listOf(BlindSpotPoint(0.2f, 0.2f), BlindSpotPoint(0.8f, 0.8f)),
                cooperationLinks = emptyList(),
                placedCount = 0,
            )
        }

        var covered = 0
        var overlapped = 0
        val blindSpots = mutableListOf<BlindSpotPoint>()
        val pairOverlap = mutableMapOf<Pair<Int, Int>, Int>()

        val total = gridSize * gridSize
        for (gy in 0 until gridSize) {
            val py = (gy + 0.5f) / gridSize
            for (gx in 0 until gridSize) {
                val px = (gx + 0.5f) / gridSize
                val watchers = mutableListOf<Int>()
                placed.forEachIndexed { idx, cam ->
                    if (isPointInCone(cam, px, py)) {
                        watchers.add(idx)
                    }
                }
                when {
                    watchers.isEmpty() -> blindSpots.add(BlindSpotPoint(px, py))
                    watchers.size == 1 -> covered++
                    else -> {
                        covered++
                        overlapped++
                        for (a in 0 until watchers.size) {
                            for (b in a + 1 until watchers.size) {
                                val key = watchers[a] to watchers[b]
                                pairOverlap[key] = (pairOverlap[key] ?: 0) + 1
                            }
                        }
                    }
                }
            }
        }

        // Greedy selection of top 2 blind spot cells with most blind-spot neighbors
        val recommended = if (blindSpots.isNotEmpty()) {
            val scored = blindSpots.map { candidate ->
                val density = blindSpots.count { other ->
                    hypot(other.x - candidate.x, other.y - candidate.y) < 0.24f
                }
                candidate to density
            }.sortedByDescending { it.second }

            val chosen = mutableListOf<BlindSpotPoint>()
            for ((pt, _) in scored) {
                if (chosen.none { hypot(it.x - pt.x, it.y - pt.y) < 0.30f }) {
                    chosen.add(pt)
                }
                if (chosen.size >= 2) break
            }
            chosen
        } else {
            emptyList()
        }

        val links = pairOverlap.entries
            .filter { it.value >= 2 }
            .map { (pair, count) ->
                val camA = placed[pair.first]
                val camB = placed[pair.second]
                CooperationLink(
                    cameraAId = camA.id,
                    cameraBId = camB.id,
                    cameraAName = camA.name,
                    cameraBName = camB.name,
                    sharedCells = count,
                )
            }

        return DigitalTwinAnalysis(
            coveragePercent = (covered * 100f) / total.toFloat(),
            overlapPercent = (overlapped * 100f) / total.toFloat(),
            blindSpots = blindSpots,
            recommendedPoints = recommended,
            cooperationLinks = links,
            placedCount = placed.size,
        )
    }

    fun isPointInCone(camera: CameraDevice, px: Float, py: Float): Boolean {
        val dx = px - camera.twinX
        val dy = py - camera.twinY
        val dist = hypot(dx, dy)
        if (dist > camera.twinRangeNorm.coerceIn(0.08f, 0.9f)) return false
        if (dist < 0.02f) return true
        val angleDeg = (atan2(dy.toDouble(), dx.toDouble()) * (180.0 / PI)).toFloat()
        val delta = shortestDegDiff(camera.twinHeadingDeg, angleDeg)
        return abs(delta) <= (camera.twinFovDeg.coerceIn(15f, 180f) / 2f)
    }

    private fun shortestDegDiff(a: Float, b: Float): Float {
        var d = (b - a) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}
