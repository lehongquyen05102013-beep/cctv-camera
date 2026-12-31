package com.example.network

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket
import java.net.URI
import javax.net.SocketFactory

/**
 * Centralizes Android 17 (API 37+) Local Network Protection (`ACCESS_LOCAL_NETWORK`)
 * permission checks and explicit Wi-Fi/Ethernet socket routing so local IP cameras work
 * reliably even on dual Wi-Fi (no-internet) + cellular networks.
 */
object LocalNetworkHelper {
    const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val API_LOCAL_NETWORK_ENFORCED = 37

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun requiresRuntimePermission(): Boolean {
        return Build.VERSION.SDK_INT >= API_LOCAL_NETWORK_ENFORCED
    }

    fun hasPermission(context: Context? = appContext): Boolean {
        if (!requiresRuntimePermission()) return true
        val ctx = context ?: return true
        return ContextCompat.checkSelfPermission(
            ctx,
            PERMISSION_ACCESS_LOCAL_NETWORK
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * Returns true for private/LAN hosts (RFC1918, link-local, loopback, multicast, `.local` mDNS).
     */
    fun isLocalHost(host: String): Boolean {
        val raw = host.trim()
            .removePrefix("[")
            .removeSuffix("]")
            .lowercase()
        if (raw.isEmpty()) return false
        if (raw == "localhost" || raw.endsWith(".local") || raw.endsWith(".lan")) return true

        // IPv6 local scopes: loopback (::1), ULA (fc00::/7), link-local (fe80::/10), multicast (ff00::/8)
        if (':' in raw) {
            return raw == "::1" ||
                raw.startsWith("fc") ||
                raw.startsWith("fd") ||
                raw.startsWith("fe8") ||
                raw.startsWith("fe9") ||
                raw.startsWith("fea") ||
                raw.startsWith("feb") ||
                raw.startsWith("ff")
        }

        // IPv4 literal check
        val parts = raw.split('.')
        if (parts.size == 4) {
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val a = octets[0]
            val b = octets[1]
            return a == 10 ||
                a == 127 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254) ||
                (a in 224..239)
        }
        return false
    }

    fun isLocalUrl(url: String): Boolean {
        val host = extractHost(url) ?: return false
        return isLocalHost(host)
    }

    fun extractHost(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            URI(trimmed).host
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://(?:[^@/]+@)?(\\[[^\\]]+]|[^:/?#]+)")
                .find(trimmed)?.groupValues?.getOrNull(1)
    }

    /**
     * Finds the best local LAN network interface (Ethernet preferred over Wi-Fi),
     * even if it has no internet access (e.g. isolated CCTV NVR router or camera hotspot).
     */
    @Suppress("DEPRECATION")
    fun findLocalLanNetwork(context: Context? = appContext): Network? {
        val ctx = context ?: return null
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        var wifiNetwork: Network? = null
        val networks = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
        for (net in networks) {
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return net
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && wifiNetwork == null) {
                wifiNetwork = net
            }
        }
        return wifiNetwork
    }

    @Suppress("DEPRECATION")
    fun hasOnlyCellular(context: Context? = appContext): Boolean {
        val ctx = context ?: return false
        if (findLocalLanNetwork(ctx) != null) return false
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }

    fun getIpv4ForNetwork(context: Context?, network: Network?): String? {
        if (context != null && network != null) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val lp = runCatching { cm?.getLinkProperties(network) }.getOrNull()
            val linkIp = lp?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                ?.hostAddress
            if (!linkIp.isNullOrBlank()) return linkIp
            val fallbackLinkIp = lp?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
            if (!fallbackLinkIp.isNullOrBlank()) return fallbackLinkIp
        }
        return findFirstLocalIpv4()
    }

    private fun findFirstLocalIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var fallback: String? = null
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (isLocalHost(ip) && !addr.isLinkLocalAddress) return ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback
        }.getOrNull()
    }

    /**
     * Creates a TCP socket bound to the local Wi-Fi/Ethernet network when targeting a LAN host.
     */
    fun createSocket(host: String, context: Context? = appContext): Socket {
        if (isLocalHost(host)) {
            val lanNet = findLocalLanNetwork(context)
            if (lanNet != null) {
                val bound = runCatching { lanNet.socketFactory.createSocket() }.getOrNull()
                if (bound != null) return bound
            }
        }
        return Socket()
    }

    /**
     * Returns the Wi-Fi/Ethernet SocketFactory when targeting a local LAN host/URL,
     * keeping public internet traffic on the default internet-capable network.
     */
    fun createSocketFactoryForHost(host: String, context: Context? = appContext): SocketFactory? {
        if (!isLocalHost(host)) return null
        return findLocalLanNetwork(context)?.socketFactory
    }

    fun createSocketFactoryForUrl(url: String?, context: Context? = appContext): SocketFactory? {
        if (url.isNullOrBlank()) return null
        val host = extractHost(url) ?: return null
        return createSocketFactoryForHost(host, context)
    }

    /**
     * Binds a UDP socket (e.g. WS-Discovery multicast) to the Wi-Fi/Ethernet interface.
     */
    fun bindDatagramSocket(context: Context?, socket: DatagramSocket): Boolean {
        val lanNet = findLocalLanNetwork(context) ?: return false
        return runCatching {
            lanNet.bindSocket(socket)
            true
        }.getOrDefault(false)
    }

    /**
     * Returns a clear, actionable Vietnamese message for local network permission or routing errors.
     */
    fun friendlyErrorMessage(
        context: Context? = appContext,
        error: Throwable?,
        host: String = "",
        fallback: String = "Không thể kết nối mạng cục bộ."
    ): String {
        val raw = error?.message.orEmpty()
        val lower = raw.lowercase()
        val isLocal = host.isBlank() || isLocalHost(host)

        if (isLocal && !hasPermission(context)) {
            return "Chưa có quyền Mạng cục bộ (Android 17). Hãy cấp quyền trong ứng dụng hoặc Cài đặt."
        }
        if (error is SecurityException || "eperm" in lower || "eacces" in lower || "operation not permitted" in lower || "permission denied" in lower) {
            return if (requiresRuntimePermission() && isLocal) {
                "Android chặn kết nối mạng cục bộ (thiếu quyền Mạng cục bộ / ACCESS_LOCAL_NETWORK)."
            } else {
                "Hệ thống từ chối quyền kết nối mạng cục bộ ($raw)."
            }
        }
        if ("enetunreach" in lower || "ehostunreach" in lower || "network is unreachable" in lower) {
            return if (hasOnlyCellular(context) && isLocal) {
                "Điện thoại đang chỉ dùng 4G/5G — hãy kết nối Wi-Fi cùng mạng với camera."
            } else {
                "Không tìm thấy đường tới mạng camera ($host)."
            }
        }
        if (isLocal && hasOnlyCellular(context) && ("timeout" in lower || "timed out" in lower)) {
            return "Hết thời gian chờ: điện thoại đang dùng 4G/5G, chưa kết nối Wi-Fi LAN của camera."
        }
        return raw.take(140).ifBlank { fallback }
    }
}
