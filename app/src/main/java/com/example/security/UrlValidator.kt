package com.example.security

import java.net.URI
import java.net.URLEncoder

/**
 * Validates camera endpoints (IP, DDNS, RTSP/RTSPS, HTTP/HTTPS) and masks credentials for UI/logs.
 */
object UrlValidator {
    private val HOST_REGEX = Regex("^[a-zA-Z0-9._:\\[\\]-]{1,253}$")
    private val ALLOWED_STREAM_SCHEMES = setOf("rtsp", "rtsps")
    private val ALLOWED_HTTP_SCHEMES = setOf("http", "https")

    fun isValidHost(host: String): Boolean {
        val trimmed = host.trim()
        return trimmed.isNotEmpty() && HOST_REGEX.matches(trimmed)
    }

    fun isValidPort(port: Int): Boolean = port in 1..65535

    fun isValidStreamUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            val uri = URI(trimmed)
            uri.scheme?.lowercase() in ALLOWED_STREAM_SCHEMES && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun isValidHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            val uri = URI(trimmed)
            uri.scheme?.lowercase() in ALLOWED_HTTP_SCHEMES && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    /**
     * Injects encoded credentials into an RTSP URL only at playback/probe time in memory.
     */
    fun buildAuthenticatedRtspUrl(
        rawUrl: String,
        username: String,
        password: String
    ): String {
        val trimmed = rawUrl.trim()
        if (username.isBlank() || trimmed.isBlank()) return trimmed
        return runCatching {
            val uri = URI(trimmed)
            if (!uri.userInfo.isNullOrBlank()) return trimmed
            val scheme = uri.scheme?.lowercase() ?: "rtsp"
            val host = uri.host ?: return trimmed
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val encUser = URLEncoder.encode(username, "UTF-8").replace("+", "%20")
            val encPass = URLEncoder.encode(password, "UTF-8").replace("+", "%20")
            "$scheme://$encUser:$encPass@$host$portPart$path$query"
        }.getOrDefault(trimmed)
    }

    /**
     * Masks embedded credentials so URLs are safe to display or log.
     */
    fun maskCredentials(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.replace(Regex("(rtsp[s]?|http[s]?)://[^/@\\s]+@"), "$1://***:***@")
    }
}
