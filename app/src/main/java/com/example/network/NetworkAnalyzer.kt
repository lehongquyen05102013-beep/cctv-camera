package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface

data class NetworkSnapshot(
    val connected: Boolean = false,
    val transportLabel: String = "Không có kết nối",
    val localIp: String = "—",
    val subnetPrefix: String = "192.168.1",
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val signalDbm: Int? = null,
    val qualityLabel: String = "Không xác định"
)

/**
 * Inspects real Android network interface, IPv4 subnet, link bandwidth, and Wi-Fi signal strength.
 */
object NetworkAnalyzer {
    fun captureSnapshot(context: Context): NetworkSnapshot {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkSnapshot()
        val network = cm.activeNetwork ?: return NetworkSnapshot()
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkSnapshot()

        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Di động"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Mạng khác"
        }

        val localIp = findLocalIpv4()
        val subnetPrefix = localIp?.substringBeforeLast('.') ?: "192.168.1"
        val downKbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0)
        val upKbps = caps.linkUpstreamBandwidthKbps.coerceAtLeast(0)

        var rssiDbm: Int? = null
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val strength = caps.signalStrength
                if (strength != Int.MIN_VALUE && strength < 0) rssiDbm = strength
            }
            if (rssiDbm == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val rssi = runCatching { wm?.connectionInfo?.rssi }.getOrNull()
                if (rssi != null && rssi in -120..-1) rssiDbm = rssi
            }
        }

        val quality = when {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "Nội bộ (LAN)"
            downKbps >= 50_000 && (rssiDbm == null || rssiDbm >= -62) -> "Xuất sắc"
            downKbps >= 15_000 && (rssiDbm == null || rssiDbm >= -72) -> "Tốt"
            downKbps >= 3_000 -> "Trung bình"
            else -> "Yếu"
        }

        return NetworkSnapshot(
            connected = true,
            transportLabel = transport,
            localIp = localIp ?: "—",
            subnetPrefix = subnetPrefix,
            downstreamKbps = downKbps,
            upstreamKbps = upKbps,
            signalDbm = rssiDbm,
            qualityLabel = quality
        )
    }

    private fun findLocalIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank()) return ip
                    }
                }
            }
            null
        }.getOrNull()
    }
}
