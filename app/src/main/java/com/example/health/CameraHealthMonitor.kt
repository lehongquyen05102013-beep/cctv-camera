package com.example.health

import com.example.network.LatencyBenchmarkResult
import com.example.vision.VisionFrameMetrics

data class CameraHealthSnapshot(
    val cameraId: String,
    val cameraName: String,
    val isOnline: Boolean = false,
    val actualFps: Float = 0f,
    val stallCount: Int = 0,
    val recoveryAttempts: Int = 0,
    val lastBenchmark: LatencyBenchmarkResult? = null,
    val lastVision: VisionFrameMetrics? = null,
    val rttHistoryMs: List<Long> = emptyList(),
    val uptimePercent: Float = 100f,
    val healthScore: Int = 100,
    // Strictly distinguish confirmed observed faults vs predictive trend warnings
    val confirmedFaults: List<String> = emptyList(),
    val predictiveWarnings: List<String> = emptyList(),
    val recommendations: List<String> = emptyList(),
    val lastUpdatedMs: Long = System.currentTimeMillis(),
)

object PredictiveHealthAnalyzer {

    /**
     * Evaluates real accumulated telemetry (no fabricated numbers) and separates
     * confirmed hardware/stream faults from predictive risk trends.
     */
    fun analyze(
        cameraId: String,
        cameraName: String,
        isOnline: Boolean,
        actualFps: Float,
        stallCount: Int,
        recoveryAttempts: Int,
        benchmark: LatencyBenchmarkResult?,
        vision: VisionFrameMetrics?,
        rttHistoryMs: List<Long>,
        totalChecks: Int,
        okChecks: Int,
    ): CameraHealthSnapshot {
        val confirmed = mutableListOf<String>()
        val predictive = mutableListOf<String>()
        val tips = mutableListOf<String>()

        if (!isOnline && totalChecks > 0) {
            confirmed.add("Mất kết nối luồng video (Confirmed)")
            tips.add("Kiểm tra nguồn camera, cổng RTSP/ONVIF và chế độ TCP.")
        }

        if (benchmark != null) {
            if (benchmark.samplesSucceeded == 0) {
                confirmed.add("Không phản hồi cổng TCP (100% mất gói)")
                tips.add("Xác nhận lại IP/DDNS hoặc tường lửa/Port Forwarding.")
            } else {
                if (benchmark.lossPercent >= 20f) {
                    confirmed.add("Mất kết nối từng đợt (${benchmark.lossPercent.toInt()}% lỗi probe)")
                    tips.add("Chuyển luồng sang Sub Stream (SD) hoặc ưu tiên mạng LAN dây.")
                } else if (benchmark.lossPercent > 0f) {
                    predictive.add("Xu hướng rớt gói nhẹ (${benchmark.lossPercent.toInt()}%) — nguy cơ ngắt luồng")
                }

                if (benchmark.jitterMs >= 45L) {
                    predictive.add("Jitter tăng cao (${benchmark.jitterMs} ms) — có thể gây giật hình")
                    tips.add("Bật RTSP over TCP để giảm rớt khung hình qua Wi-Fi/Internet.")
                }
                if (benchmark.avgRttMs >= 250L) {
                    predictive.add("Độ trễ mạng cao (RTT TB ${benchmark.avgRttMs} ms)")
                }
            }
        }

        // Linear trend check on real RTT history (>= 4 samples)
        if (rttHistoryMs.size >= 4) {
            val firstHalfAvg = rttHistoryMs.take(rttHistoryMs.size / 2).average()
            val secondHalfAvg = rttHistoryMs.drop(rttHistoryMs.size / 2).average()
            if (firstHalfAvg > 0 && secondHalfAvg > firstHalfAvg * 1.45 && secondHalfAvg - firstHalfAvg > 25.0) {
                predictive.add(
                    "Dự báo suy giảm kết nối: RTT tăng ${firstHalfAvg.toInt()}→${secondHalfAvg.toInt()} ms",
                )
                tips.add("Kiểm tra băng thông mạng hoặc thiết bị gây nhiễu Wi-Fi.")
            }
        }

        if (stallCount >= 3) {
            predictive.add("Luồng bị đệm/đứng hình lặp lại ($stallCount lần)")
            tips.add("Cân nhắc bật tự khôi phục hạ xuống luồng phụ (SD).")
        }

        if (actualFps in 0.1f..6.5f) {
            predictive.add("FPS thực tế thấp (${String.format("%.1f", actualFps)} fps)")
        }

        if (vision != null) {
            if (vision.isTamperedOrOccluded) {
                confirmed.add("Cảnh báo che ống kính / tối bất thường")
                tips.add("Kiểm tra vật cản trước ống kính hoặc nguồn hồng ngoại ban đêm.")
            }
            if (vision.isBlurred) {
                confirmed.add("Hình ảnh mờ (Sharpness ${vision.sharpnessScore.toInt()}/100)")
                tips.add("Lau kính che camera hoặc kiểm tra lại lấy nét (Focus).")
            }
            if (vision.isSceneShifted) {
                predictive.add("Phát hiện nghi lệch góc camera / đổi cảnh đột ngột")
                tips.add("Kiểm tra giá đỡ camera hoặc đưa PTZ về vị trí gốc (Home).")
            }
        }

        val uptime = if (totalChecks > 0) (okChecks * 100f) / totalChecks.toFloat() else 100f
        var score = 100
        score -= confirmed.size * 22
        score -= predictive.size * 10
        if (benchmark != null && benchmark.samplesSucceeded > 0) {
            score = ((score * 0.65f) + (benchmark.stabilityScore * 0.35f)).toInt()
        }
        score = score.coerceIn(0, 100)

        return CameraHealthSnapshot(
            cameraId = cameraId,
            cameraName = cameraName,
            isOnline = isOnline,
            actualFps = actualFps,
            stallCount = stallCount,
            recoveryAttempts = recoveryAttempts,
            lastBenchmark = benchmark,
            lastVision = vision,
            rttHistoryMs = rttHistoryMs.takeLast(16),
            uptimePercent = uptime,
            healthScore = score,
            confirmedFaults = confirmed,
            predictiveWarnings = predictive,
            recommendations = tips.distinct(),
        )
    }
}
