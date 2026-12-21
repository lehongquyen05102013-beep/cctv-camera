package com.example.onvif

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.UUID

data class DiscoveredOnvifDevice(
    val host: String,
    val port: Int,
    val xAddr: String,
    val endpointRef: String,
    val types: String,
    val scopes: String
) {
    val displayModel: String
        get() {
            val nameMatch = Regex("onvif://www\\.onvif\\.org/name/([^\\s]+)").find(scopes)
            val hardwareMatch = Regex("onvif://www\\.onvif\\.org/hardware/([^\\s]+)").find(scopes)
            return listOfNotNull(
                hardwareMatch?.groupValues?.getOrNull(1),
                nameMatch?.groupValues?.getOrNull(1)
            ).joinToString(" • ")
                .replace("%20", " ")
                .ifBlank { "Thiết bị ONVIF" }
        }
}

/**
 * Real WS-Discovery multicast probe (239.255.255.250:3702) for ONVIF NetworkVideoTransmitter devices.
 */
object OnvifDiscoveryClient {
    private const val MULTICAST_ADDR = "239.255.255.250"
    private const val MULTICAST_PORT = 3702

    suspend fun discover(context: Context, timeoutMs: Int = 3500): List<DiscoveredOnvifDevice> =
        withContext(Dispatchers.IO) {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = wifiManager?.createMulticastLock("cctv_onvif_discovery")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
            val found = linkedMapOf<String, DiscoveredOnvifDevice>()
            var socket: DatagramSocket? = null
            try {
                val messageId = "uuid:${UUID.randomUUID()}"
                val probeXml = """
                    <?xml version="1.0" encoding="utf-8"?>
                    <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                                xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                                xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                                xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
                      <e:Header>
                        <w:MessageID>$messageId</w:MessageID>
                        <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
                        <w:Action a:mustUnderstand="true" xmlns:a="http://www.w3.org/2003/05/soap-envelope">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
                      </e:Header>
                      <e:Body>
                        <d:Probe>
                          <d:Types>dn:NetworkVideoTransmitter</d:Types>
                        </d:Probe>
                      </e:Body>
                    </e:Envelope>
                """.trimIndent()

                val sendBytes = probeXml.toByteArray(Charsets.UTF_8)
                val target = InetAddress.getByName(MULTICAST_ADDR)
                socket = DatagramSocket().apply {
                    soTimeout = 600
                    broadcast = true
                }
                val sendPacket = DatagramPacket(sendBytes, sendBytes.size, target, MULTICAST_PORT)
                socket.send(sendPacket)

                val deadline = System.currentTimeMillis() + timeoutMs
                val buffer = ByteArray(8192)
                while (System.currentTimeMillis() < deadline) {
                    val receivePacket = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(receivePacket)
                        val xml = String(receivePacket.data, 0, receivePacket.length, Charsets.UTF_8)
                        val senderIp = receivePacket.address?.hostAddress.orEmpty()
                        parseProbeMatch(xml, senderIp)?.let { device ->
                            found[device.xAddr] = device
                        }
                    } catch (_: SocketTimeoutException) {
                        // continue listening until deadline
                    }
                }
            } catch (_: Exception) {
                // Network may block multicast on cellular or isolated Wi-Fi
            } finally {
                runCatching { socket?.close() }
                runCatching {
                    if (multicastLock?.isHeld == true) multicastLock.release()
                }
            }
            found.values.toList()
        }

    private fun parseProbeMatch(xml: String, fallbackIp: String): DiscoveredOnvifDevice? {
        val xAddrsRaw = extractTag(xml, "XAddrs") ?: return null
        val xAddr = xAddrsRaw.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotBlank() }
            ?: return null
        val uri = runCatching { URI(xAddr) }.getOrNull()
        val host = uri?.host?.takeIf { it.isNotBlank() } ?: fallbackIp
        val port = when {
            uri != null && uri.port > 0 -> uri.port
            uri?.scheme?.equals("https", true) == true -> 443
            else -> 80
        }
        return DiscoveredOnvifDevice(
            host = host,
            port = port,
            xAddr = xAddr,
            endpointRef = extractTag(xml, "Address").orEmpty(),
            types = extractTag(xml, "Types").orEmpty(),
            scopes = extractTag(xml, "Scopes").orEmpty()
        )
    }

    internal fun extractTag(xml: String, localName: String): String? {
        val regex = Regex(
            "<(?:[a-zA-Z0-9_-]+:)?$localName(?:\\s[^>]*)?(?<!/)>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?$localName>",
            RegexOption.IGNORE_CASE
        )
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
    }

    internal fun extractAllTags(xml: String, localName: String): List<String> {
        val regex = Regex(
            "<(?:[a-zA-Z0-9_-]+:)?$localName(?:\\s[^>]*)?(?<!/)>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?$localName>",
            RegexOption.IGNORE_CASE
        )
        return regex.findAll(xml).map { it.groupValues[1].trim() }.toList()
    }

    internal fun extractAttribute(tagAttributes: String, attrName: String): String {
        val regex = Regex(
            "\\b$attrName\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')",
            RegexOption.IGNORE_CASE
        )
        val match = regex.find(tagAttributes) ?: return ""
        return match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
    }
}
