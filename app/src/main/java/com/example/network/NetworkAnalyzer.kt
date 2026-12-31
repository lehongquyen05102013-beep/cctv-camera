package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build

data class NetworkSnapshot(
    val connected: Boolean = false,
    val transportLabel: String = "Không có kết nối",
    val localIp: String = "—",
    val subnetPrefix: String = "192.168.1",
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val signalDbm: Int? = null,
    val qualityLabel: String = "Không xác định",
    val hasLocalLanInterface: Boolean = false,
    val hasInternet: Boolean = false,
    val isCellularOnly: Boolean = false,
    val hasLocalNetworkPermission: Boolean = true
)

/**
 * Inspects real Android network interface, IPv4 subnet, link bandwidth, and Wi-Fi signal strength.
 * Prefers local Ethernet/Wi-Fi LAN networks even when they have no internet (e.g. isolated CCTV LAN)
 * while mobile data serves as the active internet route.
 */
object NetworkAnalyzer {
    fun captureSnapshot(context: Context): NetworkSnapshot {
        LocalNetworkHelper.init(context)
        val hasLocalPerm = LocalNetworkHelper.hasPermission(context)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkSnapshot(hasLocalNetworkPermission = hasLocalPerm)

        val lanNetwork = LocalNetworkHelper.findLocalLanNetwork(context)
        val activeNetwork = cm.activeNetwork
        val targetNetwork = lanNetwork ?: activeNetwork
            ?: return NetworkSnapshot(hasLocalNetworkPermission = hasLocalPerm)
        val caps = cm.getNetworkCapabilities(targetNetwork)
            ?: return NetworkSnapshot(hasLocalNetworkPermission = hasLocalPerm)

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val hasLan = lanNetwork != null
        val isCellularOnly = !hasLan && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                if (hasInternet) "Ethernet" else "Ethernet (LAN nội bộ)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                if (hasInternet) "Wi-Fi" else "Wi-Fi (LAN nội bộ)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Di động"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Mạng khác"
        }

        val localIp = LocalNetworkHelper.getIpv4ForNetwork(context, targetNetwork)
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
            !hasLocalPerm -> "Bị chặn quyền LAN"
            !hasInternet && hasLan -> "Nội bộ (LAN)"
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
            qualityLabel = quality,
            hasLocalLanInterface = hasLan,
            hasInternet = hasInternet,
            isCellularOnly = isCellularOnly,
            hasLocalNetworkPermission = hasLocalPerm
        )
    }
}
