package com.example.network

import android.content.Context
import android.net.Network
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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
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
    val hasInternet: Boolean = true,
)

/**
 * Dual-mode LAN auto-discovery (works on local Wi-Fi/Ethernet even without Internet):
 * 1) Real WS-Discovery UDP multicast Probe (239.255.255.250:3702) + subnet broadcast fallback,
 *    bound explicitly to the active Wi-Fi/Ethernet Network so Android won't route it over 4G/5G.
 * 2) Active /24 TCP port probe covering Yoosee (5000), XMeye (8899/34567), Tapo (2020), Foscam (888), RTSP (554)...
 */
object OnvifDiscovery {

    private val probePorts = listOf(554, 80, 5000, 8899, 8000, 2020, 8080, 888, 34567, 8554)

    fun scanLan(context: Context): Flow<DiscoveryUpdate> = flow {
        val appContext = context.applicationContext
        val netStatus = LocalNetworkHelper.inspect(appContext)
        val lanNetwork = LocalNetworkHelper.findLanNetwork(appContext)
        val localIp = netStatus.localIp.ifBlank { null }

        if (localIp == null) {
            emit(
                DiscoveryUpdate(
                    isScanning = false,
                    subnetPrefix = "",
                    scannedCount = 0,
                    totalCount = 0,
                    devices = emptyList(),
                    hasLocalLan = false,
                    hasInternet = netStatus.hasInternet,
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
                hasInternet = netStatus.hasInternet,
            ),
        )

        // Phase 1: WS-Discovery multicast + subnet broadcast Probe (bound to Wi-Fi/Ethernet)
        val wsResults = runWsDiscovery(appContext, localIp, prefix, lanNetwork)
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
                hasInternet = netStatus.hasInternet,
            ),
        )

        // Phase 2: Fast parallel TCP port scan across /24 subnet (bound to Wi-Fi/Ethernet)
        val counter = AtomicInteger(0)
        val semaphore = Semaphore(40)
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
                                    if (isTcpPortOpen(ip, port, timeoutMs = 350, lanNetwork = lanNetwork)) {
                                        open.add(port)
                                    }
                                }
                                if (
                                    open.isNotEmpty() && (
                                        554 in open ||
                                            5000 in open ||
                                            8899 in open ||
                                            2020 in open ||
                                            34567 in open ||
                                            8554 in open ||
                                            8000 in open ||
                                            888 in open ||
                                            (80 in open && found.containsKey(ip))
                                        )
                                ) {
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
                    hasInternet = netStatus.hasInternet,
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
                hasInternet = netStatus.hasInternet,
            ),
        )
    }.flowOn(Dispatchers.IO)

    private fun runWsDiscovery(
        appContext: Context,
        localIp: String,
        prefix: String,
        lanNetwork: Network?,
    ): List<DiscoveredCamera> {
        val results = mutableMapOf<String, DiscoveredCamera>()
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("cctv_ws_discovery")?.apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (_: Exception) {
            }
        }

        var socket: MulticastSocket? = null
        try {
            val localInet = InetAddress.getByName(localIp)
            socket = MulticastSocket(null).apply {
                reuseAddress = true
                soTimeout = 1400
                broadcast = true
                bind(InetSocketAddress(localInet, 0))
            }
            // Bind directly to Wi-Fi/Ethernet so Android won't drop packets when Internet is down
            if (lanNetwork != null) {
                try {
                    lanNetwork.bindSocket(socket)
                } catch (_: Exception) {
                }
            }
            try {
                val nif = NetworkInterface.getByInetAddress(localInet)
                if (nif != null) {
                    socket.networkInterface = nif
                }
            } catch (_: Exception) {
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

            // Send multicast twice to reduce UDP loss
            val multicastPacket = DatagramPacket(probeXml, probeXml.size, group, 3702)
            socket.send(multicastPacket)
            socket.send(multicastPacket)

            // Also send subnet broadcast fallback for routers that block multicast
            try {
                val bcast = InetAddress.getByName("$prefix.255")
                socket.send(DatagramPacket(probeXml, probeXml.size, bcast, 3702))
            } catch (_: Exception) {
            }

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
            // Network may block multicast UDP; Phase 2 TCP scan still runs
        } finally {
            socket?.close()
            try {
                if (multicastLock?.isHeld == true) multicastLock.release()
            } catch (_: Exception) {
            }
        }
        return results.values.toList()
    }

    private fun isTcpPortOpen(
        host: String,
        port: Int,
        timeoutMs: Int,
        lanNetwork: Network?,
    ): Boolean {
        return try {
            LocalNetworkHelper.createSocketForHost(host, lanNetwork).use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
