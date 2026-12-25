package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlin.math.abs

data class LatencyBenchmarkResult(
    val host: String,
    val port: Int,
    val minRttMs: Long,
    val avgRttMs: Long,
    val maxRttMs: Long,
    val jitterMs: Long,
    val lossPercent: Float,
    val samplesSucceeded: Int,
    val samplesTotal: Int,
    val stabilityScore: Int,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class NetworkTopologySnapshot(
    val localIp: String,
    val subnetPrefix: String,
    val gatewayGuess: String,
    val interfaceName: String,
    val ipConflictHosts: List<String>,
)

object NetworkDiagnostics {

    /**
     * Real multi-sample TCP connect latency benchmark measuring actual RTT, jitter,
     * and connection failure rate against the camera's RTSP or ONVIF port.
     */
    suspend fun runLatencyBenchmark(
        host: String,
        port: Int,
        samples: Int = 5,
        timeoutMs: Int = 1800,
    ): LatencyBenchmarkResult = withContext(Dispatchers.IO) {
        val rtts = mutableListOf<Long>()
        val total = samples.coerceIn(1, 10)
        for (i in 0 until total) {
            val startNs = System.nanoTime()
            val ok = try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host.trim(), port), timeoutMs)
                    true
                }
            } catch (_: Exception) {
                false
            }
            if (ok) {
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                rtts.add(ms)
            }
        }
        val loss = ((total - rtts.size) * 100f) / total.toFloat()
        val min = rtts.minOrNull() ?: -1L
        val max = rtts.maxOrNull() ?: -1L
        val avg = if (rtts.isNotEmpty()) rtts.sum() / rtts.size else -1L
        val jitter = if (rtts.size >= 2) {
            var diffSum = 0L
            for (i in 1 until rtts.size) {
                diffSum += abs(rtts[i] - rtts[i - 1])
            }
            diffSum / (rtts.size - 1)
        } else {
            0L
        }
        val score = when {
            rtts.isEmpty() -> 0
            else -> {
                val lossPenalty = (loss * 0.7f).toInt()
                val rttPenalty = ((avg - 20L).coerceAtLeast(0L) / 8L).toInt().coerceAtMost(35)
                val jitterPenalty = (jitter / 4L).toInt().coerceAtMost(20)
                (100 - lossPenalty - rttPenalty - jitterPenalty).coerceIn(5, 100)
            }
        }

        LatencyBenchmarkResult(
            host = host.trim(),
            port = port,
            minRttMs = min,
            avgRttMs = avg,
            maxRttMs = max,
            jitterMs = jitter,
            lossPercent = loss,
            samplesSucceeded = rtts.size,
            samplesTotal = total,
            stabilityScore = score,
        )
    }

    fun getLocalNetworkInfo(knownHosts: List<String> = emptyList()): NetworkTopologySnapshot {
        var ip = ""
        var intfName = "offline"
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val n = intf.name.lowercase()
                    if (n.startsWith("tun") || n.startsWith("dummy")) continue
                    for (addr in intf.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            ip = addr.hostAddress.orEmpty()
                            intfName = intf.name
                            break
                        }
                    }
                    if (ip.isNotEmpty()) break
                }
            }
        } catch (_: Exception) {
        }
        val prefix = if (ip.contains(".")) ip.substringBeforeLast(".") else ""
        val gateway = if (prefix.isNotEmpty()) "$prefix.1" else ""
        // Detect duplicate host entries configured across multiple camera records with conflicting ports/names
        val conflicts = knownHosts
            .groupingBy { it.trim().lowercase() }
            .eachCount()
            .filter { it.key.isNotBlank() && it.value > 1 }
            .keys
            .toList()
        return NetworkTopologySnapshot(
            localIp = ip,
            subnetPrefix = if (prefix.isNotEmpty()) "$prefix.0/24" else "",
            gatewayGuess = gateway,
            interfaceName = intfName,
            ipConflictHosts = conflicts,
        )
    }
}
