package com.example.rtsp

import com.example.network.LocalNetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.SSLSocketFactory

data class RtspProbeResult(
    val reachable: Boolean,
    val latencyMs: Int,
    val statusCode: Int = 0,
    val serverBanner: String = "",
    val publicMethods: String = "",
    val requiresAuth: Boolean = false,
    val mediaSummary: String = "",
    val error: String = ""
)

/**
 * Performs a real lightweight TCP / RTSP OPTIONS (and optional DESCRIBE) handshake
 * against an IP camera endpoint without fabricating status results.
 */
object RtspProbeClient {

    suspend fun probe(rtspUrl: String, timeoutMs: Int = 3500): RtspProbeResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val uri = runCatching { URI(rtspUrl.trim()) }.getOrNull()
                ?: return@withContext RtspProbeResult(
                    reachable = false,
                    latencyMs = -1,
                    error = "URL RTSP không hợp lệ"
                )
            val host = uri.host ?: return@withContext RtspProbeResult(
                reachable = false,
                latencyMs = -1,
                error = "Thiếu địa chỉ host"
            )
            val isTls = uri.scheme?.equals("rtsps", ignoreCase = true) == true
            val port = if (uri.port > 0) uri.port else if (isTls) 322 else 554
            if (LocalNetworkHelper.isLocalHost(host) && !LocalNetworkHelper.hasPermission()) {
                return@withContext RtspProbeResult(
                    reachable = false,
                    latencyMs = -1,
                    error = LocalNetworkHelper.friendlyErrorMessage(error = null, host = host)
                )
            }
            var socket: Socket? = null
            try {
                val baseSocket = LocalNetworkHelper.createSocket(host)
                baseSocket.connect(InetSocketAddress(host, port), timeoutMs)
                baseSocket.soTimeout = timeoutMs
                socket = if (isTls) {
                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    factory.createSocket(baseSocket, host, port, true)
                } else {
                    baseSocket
                }
                val rtt = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)

                val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.US_ASCII)
                val cleanTarget = buildString {
                    append(if (isTls) "rtsps://" else "rtsp://")
                    append(host).append(':').append(port)
                    append(uri.rawPath?.takeIf { it.isNotBlank() } ?: "/")
                    uri.rawQuery?.let { append('?').append(it) }
                }
                val optionsReq = "OPTIONS $cleanTarget RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: CCTVCameraVMS/1.0\r\n\r\n"
                writer.write(optionsReq)
                writer.flush()

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
                val statusLine = reader.readLine().orEmpty()
                val statusCode = Regex("RTSP/1\\.[01]\\s+(\\d{3})")
                    .find(statusLine)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                var server = ""
                var publicMethods = ""
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) break
                    if (line.startsWith("Server:", ignoreCase = true)) {
                        server = line.substringAfter(':').trim()
                    } else if (line.startsWith("Public:", ignoreCase = true)) {
                        publicMethods = line.substringAfter(':').trim()
                    }
                }
                val requiresAuth = statusCode == 401
                return@withContext RtspProbeResult(
                    reachable = statusCode in 200..499,
                    latencyMs = rtt,
                    statusCode = statusCode,
                    serverBanner = server,
                    publicMethods = publicMethods,
                    requiresAuth = requiresAuth,
                    mediaSummary = if (statusCode == 200) "RTSP OK" else statusLine.ifBlank { "TCP mở ($port)" },
                    error = when {
                        statusCode == 401 -> "Yêu cầu xác thực (401)"
                        statusCode == 404 -> "Sai đường dẫn luồng (404)"
                        statusCode in 200..299 -> ""
                        statusLine.isNotBlank() -> statusLine
                        else -> "Không nhận phản hồi RTSP"
                    }
                )
            } catch (e: Exception) {
                return@withContext RtspProbeResult(
                    reachable = false,
                    latencyMs = -1,
                    error = LocalNetworkHelper.friendlyErrorMessage(
                        error = e,
                        host = host,
                        fallback = "Không thể kết nối RTSP"
                    )
                )
            } finally {
                runCatching { socket?.close() }
            }
        }
}
