package com.example.ptz

import com.example.security.TlsSecurityConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

data class AxisPtzLimits(
    val minPan: Float? = null,
    val maxPan: Float? = null,
    val minTilt: Float? = null,
    val maxTilt: Float? = null,
    val minZoom: Float? = null,
    val maxZoom: Float? = null,
    val minSpeed: Int? = null,
    val maxSpeed: Int? = null
) {
    fun summary(): String = buildString {
        if (minPan != null && maxPan != null) append("Pan ${minPan.toInt()}°..${maxPan.toInt()}°")
        if (minTilt != null && maxTilt != null) {
            if (isNotEmpty()) append(" • ")
            append("Tilt ${minTilt.toInt()}°..${maxTilt.toInt()}°")
        }
        if (minZoom != null && maxZoom != null) {
            if (isNotEmpty()) append(" • ")
            append("Zoom ${minZoom.toInt()}..${maxZoom.toInt()}")
        }
    }.ifBlank { "Không đọc được giới hạn PTZ" }
}

data class VapixCompatibilityReport(
    val reachable: Boolean = false,
    val modelName: String = "",
    val isAxisP5635E: Boolean = false,
    val supportsPtz: Boolean = false,
    val supportsContinuousPtz: Boolean = false,
    val supportsHardwareAutotracking: Boolean = false,
    val limits: AxisPtzLimits? = null,
    val position: PtzStatusReport? = null,
    val summary: String = ""
)

/**
 * Real Axis VAPIX HTTP/HTTPS PTZ & Autotracking CGI client (verified against Axis P5635-E VAPIX spec).
 * Supports RFC 2617 HTTP Digest Auth (with Basic fallback), continuous/relative move,
 * emergency move=stop, limits/position queries, home, presets, focus, and hardware autotracking checks.
 */
object VapixPtzClient {
    private val digestNonceCounts = ConcurrentHashMap<String, Int>()
    private val authCache = ConcurrentHashMap<String, String>() // hostKey -> "DIGEST" | "BASIC"

    fun buildBaseUrl(host: String, port: Int, useTls: Boolean, overrideBaseUrl: String = ""): String {
        val cleanOverride = overrideBaseUrl.trim().trimEnd('/')
        if (cleanOverride.startsWith("http://", ignoreCase = true) ||
            cleanOverride.startsWith("https://", ignoreCase = true)
        ) {
            return cleanOverride
        }
        val scheme = if (useTls) "https" else "http"
        val effectivePort = when {
            port in 1..65535 -> port
            useTls -> 443
            else -> 80
        }
        val defaultPort = if (useTls) 443 else 80
        return if (effectivePort == defaultPort) "$scheme://${host.trim()}"
        else "$scheme://${host.trim()}:$effectivePort"
    }

    suspend fun probeVapix(
        baseUrl: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val infoRes = executeVapixGet(
            url = "${baseUrl.trimEnd('/')}/axis-cgi/param.cgi?action=list&group=Brand.ProdShortName,Brand.ProdNbr,Properties.PTZ.PTZ,PTZ.Support.S1.ContinuousPTZ",
            username = username,
            password = password,
            certPinSha256 = certPinSha256
        )
        if (infoRes.isSuccess) {
            return@withContext infoRes.map { body ->
                val shortName = extractParam(body, "Brand.ProdShortName")
                val prodNbr = extractParam(body, "Brand.ProdNbr")
                val model = shortName.ifBlank { prodNbr.ifBlank { "Axis VAPIX" } }
                val ptz = extractParam(body, "Properties.PTZ.PTZ")
                val cont = extractParam(body, "PTZ.Support.S1.ContinuousPTZ")
                buildString {
                    append(model)
                    if (ptz.isNotBlank()) append(" (PTZ=$ptz")
                    if (cont.isNotBlank()) append(", Cont=$cont")
                    if (ptz.isNotBlank() || cont.isNotBlank()) append(")")
                    if (model.contains("P5635", ignoreCase = true) || prodNbr.contains("P5635", ignoreCase = true)) {
                        append(" • Tương thích Axis P5635-E")
                    }
                }
            }
        }
        // Fallback probe via ptz.cgi position query (works on older or cloned VAPIX cameras)
        executeVapixGet(
            url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?query=position",
            username = username,
            password = password,
            certPinSha256 = certPinSha256
        ).map { "VAPIX PTZ OK" }
    }

    /**
     * Full compatibility diagnostic tailored for Axis P5635-E and other VAPIX PTZ domes.
     */
    suspend fun checkCompatibility(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): VapixCompatibilityReport = withContext(Dispatchers.IO) {
        val clean = baseUrl.trimEnd('/')
        val paramRes = executeVapixGet(
            url = "$clean/axis-cgi/param.cgi?action=list&group=Brand.ProdShortName,Brand.ProdNbr,Properties.PTZ.PTZ,PTZ.Support.S$channel.ContinuousPTZ",
            username = username,
            password = password,
            certPinSha256 = certPinSha256
        )
        val body = paramRes.getOrDefault("")
        val model = extractParam(body, "Brand.ProdShortName")
            .ifBlank { extractParam(body, "Brand.ProdNbr") }
        val isP5635 = model.contains("P5635", ignoreCase = true) || body.contains("P5635", ignoreCase = true)
        val supportsPtzParam = extractParam(body, "Properties.PTZ.PTZ").equals("yes", ignoreCase = true)
        val supportsContParam = extractParam(body, "PTZ.Support.S$channel.ContinuousPTZ").equals("yes", ignoreCase = true)

        val posRes = getStatus(clean, channel, username, password, certPinSha256)
        val limRes = queryLimits(clean, channel, username, password, certPinSha256)
        val hwAtRes = executeVapixGet(
            url = "$clean/axis-cgi/ptz-autotracking/operator.cgi?action=getAutotrackingTarget",
            username = username,
            password = password,
            certPinSha256 = certPinSha256
        )

        val reachable = paramRes.isSuccess || posRes.isSuccess || limRes.isSuccess
        val supportsPtz = supportsPtzParam || posRes.isSuccess || limRes.isSuccess
        val hwAtOk = hwAtRes.isSuccess && !hwAtRes.getOrDefault("").contains("Error", ignoreCase = true)

        val summary = if (!reachable) {
            paramRes.exceptionOrNull()?.message
                ?: posRes.exceptionOrNull()?.message
                ?: "Không kết nối được VAPIX tại $clean"
        } else {
            buildString {
                append(if (model.isNotBlank()) model else "VAPIX Camera")
                if (isP5635) append(" [ĐÃ NHẬN DIỆN P5635-E]")
                append(if (supportsPtz) " • PTZ: CÓ" else " • PTZ: KHÔNG")
                if (supportsContParam || isP5635) append(" • Xoay liên tục: CÓ")
                if (hwAtOk) append(" • AutoTracking phần cứng: CÓ")
                limRes.getOrNull()?.let { append("\n${it.summary()}") }
            }
        }

        VapixCompatibilityReport(
            reachable = reachable,
            modelName = model.ifBlank { if (reachable) "VAPIX" else "" },
            isAxisP5635E = isP5635,
            supportsPtz = supportsPtz,
            supportsContinuousPtz = supportsContParam || (isP5635 && supportsPtz),
            supportsHardwareAutotracking = hwAtOk,
            limits = limRes.getOrNull(),
            position = posRes.getOrNull(),
            summary = summary
        )
    }

    suspend fun queryLimits(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<AxisPtzLimits> = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&query=limits"
        executeVapixGet(url, username, password, certPinSha256).map { body ->
            AxisPtzLimits(
                minPan = extractParam(body, "MinPan").toFloatOrNull(),
                maxPan = extractParam(body, "MaxPan").toFloatOrNull(),
                minTilt = extractParam(body, "MinTilt").toFloatOrNull(),
                maxTilt = extractParam(body, "MaxTilt").toFloatOrNull(),
                minZoom = extractParam(body, "MinZoom").toFloatOrNull(),
                maxZoom = extractParam(body, "MaxZoom").toFloatOrNull(),
                minSpeed = extractParam(body, "MinSpeed").toIntOrNull(),
                maxSpeed = extractParam(body, "MaxSpeed").toIntOrNull()
            )
        }
    }

    suspend fun relativeMove(
        baseUrl: String,
        channel: Int = 1,
        rpan: Float = 0f,
        rtilt: Float = 0f,
        rzoom: Int = 0,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val params = mutableListOf("camera=${channel.coerceAtLeast(1)}")
        if (abs(rpan) > 0.05f) params += "rpan=${String.format(Locale.US, "%.1f", rpan)}"
        if (abs(rtilt) > 0.05f) params += "rtilt=${String.format(Locale.US, "%.1f", rtilt)}"
        if (rzoom != 0) params += "rzoom=$rzoom"
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?${params.joinToString("&")}"
        executeVapixGet(url, username, password, certPinSha256).map { }
    }

    suspend fun continuousMove(
        baseUrl: String,
        channel: Int = 1,
        pan: Float,
        tilt: Float,
        zoom: Float,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val p = (pan.coerceIn(-1f, 1f) * 100f).roundToInt()
        val t = (tilt.coerceIn(-1f, 1f) * 100f).roundToInt()
        val z = (zoom.coerceIn(-1f, 1f) * 100f).roundToInt()
        val params = mutableListOf("camera=${channel.coerceAtLeast(1)}")
        if (abs(pan) > 0.001f || abs(tilt) > 0.001f) {
            params += "continuouspantiltmove=$p,$t"
        }
        if (abs(zoom) > 0.001f) {
            params += "continuouszoommove=$z"
        }
        if (params.size == 1) {
            params += "continuouspantiltmove=0,0"
        }
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?${params.joinToString("&")}"
        executeVapixGet(url, username, password, certPinSha256).map { }
    }

    suspend fun stop(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val ch = channel.coerceAtLeast(1)
        val clean = baseUrl.trimEnd('/')
        // Send both move=stop (Axis P5635-E standard) and zero continuous velocity
        val r1 = executeVapixGet(
            "$clean/axis-cgi/com/ptz.cgi?camera=$ch&move=stop&continuouspantiltmove=0,0&continuouszoommove=0",
            username, password, certPinSha256
        )
        if (r1.isSuccess) return@withContext r1.map { }
        executeVapixGet(
            "$clean/axis-cgi/com/ptz.cgi?camera=$ch&continuouspantiltmove=0,0&continuouszoommove=0",
            username, password, certPinSha256
        ).map { }
    }

    suspend fun emergencyStop(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = baseUrl.trimEnd('/')
        val stopRes = stop(clean, channel, username, password, certPinSha256)
        // Best-effort stop of camera-side hardware autotracking as well
        runCatching {
            setHardwareAutotracking(clean, false, username, password, certPinSha256)
        }
        stopRes
    }

    suspend fun moveFocus(
        baseUrl: String,
        channel: Int = 1,
        speed: Float,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val s = (speed.coerceIn(-1f, 1f) * 100f).roundToInt()
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&continuousfocusmove=$s"
        executeVapixGet(url, username, password, certPinSha256).map { }
    }

    suspend fun stopFocus(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = moveFocus(baseUrl, channel, 0f, username, password, certPinSha256)

    suspend fun gotoHome(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&move=home"
        executeVapixGet(url, username, password, certPinSha256).map { }
    }

    suspend fun setHome(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = setPreset(baseUrl, channel, "Home", username, password, certPinSha256).map { }

    suspend fun setPreset(
        baseUrl: String,
        channel: Int = 1,
        presetName: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(presetName, "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&setserverpresetname=$encoded"
        executeVapixGet(url, username, password, certPinSha256).map { presetName }
    }

    suspend fun gotoPreset(
        baseUrl: String,
        channel: Int = 1,
        presetNameOrToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(presetNameOrToken, "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&gotoserverpresetname=$encoded"
        executeVapixGet(url, username, password, certPinSha256).map { }
    }

    suspend fun removePreset(
        baseUrl: String,
        channel: Int = 1,
        presetNameOrToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(presetNameOrToken, "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&removeserverpresetname=$encoded"
        executeVapixGet(url, username, password, certPinSha256).map { }
    }

    suspend fun getStatus(
        baseUrl: String,
        channel: Int = 1,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<PtzStatusReport> = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}/axis-cgi/com/ptz.cgi?camera=${channel.coerceAtLeast(1)}&query=position"
        executeVapixGet(url, username, password, certPinSha256).map { body ->
            val pan = extractParam(body, "pan").toFloatOrNull()
            val tilt = extractParam(body, "tilt").toFloatOrNull()
            val zoom = extractParam(body, "zoom").toFloatOrNull()
            PtzStatusReport(pan = pan, tilt = tilt, zoom = zoom, moveStatus = "VAPIX Sẵn sàng")
        }
    }

    /**
     * Toggles built-in camera hardware Autotracking via VAPIX (when supported by the Axis firmware).
     * Tries the standard param.cgi parameter paths, then /axis-cgi/autotracking.cgi fallback.
     */
    suspend fun setHardwareAutotracking(
        baseUrl: String,
        enabled: Boolean,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val flag = if (enabled) "yes" else "no"
        val action = if (enabled) "start" else "stop"
        val clean = baseUrl.trimEnd('/')
        val candidates = listOf(
            "$clean/axis-cgi/ptz-autotracking/operator.cgi?action=setAutotrackingTarget&id=${if (enabled) "0" else "-1"}",
            "$clean/axis-cgi/param.cgi?action=update&PTZ.AutoTracking.AutoTracking=$flag",
            "$clean/axis-cgi/param.cgi?action=update&Autotracking.Autotracking=$flag",
            "$clean/axis-cgi/autotracking.cgi?action=$action"
        )
        var lastError: Throwable? = null
        for (url in candidates) {
            val res = executeVapixGet(url, username, password, certPinSha256)
            if (res.isSuccess) {
                val body = res.getOrDefault("").trim()
                val isErrorBody = body.contains("Error", ignoreCase = true) &&
                    !body.equals("OK", ignoreCase = true)
                if (!isErrorBody) {
                    return@withContext Result.success(
                        if (enabled) "Đã bật Autotracking phần cứng qua VAPIX"
                        else "Đã tắt Autotracking phần cứng qua VAPIX"
                    )
                }
                lastError = IllegalStateException("VAPIX từ chối: ${body.take(100)}")
            } else {
                lastError = res.exceptionOrNull()
            }
        }
        Result.failure(lastError ?: IllegalStateException("Camera không hỗ trợ Autotracking phần cứng qua VAPIX."))
    }

    private fun executeVapixGet(
        url: String,
        username: String,
        password: String,
        certPinSha256: String?
    ): Result<String> = runCatching {
        val host = com.example.network.LocalNetworkHelper.extractHost(url).orEmpty()
        if (com.example.network.LocalNetworkHelper.isLocalHost(host) && !com.example.network.LocalNetworkHelper.hasPermission()) {
            throw SecurityException(com.example.network.LocalNetworkHelper.friendlyErrorMessage(error = null, host = host))
        }
        val client = TlsSecurityConfig.buildPinnedOrStandardClient(certPinSha256, 6_000L, targetUrl = url)
        val uri = URI(url)
        val hostKey = "${uri.scheme}:${uri.host}:${uri.port}"

        // Try cached Basic auth header immediately when credentials exist and server previously chose Basic
        val initialBuilder = Request.Builder().url(url).get()
        if (username.isNotBlank() && authCache[hostKey] == "BASIC") {
            initialBuilder.header("Authorization", Credentials.basic(username, password))
        }

        client.newCall(initialBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful) return@runCatching body

            if (resp.code == 401 && username.isNotBlank()) {
                val challenges = resp.headers("WWW-Authenticate")
                val digestHeader = challenges.firstOrNull { it.startsWith("Digest ", ignoreCase = true) }
                if (digestHeader != null) {
                    val digestParams = parseDigestParams(digestHeader)
                    if (digestParams["stale"].equals("true", ignoreCase = true)) {
                        digestNonceCounts.remove(hostKey)
                    }
                    val authValue = buildDigestHeader(
                        challenge = digestHeader,
                        method = "GET",
                        uriPath = uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: ""),
                        username = username,
                        password = password,
                        hostKey = hostKey
                    )
                    if (authValue != null) {
                        val retryReq = Request.Builder()
                            .url(url)
                            .get()
                            .header("Authorization", authValue)
                            .build()
                        client.newCall(retryReq).execute().use { retryResp ->
                            val retryBody = retryResp.body?.string().orEmpty()
                            if (retryResp.isSuccessful) {
                                authCache[hostKey] = "DIGEST"
                                return@runCatching retryBody
                            }
                            if (retryResp.code == 401) {
                                digestNonceCounts.remove(hostKey)
                                authCache.remove(hostKey)
                            }
                            throw IllegalStateException("VAPIX HTTP ${retryResp.code}: ${retryBody.take(100).ifBlank { "Sai tài khoản/mật khẩu" }}")
                        }
                    }
                }
                // Fallback to Basic Auth if camera accepts it
                val basicReq = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", Credentials.basic(username, password))
                    .build()
                client.newCall(basicReq).execute().use { retryResp ->
                    val retryBody = retryResp.body?.string().orEmpty()
                    if (retryResp.isSuccessful) {
                        authCache[hostKey] = "BASIC"
                        return@runCatching retryBody
                    }
                    throw IllegalStateException("VAPIX HTTP ${retryResp.code}: ${retryBody.take(100).ifBlank { "Từ chối xác thực" }}")
                }
            }
            throw IllegalStateException("VAPIX HTTP ${resp.code}: ${body.take(120).ifBlank { resp.message }}")
        }
    }

    private fun buildDigestHeader(
        challenge: String,
        method: String,
        uriPath: String,
        username: String,
        password: String,
        hostKey: String
    ): String? {
        val params = parseDigestParams(challenge)
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        val opaque = params["opaque"]
        val qopRaw = params["qop"].orEmpty()
        val algorithm = params["algorithm"] ?: "MD5"

        val cnonceBytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val cnonce = cnonceBytes.joinToString("") { "%02x".format(it) }
        val ncInt = (digestNonceCounts[hostKey] ?: 0) + 1
        digestNonceCounts[hostKey] = ncInt
        val nc = String.format(Locale.US, "%08x", ncInt)

        val useAuthQop = qopRaw.split(",").map { it.trim() }.any { it.equals("auth", ignoreCase = true) }
        val hashAlg = if (algorithm.startsWith("SHA-256", ignoreCase = true)) "SHA-256" else "MD5"
        val isSess = algorithm.endsWith("-sess", ignoreCase = true)

        val ha1Base = hashHex("$username:$realm:$password", hashAlg)
        val ha1 = if (isSess) {
            hashHex("$ha1Base:$nonce:$cnonce", hashAlg)
        } else {
            ha1Base
        }
        val ha2 = hashHex("$method:$uriPath", hashAlg)
        val response = if (useAuthQop) {
            hashHex("$ha1:$nonce:$nc:$cnonce:auth:$ha2", hashAlg)
        } else {
            hashHex("$ha1:$nonce:$ha2", hashAlg)
        }

        return buildString {
            append("Digest username=\"$username\", ")
            append("realm=\"$realm\", ")
            append("nonce=\"$nonce\", ")
            append("uri=\"$uriPath\", ")
            append("algorithm=$algorithm, ")
            if (useAuthQop) {
                append("qop=auth, nc=$nc, cnonce=\"$cnonce\", ")
            }
            if (!opaque.isNullOrBlank()) {
                append("opaque=\"$opaque\", ")
            }
            append("response=\"$response\"")
        }
    }

    private fun parseDigestParams(header: String): Map<String, String> {
        val stripped = header.replaceFirst(Regex("^[Dd]igest\\s+"), "")
        val result = mutableMapOf<String, String>()
        val regex = Regex("([a-zA-Z0-9_-]+)=(?:\"([^\"]*)\"|([^,\\s]+))")
        regex.findAll(stripped).forEach { m ->
            val key = m.groupValues[1].lowercase(Locale.US)
            val value = m.groupValues[2].ifEmpty { m.groupValues[3] }
            result[key] = value
        }
        return result
    }

    private fun hashHex(input: String, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun extractParam(body: String, key: String): String {
        val prefix = Regex("^\\s*${Regex.escape(key)}\\s*=\\s*(.*)$", RegexOption.IGNORE_CASE)
        return body.lineSequence()
            .mapNotNull { line -> prefix.find(line)?.groupValues?.getOrNull(1)?.trim() }
            .firstOrNull()
            .orEmpty()
    }
}
