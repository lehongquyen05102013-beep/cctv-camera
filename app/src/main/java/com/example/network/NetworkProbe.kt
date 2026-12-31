package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress

data class ProbeMetrics(
    val host: String,
    val port: Int,
    val resolvedIp: String = "",
    val avgLatencyMs: Int = -1,
    val minLatencyMs: Int = -1,
    val maxLatencyMs: Int = -1,
    val packetLossPct: Float = 100f,
    val reachable: Boolean = false,
    val error: String = ""
)

data class DiscoveredLanHost(
    val ip: String,
    val openPorts: List<Int>,
    val latencyMs: Int
) {
    val likelyRtspPort: Int
        get() = openPorts.firstOrNull { it == 554 || it == 8554 || it == 10554 } ?: 554

    val likelyOnvifPort: Int
        get() = openPorts.firstOrNull { it == 80 || it == 8080 || it == 8899 || it == 8000 } ?: 80
}

/**
 * Real TCP latency/packet-loss probe (works for LAN, WAN, IP, DDNS) and async LAN camera scanner.
 */
object NetworkProbe {
    val CAMERA_PORTS = listOf(554, 8554, 80, 8080, 8899, 8000, 37777)

    suspend fun measureHost(
        host: String,
        port: Int,
        samples: Int = 4,
        timeoutMs: Int = 1800
    ): ProbeMetrics = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty() || port !in 1..65535) {
            return@withContext ProbeMetrics(cleanHost, port, error = "Host hoặc cổng không hợp lệ")
        }
        val resolvedIp = runCatching {
            InetAddress.getByName(cleanHost).hostAddress.orEmpty()
        }.getOrElse {
            return@withContext ProbeMetrics(
                host = cleanHost,
                port = port,
                error = "Không phân giải được DNS/DDNS: ${cleanHost}"
            )
        }
        if (LocalNetworkHelper.isLocalHost(resolvedIp) && !LocalNetworkHelper.hasPermission()) {
            return@withContext ProbeMetrics(
                host = cleanHost,
                port = port,
                resolvedIp = resolvedIp,
                error = LocalNetworkHelper.friendlyErrorMessage(error = null, host = resolvedIp)
            )
        }
        val latencies = mutableListOf<Int>()
        var failures = 0
        var lastError: Throwable? = null
        repeat(samples.coerceIn(1, 10)) {
            val start = System.nanoTime()
            val result = runCatching {
                LocalNetworkHelper.createSocket(resolvedIp).use { socket ->
                    socket.connect(InetSocketAddress(resolvedIp, port), timeoutMs)
                }
            }
            if (result.isSuccess) {
                val ms = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
                latencies.add(ms)
            } else {
                lastError = result.exceptionOrNull()
                failures++
            }
        }
        val loss = (failures.toFloat() / samples.coerceIn(1, 10).toFloat()) * 100f
        if (latencies.isEmpty()) {
            val detail = if (lastError != null) {
                LocalNetworkHelper.friendlyErrorMessage(
                    error = lastError,
                    host = resolvedIp,
                    fallback = "Không phản hồi TCP ($resolvedIp:$port)"
                )
            } else {
                "Không phản hồi TCP ($resolvedIp:$port)"
            }
            ProbeMetrics(
                host = cleanHost,
                port = port,
                resolvedIp = resolvedIp,
                packetLossPct = 100f,
                reachable = false,
                error = detail
            )
        } else {
            ProbeMetrics(
                host = cleanHost,
                port = port,
                resolvedIp = resolvedIp,
                avgLatencyMs = latencies.average().toInt(),
                minLatencyMs = latencies.minOrNull() ?: -1,
                maxLatencyMs = latencies.maxOrNull() ?: -1,
                packetLossPct = loss,
                reachable = true,
                error = ""
            )
        }
    }

    suspend fun scanLanSubnet(
        subnetPrefix: String,
        ports: List<Int> = listOf(554, 80, 8899, 8000, 8554),
        onProgress: (Float) -> Unit = {}
    ): List<DiscoveredLanHost> = withContext(Dispatchers.IO) {
        if (!LocalNetworkHelper.hasPermission()) {
            return@withContext emptyList()
        }
        val cleanPrefix = subnetPrefix.trim().trimEnd('.')
        val semaphore = Semaphore(28)
        var done = 0
        val total = 254
        val results = coroutineScope {
            (1..total).map { octet ->
                async {
                    val ip = "$cleanPrefix.$octet"
                    val host = semaphore.withPermit {
                        val open = mutableListOf<Int>()
                        var bestLatency = Int.MAX_VALUE
                        for (port in ports) {
                            val start = System.nanoTime()
                            val ok = runCatching {
                                LocalNetworkHelper.createSocket(ip).use { s ->
                                    s.connect(InetSocketAddress(ip, port), 260)
                                }
                            }.isSuccess
                            if (ok) {
                                val ms = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
                                if (ms < bestLatency) bestLatency = ms
                                open.add(port)
                            }
                        }
                        if (open.isNotEmpty()) {
                            DiscoveredLanHost(ip, open, bestLatency)
                        } else null
                    }
                    synchronized(this@withContext) {
                        done++
                        onProgress(done.toFloat() / total.toFloat())
                    }
                    host
                }
            }.awaitAll().filterNotNull()
        }
        results.sortedWith(
            compareByDescending<DiscoveredLanHost> { it.openPorts.contains(554) || it.openPorts.contains(8554) }
                .thenBy { it.latencyMs }
        )
    }
}

object BandwidthManager {
    data class Recommendation(
        val totalDemandKbps: Int,
        val availableDownKbps: Int,
        val utilizationPct: Int,
        val suggestedQuality: String,
        val advice: String
    )

    fun evaluate(
        activeBitratesKbps: List<Int>,
        availableDownKbps: Int,
        lowBandwidthEnabled: Boolean
    ): Recommendation {
        val totalDemand = activeBitratesKbps.sum()
        val effectiveAvail = availableDownKbps.coerceAtLeast(1)
        val pct = if (availableDownKbps > 0) ((totalDemand.toFloat() / effectiveAvail) * 100).toInt() else 0
        val advice = when {
            lowBandwidthEnabled -> "Đang bật chế độ tiết kiệm mạng — ưu tiên luồng phụ (Sub-stream)."
            activeBitratesKbps.isEmpty() -> "Chưa có luồng hình trực tiếp đang chạy."
            availableDownKbps <= 0 -> "Chưa đo được băng thông mạng khả dụng."
            pct >= 80 -> "Tải băng thông cao ($pct%) — nên chuyển sang Luồng phụ hoặc giảm số ô lưới."
            pct >= 50 -> "Tải trung bình ($pct%) — hệ thống hoạt động ổn định."
            else -> "Dư địa băng thông tốt ($pct%) — đủ cho Luồng chính HD/Full HD."
        }
        val quality = when {
            lowBandwidthEnabled || pct >= 80 -> "Luồng phụ"
            else -> "Luồng chính"
        }
        return Recommendation(
            totalDemandKbps = totalDemand,
            availableDownKbps = availableDownKbps,
            utilizationPct = pct.coerceIn(0, 999),
            suggestedQuality = quality,
            advice = advice
        )
    }
}
