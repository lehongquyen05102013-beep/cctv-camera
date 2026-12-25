package com.example.data

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object CameraUrlBuilder {

    private fun encodeCred(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
    }

    fun buildStreamUrl(
        brand: CameraBrand,
        host: String,
        rtspPort: Int,
        username: String,
        password: String,
        channel: Int,
        isSubStream: Boolean,
    ): String {
        val cleanHost = host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("rtsp://")
            .substringBefore("/")
        val ch = channel.coerceAtLeast(1)
        val auth = when {
            username.isNotBlank() && password.isNotBlank() ->
                "${encodeCred(username)}:${encodeCred(password)}@"
            username.isNotBlank() -> "${encodeCred(username)}@"
            else -> ""
        }
        val template = if (isSubStream) brand.subStreamTemplate else brand.mainStreamTemplate
        return template
            .replace("{auth}", auth)
            .replace("{host}", cleanHost)
            .replace("{rtspPort}", rtspPort.toString())
            .replace("{ch}", ch.toString())
            .replace("{rawUser}", encodeCred(username))
            .replace("{rawPass}", encodeCred(password))
    }

    fun injectCredentialsIfMissing(url: String, username: String, password: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return ""
        if (!trimmed.startsWith("rtsp://", ignoreCase = true) &&
            !trimmed.startsWith("rtsps://", ignoreCase = true)
        ) {
            return trimmed
        }
        val schemeEnd = trimmed.indexOf("://") + 3
        val authority = trimmed.substring(schemeEnd).substringBefore("/")
        if (authority.contains("@") || username.isBlank()) return trimmed
        val auth = if (password.isNotBlank()) {
            "${encodeCred(username)}:${encodeCred(password)}@"
        } else {
            "${encodeCred(username)}@"
        }
        return trimmed.substring(0, schemeEnd) + auth + trimmed.substring(schemeEnd)
    }

    fun isValidStreamUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("rtsp://") ||
            lower.startsWith("rtsps://") ||
            lower.startsWith("http://") ||
            lower.startsWith("https://")
    }

    fun isValidHost(host: String): Boolean {
        val clean = host.trim()
        if (clean.isBlank() || clean.length > 253) return false
        return clean.matches(Regex("^[a-zA-Z0-9._:\\[\\]-]+$"))
    }

    fun guessBrandFromText(text: String): CameraBrand {
        val lower = text.lowercase()
        return when {
            "axis" in lower || "vapix" in lower -> CameraBrand.AXIS
            "hikvision" in lower || "hik-" in lower -> CameraBrand.HIKVISION
            "dahua" in lower -> CameraBrand.DAHUA
            "kbvision" in lower -> CameraBrand.KBVISION
            "panasonic" in lower || "i-pro" in lower || "wv-" in lower -> CameraBrand.PANASONIC
            "honeywell" in lower -> CameraBrand.HONEYWELL
            "uniview" in lower || "unv" in lower -> CameraBrand.UNIVIEW
            "hanwha" in lower || "wisenet" in lower || "samsung" in lower -> CameraBrand.HANWHA
            "reolink" in lower -> CameraBrand.REOLINK
            "tapo" in lower || "tp-link" in lower || "vigi" in lower -> CameraBrand.TAPO
            "imou" in lower || "lechange" in lower -> CameraBrand.IMOU
            "ezviz" in lower -> CameraBrand.EZVIZ
            "bosch" in lower -> CameraBrand.BOSCH
            "foscam" in lower -> CameraBrand.FOSCAM
            "yoosee" in lower || "gwell" in lower -> CameraBrand.YOOSEE
            "xiongmai" in lower || "xmeye" in lower || "icsee" in lower -> CameraBrand.XMEYE
            "v380" in lower -> CameraBrand.V380
            else -> CameraBrand.GENERIC
        }
    }

    fun guessBrandFromPorts(openPorts: Collection<Int>): CameraBrand {
        return when {
            5000 in openPorts -> CameraBrand.YOOSEE
            2020 in openPorts -> CameraBrand.TAPO
            34567 in openPorts || 8899 in openPorts -> CameraBrand.XMEYE
            888 in openPorts -> CameraBrand.FOSCAM
            8000 in openPorts -> CameraBrand.HIKVISION
            37777 in openPorts -> CameraBrand.DAHUA
            else -> CameraBrand.GENERIC
        }
    }
}
