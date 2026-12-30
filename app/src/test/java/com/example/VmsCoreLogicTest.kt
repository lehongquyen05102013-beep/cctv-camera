package com.example

import com.example.data.CameraDevice
import com.example.digitaltwin.DigitalTwinAnalyzer
import com.example.events.EventSeverity
import com.example.events.NaturalLanguageSearch
import com.example.events.VmsEvent
import com.example.events.VmsEventType
import com.example.health.PredictiveHealthAnalyzer
import com.example.network.LatencyBenchmarkResult
import com.example.vision.VisionFrameMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VmsCoreLogicTest {

    @Test
    fun naturalLanguageSearch_parsesTypeColorAndTimeRange() {
        val now = 1_700_000_000_000L
        val parsed = NaturalLanguageSearch.parseQuery("xâm nhập màu đỏ hôm nay", nowMs = now)
        assertTrue(VmsEventType.INTRUSION in parsed.types)
        assertTrue("Đỏ" in parsed.colors)
        assertEquals(now - 24 * 60 * 60_000L, parsed.sinceMs)
    }

    @Test
    fun naturalLanguageSearch_filtersEventsAndCorrelatesMultiCamera() {
        val base = 1_700_000_000_000L
        val e1 = VmsEvent(
            id = "1",
            timestampMs = base,
            cameraId = "c1",
            cameraName = "Cổng chính",
            brandShort = "AXIS",
            type = VmsEventType.INTRUSION,
            severity = EventSeverity.WARNING,
            detail = "Xâm nhập vùng A",
            dominantColor = "Đỏ",
        )
        val e2 = VmsEvent(
            id = "2",
            timestampMs = base + 15_000L,
            cameraId = "c2",
            cameraName = "Sân sau",
            brandShort = "HIK",
            type = VmsEventType.LINE_CROSSING,
            severity = EventSeverity.WARNING,
            detail = "Vượt vạch ảo",
            dominantColor = "Xanh dương",
        )
        val e3 = VmsEvent(
            id = "3",
            timestampMs = base + 5 * 60_000L,
            cameraId = "c1",
            cameraName = "Cổng chính",
            brandShort = "AXIS",
            type = VmsEventType.BLUR,
            severity = EventSeverity.WARNING,
            detail = "Mờ ống kính",
        )

        val matched = NaturalLanguageSearch.filterEvents(
            events = listOf(e1, e2, e3),
            queryText = "xâm nhập đỏ",
            nowMs = base + 10_000L,
        )
        assertEquals(listOf("1"), matched.map { it.id })

        val chains = NaturalLanguageSearch.correlateIncidents(listOf(e1, e2, e3), windowMs = 60_000L)
        assertEquals(1, chains.size)
        assertEquals(2, chains.first().cameraNames.size)

        val csv = NaturalLanguageSearch.exportCsvReport(listOf(e1))
        assertTrue(csv.contains("timestamp,camera,brand,type,severity,dominant_color,zone,predictive,detail"))
        assertTrue(csv.contains("\"Cổng chính\""))
    }

    @Test
    fun digitalTwin_computesCoverageOverlapAndBlindSpots() {
        val camA = CameraDevice(
            id = "a",
            name = "Cam A",
            host = "192.168.1.10",
            twinX = 0.25f,
            twinY = 0.50f,
            twinHeadingDeg = 0f,
            twinFovDeg = 90f,
            twinRangeNorm = 0.55f,
        )
        val camB = CameraDevice(
            id = "b",
            name = "Cam B",
            host = "192.168.1.11",
            twinX = 0.75f,
            twinY = 0.50f,
            twinHeadingDeg = 180f,
            twinFovDeg = 90f,
            twinRangeNorm = 0.55f,
        )

        val result = DigitalTwinAnalyzer.analyze(listOf(camA, camB), gridSize = 16)
        assertEquals(2, result.placedCount)
        assertTrue(result.coveragePercent > 20f)
        assertTrue(result.overlapPercent > 0f)
        assertTrue(result.cooperationLinks.isNotEmpty())
        assertTrue(result.blindSpots.isNotEmpty())
        assertTrue(result.recommendedPoints.isNotEmpty())
    }

    @Test
    fun predictiveHealth_separatesConfirmedFaultsFromPredictiveTrends() {
        val bench = LatencyBenchmarkResult(
            host = "192.168.1.20",
            port = 554,
            minRttMs = 15L,
            avgRttMs = 280L,
            maxRttMs = 420L,
            jitterMs = 60L,
            lossPercent = 10f,
            samplesSucceeded = 9,
            samplesTotal = 10,
            stabilityScore = 52,
        )
        val vision = VisionFrameMetrics(
            sharpnessScore = 82f,
            lumaStdDev = 5f,
            motionPercent = 0f,
            sceneChangeScore = 0f,
            isTamperedOrOccluded = true,
            isBlurred = false,
            isSceneShifted = false,
            dominantColorName = "Đen",
            analysisTimeMs = 4L,
        )

        val snap = PredictiveHealthAnalyzer.analyze(
            cameraId = "c1",
            cameraName = "Cam Kho",
            isOnline = true,
            actualFps = 15f,
            stallCount = 4,
            recoveryAttempts = 2,
            benchmark = bench,
            vision = vision,
            rttHistoryMs = listOf(40L, 45L, 50L, 120L, 180L, 260L),
            totalChecks = 10,
            okChecks = 9,
        )

        assertTrue(snap.confirmedFaults.any { it.contains("che ống kính") })
        assertTrue(snap.predictiveWarnings.any { it.contains("Jitter") })
        assertTrue(snap.predictiveWarnings.any { it.contains("RTT tăng") })
        assertTrue(snap.healthScore < 70)
        assertTrue(snap.recommendations.isNotEmpty())
    }

    @Test
    fun localNetworkHelper_detectsPrivateLanHostsAndExtractsRtspHost() {
        assertTrue(com.example.network.LocalNetworkHelper.isPrivateLanHost("192.168.1.105"))
        assertTrue(com.example.network.LocalNetworkHelper.isPrivateLanHost("10.0.0.5"))
        assertTrue(com.example.network.LocalNetworkHelper.isPrivateLanHost("172.16.4.20"))
        assertEquals(false, com.example.network.LocalNetworkHelper.isPrivateLanHost("8.8.8.8"))
        assertEquals(false, com.example.network.LocalNetworkHelper.isPrivateLanHost("cam.example.com"))
        assertEquals(
            "192.168.1.88",
            com.example.network.LocalNetworkHelper.extractHostFromUrl("rtsp://admin:pass123@192.168.1.88:554/onvif1"),
        )
    }
}
