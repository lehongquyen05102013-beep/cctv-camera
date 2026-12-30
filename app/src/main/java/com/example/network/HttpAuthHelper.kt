package com.example.network

import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

data class HttpResponse(
    val code: Int,
    val body: String,
    val wwwAuthenticate: String? = null,
)

/**
 * Lightweight HTTP helper supporting Basic & Digest (MD5) authentication
 * required by Axis VAPIX, Hikvision ISAPI, Dahua CGI, Foscam CGI, and ONVIF SOAP endpoints.
 * Never logs credentials or Authorization headers.
 */
object HttpAuthHelper {

    private val random = SecureRandom()

    fun execute(
        urlStr: String,
        method: String = "GET",
        body: String? = null,
        contentType: String? = null,
        soapAction: String? = null,
        username: String = "",
        password: String = "",
        connectTimeoutMs: Int = 3500,
        readTimeoutMs: Int = 4500,
    ): HttpResponse {
        // Attempt 1: send without auth (for Digest challenge) or with Basic if credentials exist
        val first = singleCall(
            urlStr = urlStr,
            method = method,
            body = body,
            contentType = contentType,
            soapAction = soapAction,
            authHeader = null,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
        )
        if (first.code != 401 || username.isBlank()) {
            return first
        }

        val challenge = first.wwwAuthenticate ?: return first
        val authHeader = when {
            challenge.startsWith("Digest", ignoreCase = true) -> {
                val uriPath = try {
                    val u = URL(urlStr)
                    if (u.query.isNullOrEmpty()) u.path.ifEmpty { "/" } else "${u.path}?${u.query}"
                } catch (_: Exception) {
                    "/"
                }
                buildDigestHeader(challenge, method, uriPath, username, password)
            }

            challenge.startsWith("Basic", ignoreCase = true) -> {
                val token = Base64.encodeToString(
                    "$username:$password".toByteArray(StandardCharsets.UTF_8),
                    Base64.NO_WRAP,
                )
                "Basic $token"
            }

            else -> {
                val token = Base64.encodeToString(
                    "$username:$password".toByteArray(StandardCharsets.UTF_8),
                    Base64.NO_WRAP,
                )
                "Basic $token"
            }
        } ?: return first

        return singleCall(
            urlStr = urlStr,
            method = method,
            body = body,
            contentType = contentType,
            soapAction = soapAction,
            authHeader = authHeader,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
        )
    }

    private fun singleCall(
        urlStr: String,
        method: String,
        body: String?,
        contentType: String?,
        soapAction: String?,
        authHeader: String?,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): HttpResponse {
        val url = URL(urlStr)
        val conn = (LocalNetworkHelper.openConnectionForUrl(url) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            useCaches = false
            instanceFollowRedirects = true
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (soapAction != null) setRequestProperty("SOAPAction", soapAction)
            if (authHeader != null) setRequestProperty("Authorization", authHeader)
            if (body != null) {
                doOutput = true
            }
        }

        return try {
            if (body != null) {
                conn.outputStream.use { out ->
                    out.write(body.toByteArray(StandardCharsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.use { input ->
                BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
            }.orEmpty()
            HttpResponse(
                code = code,
                body = text,
                wwwAuthenticate = conn.getHeaderField("WWW-Authenticate"),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun buildDigestHeader(
        challenge: String,
        method: String,
        uri: String,
        username: String,
        password: String,
    ): String? {
        val params = parseDigestParams(challenge)
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        val qopRaw = params["qop"]
        val opaque = params["opaque"]

        val ha1 = md5Hex("$username:$realm:$password")
        val ha2 = md5Hex("$method:$uri")

        val useQop = qopRaw?.split(",")?.map { it.trim() }?.firstOrNull { it == "auth" }
        val responseHash: String
        val extras = StringBuilder()
        if (useQop != null) {
            val nc = "00000001"
            val cnonceBytes = ByteArray(8)
            random.nextBytes(cnonceBytes)
            val cnonce = cnonceBytes.joinToString("") { "%02x".format(it) }
            responseHash = md5Hex("$ha1:$nonce:$nc:$cnonce:$useQop:$ha2")
            extras.append(", qop=$useQop, nc=$nc, cnonce=\"$cnonce\"")
        } else {
            responseHash = md5Hex("$ha1:$nonce:$ha2")
        }
        if (opaque != null) {
            extras.append(", opaque=\"$opaque\"")
        }
        return "Digest username=\"$username\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$responseHash\"$extras"
    }

    private fun parseDigestParams(header: String): Map<String, String> {
        val content = header.substringAfter(" ", "")
        val map = mutableMapOf<String, String>()
        val regex = Regex("""(\w+)\s*=\s*(?:"([^"]*)"|([^,\s]+))""")
        regex.findAll(content).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            map[key] = value
        }
        return map
    }

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun escapeXml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
