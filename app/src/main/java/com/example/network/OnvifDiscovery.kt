package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import com.example.data.CameraBrand
import com.example.data.CameraUrlBuilder
import com.example.data.DiscoveredCamera
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class DiscoveryUpdate(
    val isScanning: Boolean,
    val subnetPrefix: String,
    val scannedCount: Int,
    val totalCount: Int,
    val devices: List<DiscoveredCamera>,
    val hasLocalLan: Boolean,
)

/**
 * Dual-mode LAN auto-discovery:
 * 1) Real WS-Discovery UDP multicast Probe (239.255.255.250:3702) for Axis, Hikvision, Dahua, Reolink, Uniview, Hanwha...
 * 2) Active /24 TCP port probe covering Yoosee (5000), XMeye (8899/34567), Tapo (2020), Foscam (888), RTSP (554)...
 */
object OnvifDiscovery {

    private val probePorts = listOf(554, 80, 5000, 8899, 8000, 2020, 8080, 888, 34567, 8554)

    fun scanLan(context: Context): Flow<DiscoveryUpdate> = flow {
        val localIp = findLocalIpv4()
        if (localIp == null) {
            emit(
                DiscoveryUpdate(
                    isScanning = false,
                    subnetPrefix = "",
                    scannedCount = 0,
                    totalCount = 0,
                    devices = emptyList(),
                    hasLocalLan = false,
                ),
            )
            return@flow
        }

        val prefix = localIp.substringBeforeLast(".")
        val found = ConcurrentHashMap<String, DiscoveredCamera>()

        emit(
            DiscoveryUpdate(
                isScanning = true,
                subnetPrefix = "$prefix.0/24",
                scannedCount = 0,
                totalCount = 254,
                devices = emptyList(),
                hasLocalLan = true,
            ),
        )

        // Phase 1: WS-Discovery multicast Probe (with MulticastLock)
        val wsResults = runWsDiscovery(context.applicationContext)
        wsResults.forEach { dev ->
            found[dev.host] = dev
        }
        emit(
            DiscoveryUpdate(
                isScanning = true,
                subnetPrefix = "$prefix.0/24",
                scannedCount = 12,
                totalCount = 254,
                devices = found.values.sortedBy { it.host },
                hasLocalLan = true,
            ),
        )

        // Phase 2: Fast parallel TCP port scan across /24 subnet (catches Yoosee/XMeye/Tapo behind multicast filters)
        val counter = AtomicInteger(0)
        val semaphore = Semaphore(32)
        val hostIndices = (1..254).toList()

        for (chunk in hostIndices.chunked(24)) {
            coroutineScope {
                chunk.map { lastOctet ->
                    async(Dispatchers.IO) {
                        val ip = "$prefix.$lastOctet"
                        semaphore.withPermit {
                            if (ip != localIp) {
                                val open = mutableListOf<Int>()
                                for (port in probePorts) {
                                    if (isTcpPortOpen(ip, port, timeoutMs = 170)) {
                                        open.add(port)
                                    }
                                }
                                if (open.isNotEmpty() && (554 in open || 5000 in open || 8899 in open || 2020 in open || 34567 in open || 8554 in open || 8000 in open || (80 in open && found.containsKey(ip)))) {
                                    val existing = found[ip]
                                    val guessedBrand = if (existing != null && existing.detectedBrand != CameraBrand.GENERIC) {
                                        existing.detectedBrand
                                    } else {
                                        CameraUrlBuilder.guessBrandFromPorts(open)
                                    }
                                    val onvifPort = existing?.onvifPort ?: when {
                                        5000 in open -> 5000
                                        8899 in open -> 8899
                                        2020 in open -> 2020
                                        8000 in open -> 8000
                                        888 in open -> 888
                                        80 in open -> 80
                                        8080 in open -> 8080
                                        else -> guessedBrand.defaultOnvifPort
                                    }
                                    val rtspPort = when {
                                        554 in open -> 554
                                        8554 in open -> 8554
                                        else -> guessedBrand.defaultRtspPort
                                    }
                                    found[ip] = DiscoveredCamera(
                                        host = ip,
                                        onvifPort = onvifPort,
                                        rtspPort = rtspPort,
                                        xAddr = existing?.xAddr.orEmpty(),
                                        detectedBrand = guessedBrand,
                                        openPorts = open,
                                        label = existing?.label?.ifBlank { guessedBrand.displayName }
                                            ?: guessedBrand.displayName,
                                        source = if (existing != null) "ONVIF + TCP" else "TCP Scan",
                                    )
                                }
                            }
                            counter.incrementAndGet()
                        }
                    }
                }.awaitAll()
            }
            emit(
                DiscoveryUpdate(
                    isScanning = true,
                    subnetPrefix = "$prefix.0/24",
                    scannedCount = counter.get().coerceAtMost(254),
                    totalCount = 254,
                    devices = found.values.sortedBy { it.host },
                    hasLocalLan = true,
                ),
            )
        }

        emit(
            DiscoveryUpdate(
                isScanning = false,
                subnetPrefix = "$prefix.0/24",
                scannedCount = 254,
                totalCount = 254,
                devices = found.values.sortedBy { it.host },
                hasLocalLan = true,
            ),
        )
    }.flowOn(Dispatchers.IO)

    private fun runWsDiscovery(appContext: Context): List<DiscoveredCamera> {
        val results = mutableMapOf<String, DiscoveredCamera>()
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("cctv_ws_discovery")?.apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: Exception) {
            }
        }

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                soTimeout = 1400
                broadcast = true
            }
            val group = InetAddress.getByName("239.255.255.250")
            val messageId = UUID.randomUUID().toString()
            val probeXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                            xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                            xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                            xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
                  <e:Header>
                    <w:MessageID>uuid:$messageId</w:MessageID>
                    <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04/discovery</w:To>
                    <w:Action e:mustUnderstand="true">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
                  </e:Header>
                  <e:Body>
                    <d:Probe>
                      <d:Types>dn:NetworkVideoTransmitter</d:Types>
                    </d:Probe>
                  </e:Body>
                </e:Envelope>
            """.trimIndent().toByteArray(Charsets.UTF_8)

            // Send twice to reduce UDP packet loss
            val packet = DatagramPacket(probeXml, probeXml.size, group, 3702)
            socket.send(packet)
            socket.send(packet)

            val buf = ByteArray(8192)
            val deadline = System.currentTimeMillis() + 2600L
            while (System.currentTimeMillis() < deadline) {
                try {
                    val responsePacket = DatagramPacket(buf, buf.size)
                    socket.receive(responsePacket)
                    val xml = String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8)
                    val senderIp = responsePacket.address?.hostAddress ?: continue
                    val xAddr = Regex("""<(?:\w+:)?XAddrs>(.*?)</(?:\w+:)?XAddrs>""", RegexOption.IGNORE_CASE)
                        .find(xml)?.groupValues?.get(1)?.trim()?.split(" ")?.firstOrNull().orEmpty()
                    val scopes = Regex("""<(?:\w+:)?Scopes>(.*?)</(?:\w+:)?Scopes>""", RegexOption.IGNORE_CASE)
                        .find(xml)?.groupValues?.get(1).orEmpty()

                    val parsedPort = try {
                        if (xAddr.isNotBlank()) URL(xAddr).port.takeIf { it > 0 } ?: 80 else 80
                    } catch (_: Exception) {
                        80
                    }
                    val brand = CameraUrlBuilder.guessBrandFromText("$scopes $xAddr")
                    val modelHint = scopes.split(" ")
                        .firstOrNull { it.contains("/name/", ignoreCase = true) }
                        ?.substringAfterLast("/")
                        ?.replace("%20", " ")
                        .orEmpty()

                    results[senderIp] = DiscoveredCamera(
                        host = senderIp,
                        onvifPort = parsedPort,
                        rtspPort = brand.defaultRtspPort,
                        xAddr = xAddr,
                        detectedBrand = brand,
                        openPorts = listOf(parsedPort),
                        label = modelHint.ifBlank { brand.displayName },
                        source = "WS-Discovery",
                    )
                } catch (_: Exception) {
                    break
                }
            }
        } catch (_: Exception) {
            // Network may block multicast UDP
        } finally {
            socket?.close()
            try {
                if (multicastLock?.isHeld == true) multicastLock.release()
            } catch (_: Exception) {
            }
        }
        return results.values.toList()
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun findLocalIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                if (name.startsWith("rmnet") || name.startsWith("tun") || name.startsWith("dummy")) {
                    continue
                }
                for (addr in intf.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
