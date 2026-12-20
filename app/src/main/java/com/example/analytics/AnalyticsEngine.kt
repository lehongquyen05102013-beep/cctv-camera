package com.example.analytics

import com.example.camera.CameraDevice
import com.example.camera.CameraStatus
import com.example.database.ConnectionLogEntity
import com.example.database.EventEntity

data class SiteHealthSummary(
    val siteName: String,
    val total: Int,
    val online: Int,
    val offline: Int,
    val avgHealth: Int,
    val totalBitrateKbps: Int
)

data class VmsAnalyticsSummary(
    val totalCameras: Int = 0,
    val onlineCount: Int = 0,
    val connectingCount: Int = 0,
    val offlineCount: Int = 0,
    val unknownCount: Int = 0,
    val avgHealthScore: Int = 0,
    val uptimePct: Float = 0f,
    val avgLatencyMs: Int = 0,
    val avgPacketLossPct: Float = 0f,
    val totalBitrateKbps: Int = 0,
    val avgFps: Float = 0f,
    val criticalAlertsCount: Int = 0,
    val warningAlertsCount: Int = 0,
    val siteSummaries: List<SiteHealthSummary> = emptyList(),
    val recentLatencySeries: List<Int> = emptyList(),
    val recentBitrateSeries: List<Int> = emptyList()
)

object AnalyticsEngine {
    fun compute(
        cameras: List<CameraDevice>,
        events: List<EventEntity>,
        logs: List<ConnectionLogEntity>
    ): VmsAnalyticsSummary {
        if (cameras.isEmpty()) {
            return VmsAnalyticsSummary(
                criticalAlertsCount = events.count { it.severity == "CRITICAL" && !it.acknowledged },
                warningAlertsCount = events.count { it.severity == "WARNING" && !it.acknowledged }
            )
        }
        val online = cameras.count { it.status == CameraStatus.ONLINE }
        val connecting = cameras.count { it.status == CameraStatus.CONNECTING }
        val offline = cameras.count { it.status == CameraStatus.OFFLINE }
        val unknown = cameras.count { it.status == CameraStatus.UNKNOWN }
        val avgHealth = cameras.map { it.activeHealthScore }.average().toInt()
        val latencyValues = cameras.filter { it.lastLatencyMs > 0 }.map { it.lastLatencyMs }
        val avgLatency = if (latencyValues.isNotEmpty()) latencyValues.average().toInt() else 0
        val avgLoss = cameras.map { it.packetLossPct }.average().toFloat()
        val totalBitrate = cameras.filter { it.status == CameraStatus.ONLINE }.sumOf { it.lastBitrateKbps }
        val fpsValues = cameras.filter { it.lastFps > 0f }.map { it.lastFps }
        val avgFps = if (fpsValues.isNotEmpty()) fpsValues.average().toFloat() else 0f

        val checkedLogs = logs.filter { it.status == "ONLINE" || it.status == "OFFLINE" }
        val uptimePct = if (checkedLogs.isNotEmpty()) {
            (checkedLogs.count { it.status == "ONLINE" }.toFloat() / checkedLogs.size.toFloat()) * 100f
        } else {
            val measured = online + offline
            if (measured > 0) (online.toFloat() / measured.toFloat()) * 100f else 0f
        }

        val sites = cameras.groupBy { it.siteName.ifBlank { "Địa điểm chính" } }
            .map { (site, list) ->
                SiteHealthSummary(
                    siteName = site,
                    total = list.size,
                    online = list.count { it.status == CameraStatus.ONLINE },
                    offline = list.count { it.status == CameraStatus.OFFLINE },
                    avgHealth = list.map { it.activeHealthScore }.average().toInt(),
                    totalBitrateKbps = list.sumOf { it.lastBitrateKbps }
                )
            }.sortedBy { it.siteName }

        val latencySeries = logs.filter { it.latencyMs > 0 }.take(24).reversed().map { it.latencyMs }
        val bitrateSeries = logs.filter { it.bitrateKbps > 0 }.take(24).reversed().map { it.bitrateKbps }

        return VmsAnalyticsSummary(
            totalCameras = cameras.size,
            onlineCount = online,
            connectingCount = connecting,
            offlineCount = offline,
            unknownCount = unknown,
            avgHealthScore = avgHealth,
            uptimePct = uptimePct,
            avgLatencyMs = avgLatency,
            avgPacketLossPct = avgLoss,
            totalBitrateKbps = totalBitrate,
            avgFps = avgFps,
            criticalAlertsCount = events.count { it.severity == "CRITICAL" && !it.acknowledged },
            warningAlertsCount = events.count { it.severity == "WARNING" && !it.acknowledged },
            siteSummaries = sites,
            recentLatencySeries = latencySeries,
            recentBitrateSeries = bitrateSeries
        )
    }
}
