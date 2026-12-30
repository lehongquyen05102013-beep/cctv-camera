package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.net.URLConnection
import javax.net.SocketFactory

data class LocalNetworkStatus(
    val hasInternet: Boolean,
    val hasLocalLan: Boolean,
    val localIp: String,
    val interfaceName: String,
)

/**
 * Resolves local Wi-Fi / Ethernet LAN networks independently from Internet reachability.
 * On Android 10+, when a Wi-Fi router has no Internet access, the OS may route default
 * sockets over cellular data (4G/5G) — binding LAN sockets directly to the Wi-Fi/Ethernet
 * Network keeps ONVIF, PTZ, LAN Discovery, and RTSP streams working offline.
 */
object LocalNetworkHelper {

    @Volatile
    private var cachedLanNetwork: Network? = null

    fun setCachedLanNetwork(network: Network?) {
        cachedLanNetwork = network
    }

    fun getCachedLanNetwork(): Network? = cachedLanNetwork

    fun inspect(context: Context): LocalNetworkStatus {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        var hasInternet = false
        var hasLanTransport = false
        var lanNet: Network? = null

        if (cm != null) {
            try {
                @Suppress("DEPRECATION")
                val networks = cm.allNetworks
                for (net in networks) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        hasInternet = true
                    }
                    val isLan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    if (isLan) {
                        hasLanTransport = true
                        if (lanNet == null) lanNet = net
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (lanNet != null) {
            cachedLanNetwork = lanNet
        } else if (!hasLanTransport) {
            cachedLanNetwork = null
        }

        val (localIp, intfName) = findLocalLanIpv4()
        val hasLocalLan = hasLanTransport || localIp.isNotEmpty()

        return LocalNetworkStatus(
            hasInternet = hasInternet,
            hasLocalLan = hasLocalLan,
            localIp = localIp,
            interfaceName = if (intfName.isNotEmpty()) intfName else if (hasInternet) "cellular" else "offline",
        )
    }

    fun findLanNetwork(context: Context): Network? {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return cachedLanNetwork
        return try {
            @Suppress("DEPRECATION")
            val networks = cm.allNetworks
            var found: Network? = null
            for (net in networks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) {
                    found = net
                    break
                }
            }
            cachedLanNetwork = found
            found
        } catch (_: Exception) {
            cachedLanNetwork
        }
    }

    fun findLocalLanIpv4(): Pair<String, String> {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "" to ""
            var fallbackIp = ""
            var fallbackName = ""
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val n = intf.name.lowercase()
                if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("tun") || n.startsWith("dummy")) {
                    continue
                }
                for (addr in intf.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isEmpty()) continue
                        if (n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("ap")) {
                            return ip to intf.name
                        }
                        if (fallbackIp.isEmpty()) {
                            fallbackIp = ip
                            fallbackName = intf.name
                        }
                    }
                }
            }
            fallbackIp to fallbackName
        } catch (_: Exception) {
            "" to ""
        }
    }

    fun isPrivateLanHost(rawHost: String): Boolean {
        val host = rawHost.trim().substringBefore("%")
        val parts = host.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        val (a, b) = octets[0] to octets[1]
        if (octets.any { it !in 0..255 }) return false
        return a == 10 ||
            a == 127 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }

    fun extractHostFromUrl(urlStr: String): String {
        return try {
            URL(urlStr).host.orEmpty()
        } catch (_: Exception) {
            val afterScheme = urlStr.substringAfter("://", urlStr)
            val authority = afterScheme.substringBefore("/").substringBefore("?")
            val withoutAuth = if (authority.contains("@")) authority.substringAfterLast("@") else authority
            withoutAuth.substringBefore(":")
        }
    }

    fun socketFactoryForHost(host: String): SocketFactory? {
        val lanNet = cachedLanNetwork ?: return null
        return if (isPrivateLanHost(host)) {
            try {
                lanNet.socketFactory
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    fun createSocketForHost(host: String, preferredLanNetwork: Network? = cachedLanNetwork): Socket {
        if (preferredLanNetwork != null && isPrivateLanHost(host)) {
            try {
                return preferredLanNetwork.socketFactory.createSocket()
            } catch (_: Exception) {
            }
        }
        return Socket()
    }

    fun openConnectionForUrl(url: URL): URLConnection {
        val lanNet = cachedLanNetwork
        if (lanNet != null && isPrivateLanHost(url.host.orEmpty())) {
            try {
                return lanNet.openConnection(url)
            } catch (_: Exception) {
            }
        }
        return url.openConnection()
    }
}
