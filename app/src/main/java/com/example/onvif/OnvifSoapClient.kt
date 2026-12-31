package com.example.onvif

import android.util.Base64
import com.example.security.TlsSecurityConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

data class OnvifDeviceInfo(
    val manufacturer: String,
    val model: String,
    val firmware: String,
    val serialNumber: String,
    val hardwareId: String
)

data class OnvifMediaProfile(
    val token: String,
    val name: String,
    val resolution: String,
    val hasPtz: Boolean,
    val videoSourceToken: String = ""
)

data class OnvifCapabilities(
    val mediaServiceUrl: String,
    val ptzServiceUrl: String,
    val imagingServiceUrl: String,
    val supportsPrivacyMask: Boolean
)

data class OnvifInspectionResult(
    val deviceInfo: OnvifDeviceInfo? = null,
    val capabilities: OnvifCapabilities? = null,
    val profiles: List<OnvifMediaProfile> = emptyList(),
    val mainStreamUri: String = "",
    val subStreamUri: String = "",
    val ptzProfileToken: String = "",
    val videoSourceToken: String = "",
    val diagnosticSummary: String = "",
    val error: String = ""
)

private enum class SoapVersion(val label: String) {
    SOAP_1_2("SOAP 1.2"),
    SOAP_1_1("SOAP 1.1")
}

private enum class WsAuthMode(val label: String) {
    DIGEST("PasswordDigest"),
    TEXT("PasswordText")
}

private data class SoapNegotiatedProfile(
    val version: SoapVersion,
    val authMode: WsAuthMode,
    val mustUnderstand: Boolean
)

/**
 * Real ONVIF SOAP client with:
 * - Automatic camera clock sync (`GetSystemDateAndTime`) before PasswordDigest auth
 * - Automatic SOAP 1.2 / 1.1, PasswordDigest / PasswordText, and mustUnderstand fallback
 * - `GetCapabilities` + `GetServices` + Media2 (`ver20/media/wsdl`) fallback
 * - NAT / DDNS / port-forward `XAddr` rewriting to stay on the reachable endpoint
 * - VideoSourceToken and PTZ-capable profile extraction
 */
object OnvifSoapClient {
    private val SOAP_1_2_BASE = "application/soap+xml; charset=utf-8"
    private val SOAP_1_1_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()

    private const val ACTION_GET_DATE_TIME =
        "http://www.onvif.org/ver10/device/wsdl/GetSystemDateAndTime"
    private const val ACTION_GET_DEVICE_INFO =
        "http://www.onvif.org/ver10/device/wsdl/GetDeviceInformation"
    private const val ACTION_GET_CAPABILITIES =
        "http://www.onvif.org/ver10/device/wsdl/GetCapabilities"
    private const val ACTION_GET_SERVICES =
        "http://www.onvif.org/ver10/device/wsdl/GetServices"
    private const val ACTION_MEDIA1_PROFILES =
        "http://www.onvif.org/ver10/media/wsdl/GetProfiles"
    private const val ACTION_MEDIA1_STREAM_URI =
        "http://www.onvif.org/ver10/media/wsdl/GetStreamUri"
    private const val ACTION_MEDIA2_PROFILES =
        "http://www.onvif.org/ver20/media/wsdl/GetProfiles"
    private const val ACTION_MEDIA2_STREAM_URI =
        "http://www.onvif.org/ver20/media/wsdl/GetStreamUri"

    private val FALLBACK_PROFILES = listOf(
        SoapNegotiatedProfile(SoapVersion.SOAP_1_2, WsAuthMode.DIGEST, mustUnderstand = true),
        SoapNegotiatedProfile(SoapVersion.SOAP_1_2, WsAuthMode.DIGEST, mustUnderstand = false),
        SoapNegotiatedProfile(SoapVersion.SOAP_1_1, WsAuthMode.DIGEST, mustUnderstand = false),
        SoapNegotiatedProfile(SoapVersion.SOAP_1_2, WsAuthMode.TEXT, mustUnderstand = false),
        SoapNegotiatedProfile(SoapVersion.SOAP_1_1, WsAuthMode.TEXT, mustUnderstand = false)
    )

    private val clockOffsetsMs = ConcurrentHashMap<String, Long>()
    private val negotiatedProfiles = ConcurrentHashMap<String, SoapNegotiatedProfile>()

    suspend fun inspectCamera(
        serviceUrl: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): OnvifInspectionResult = withContext(Dispatchers.IO) {
        val cleanServiceUrl = serviceUrl.trim()
        val hostKey = endpointKey(cleanServiceUrl)

        // 1. Sync camera UTC clock offset (unauthenticated) to fix PasswordDigest rejections.
        val clockOffsetMs = syncClockOffsetMs(cleanServiceUrl, certPinSha256)
        if (clockOffsetMs != null) {
            clockOffsetsMs[hostKey] = clockOffsetMs
        }

        // 2. Query device info (if camera blocks GetDeviceInformation without auth or rejects it, keep going after capturing error).
        val infoResp = callSoap(
            url = cleanServiceUrl,
            username = username,
            password = password,
            bodyXml = """<tds:GetDeviceInformation xmlns:tds="http://www.onvif.org/ver10/device/wsdl"/>""",
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GET_DEVICE_INFO
        )
        val infoXml = infoResp.getOrDefault("")
        val deviceInfo = if (infoResp.isSuccess) {
            OnvifDeviceInfo(
                manufacturer = extract(infoXml, "Manufacturer"),
                model = extract(infoXml, "Model"),
                firmware = extract(infoXml, "FirmwareVersion"),
                serialNumber = extract(infoXml, "SerialNumber"),
                hardwareId = extract(infoXml, "HardwareId")
            )
        } else {
            null
        }

        // 3. Query GetCapabilities AND GetServices fallback so Profile S/T cameras always yield PTZ & Imaging endpoints.
        val capsResp = callSoap(
            url = cleanServiceUrl,
            username = username,
            password = password,
            bodyXml = """
                <tds:GetCapabilities xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
                  <tds:Category>All</tds:Category>
                </tds:GetCapabilities>
            """.trimIndent(),
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GET_CAPABILITIES
        )
        val capsXml = capsResp.getOrDefault("")

        if (infoResp.isFailure && capsResp.isFailure) {
            val errMsg = infoResp.exceptionOrNull()?.message
                ?: capsResp.exceptionOrNull()?.message
                ?: "Không kết nối được dịch vụ ONVIF"
            return@withContext OnvifInspectionResult(error = errMsg)
        }

        var mediaUrl = extractInsideSection(capsXml, "Media", "XAddr")
        var media2Url = ""
        var ptzUrl = extractInsideSection(capsXml, "PTZ", "XAddr")
        var imagingUrl = extractInsideSection(capsXml, "Imaging", "XAddr")
        var privacySupported = capsXml.contains("PrivacyMask", ignoreCase = true) ||
            capsXml.contains("Mask", ignoreCase = true)

        val servicesResp = callSoap(
            url = cleanServiceUrl,
            username = username,
            password = password,
            bodyXml = """
                <tds:GetServices xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
                  <tds:IncludeCapability>false</tds:IncludeCapability>
                </tds:GetServices>
            """.trimIndent(),
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GET_SERVICES
        )
        val servicesXml = servicesResp.getOrDefault("")
        if (servicesXml.isNotBlank()) {
            OnvifDiscoveryClient.extractAllTags(servicesXml, "Service").forEach { svcBlock ->
                val ns = extract(svcBlock, "Namespace").lowercase(Locale.US)
                val xAddr = extract(svcBlock, "XAddr")
                if (xAddr.isBlank()) return@forEach
                when {
                    ns.contains("ver10/media/wsdl") && mediaUrl.isBlank() -> mediaUrl = xAddr
                    ns.contains("ver20/media/wsdl") && media2Url.isBlank() -> media2Url = xAddr
                    ns.contains("ver20/ptz/wsdl") && ptzUrl.isBlank() -> ptzUrl = xAddr
                    ns.contains("ver20/imaging/wsdl") && imagingUrl.isBlank() -> imagingUrl = xAddr
                }
            }
        }

        // Rewrite internal LAN / port-mismatched XAddrs to the reachable service endpoint (DDNS/NAT safe).
        val resolvedMediaUrl = rewriteToReachableEndpoint(mediaUrl.ifBlank { cleanServiceUrl }, cleanServiceUrl)
        val resolvedMedia2Url = if (media2Url.isNotBlank()) rewriteToReachableEndpoint(media2Url, cleanServiceUrl) else ""
        val resolvedPtzUrl = if (ptzUrl.isNotBlank()) rewriteToReachableEndpoint(ptzUrl, cleanServiceUrl) else ""
        val resolvedImagingUrl = if (imagingUrl.isNotBlank()) rewriteToReachableEndpoint(imagingUrl, cleanServiceUrl) else ""

        // 4. Query Media1 profiles first; fallback to Media2 (Profile T / H.265 cameras).
        var usedMedia2 = false
        val profiles1Xml = callSoap(
            url = resolvedMediaUrl,
            username = username,
            password = password,
            bodyXml = """<trt:GetProfiles xmlns:trt="http://www.onvif.org/ver10/media/wsdl"/>""",
            certPinSha256 = certPinSha256,
            soapAction = ACTION_MEDIA1_PROFILES
        ).getOrDefault("")

        var profiles = parseProfiles(profiles1Xml)
        if (profiles.isEmpty() && resolvedMedia2Url.isNotBlank()) {
            val profiles2Xml = callSoap(
                url = resolvedMedia2Url,
                username = username,
                password = password,
                bodyXml = """
                    <tr2:GetProfiles xmlns:tr2="http://www.onvif.org/ver20/media/wsdl">
                      <tr2:Type>All</tr2:Type>
                    </tr2:GetProfiles>
                """.trimIndent(),
                certPinSha256 = certPinSha256,
                soapAction = ACTION_MEDIA2_PROFILES
            ).getOrDefault("")
            val parsed2 = parseProfiles(profiles2Xml)
            if (parsed2.isNotEmpty()) {
                profiles = parsed2
                usedMedia2 = true
            }
        }

        val activeMediaUrl = if (usedMedia2 && resolvedMedia2Url.isNotBlank()) resolvedMedia2Url else resolvedMediaUrl
        val ptzProfile = profiles.firstOrNull { it.hasPtz } ?: profiles.firstOrNull()
        val ptzProfileToken = ptzProfile?.token.orEmpty()
        val mainToken = ptzProfileToken.ifBlank { profiles.firstOrNull()?.token.orEmpty() }
        val subToken = profiles.firstOrNull { it.token != mainToken }?.token.orEmpty()
        val videoSourceToken = ptzProfile?.videoSourceToken?.takeIf { it.isNotBlank() }
            ?: profiles.firstNotNullOfOrNull { it.videoSourceToken.takeIf(String::isNotBlank) }.orEmpty()

        val mainUri = if (mainToken.isNotBlank()) {
            val rawUri = if (usedMedia2) {
                getMedia2StreamUri(activeMediaUrl, mainToken, username, password, certPinSha256)
            } else {
                getStreamUri(activeMediaUrl, mainToken, username, password, certPinSha256)
            }
            rewriteLoopbackRtspHost(rawUri, cleanServiceUrl)
        } else ""

        val subUri = if (subToken.isNotBlank()) {
            val rawUri = if (usedMedia2) {
                getMedia2StreamUri(activeMediaUrl, subToken, username, password, certPinSha256)
            } else {
                getStreamUri(activeMediaUrl, subToken, username, password, certPinSha256)
            }
            rewriteLoopbackRtspHost(rawUri, cleanServiceUrl)
        } else ""

        val negotiated = negotiatedProfiles[hostKey]
        val clockNote = clockOffsetMs?.let { "Lệch giờ cam: ${it / 1000}s" } ?: "Không đọc được giờ cam"
        val authNote = negotiated?.let { "${it.version.label}/${it.authMode.label}" } ?: "SOAP 1.2"
        val ptzNote = if (resolvedPtzUrl.isNotBlank()) "PTZ OK (token=$ptzProfileToken)" else "Không thấy PTZ XAddr"
        val imgNote = if (resolvedImagingUrl.isNotBlank()) "Imaging OK" else "Không thấy Imaging"
        val summary = "$authNote • $clockNote • ${profiles.size} profile • $ptzNote • $imgNote"

        OnvifInspectionResult(
            deviceInfo = deviceInfo,
            capabilities = OnvifCapabilities(
                mediaServiceUrl = activeMediaUrl,
                ptzServiceUrl = resolvedPtzUrl,
                imagingServiceUrl = resolvedImagingUrl,
                supportsPrivacyMask = privacySupported
            ),
            profiles = profiles,
            mainStreamUri = mainUri,
            subStreamUri = subUri,
            ptzProfileToken = ptzProfileToken,
            videoSourceToken = videoSourceToken,
            diagnosticSummary = summary,
            error = ""
        )
    }

    suspend fun getStreamUri(
        mediaServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): String = withContext(Dispatchers.IO) {
        val body = """
            <trt:GetStreamUri xmlns:trt="http://www.onvif.org/ver10/media/wsdl"
                              xmlns:tt="http://www.onvif.org/ver10/schema">
              <trt:StreamSetup>
                <tt:Stream>RTP-Unicast</tt:Stream>
                <tt:Transport>
                  <tt:Protocol>RTSP</tt:Protocol>
                </tt:Transport>
              </trt:StreamSetup>
              <trt:ProfileToken>${xmlEscape(profileToken)}</trt:ProfileToken>
            </trt:GetStreamUri>
        """.trimIndent()
        val xml = callSoap(
            url = mediaServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_MEDIA1_STREAM_URI
        ).getOrDefault("")
        extract(xml, "Uri").replace("&amp;", "&")
    }

    private suspend fun getMedia2StreamUri(
        media2ServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): String = withContext(Dispatchers.IO) {
        val body = """
            <tr2:GetStreamUri xmlns:tr2="http://www.onvif.org/ver20/media/wsdl">
              <tr2:Protocol>RTSP</tr2:Protocol>
              <tr2:ProfileToken>${xmlEscape(profileToken)}</tr2:ProfileToken>
            </tr2:GetStreamUri>
        """.trimIndent()
        val xml = callSoap(
            url = media2ServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_MEDIA2_STREAM_URI
        ).getOrDefault("")
        extract(xml, "Uri").replace("&amp;", "&")
    }

    suspend fun callSoap(
        url: String,
        username: String,
        password: String,
        bodyXml: String,
        certPinSha256: String? = null,
        soapAction: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val hostKey = endpointKey(url)
        val hasCreds = username.isNotBlank()
        val preferred = negotiatedProfiles[hostKey]
        val candidates = if (hasCreds) {
            if (preferred != null) {
                listOf(preferred) + FALLBACK_PROFILES.filter { it != preferred }
            } else {
                FALLBACK_PROFILES
            }
        } else {
            val base = listOf(
                SoapNegotiatedProfile(SoapVersion.SOAP_1_2, WsAuthMode.DIGEST, mustUnderstand = false),
                SoapNegotiatedProfile(SoapVersion.SOAP_1_1, WsAuthMode.DIGEST, mustUnderstand = false)
            )
            if (preferred != null) {
                listOf(preferred) + base.filter { it != preferred }
            } else {
                base
            }
        }

        // Lazily sync clock offset if we haven't seen this camera yet and we're sending Digest auth.
        if (hasCreds && !clockOffsetsMs.containsKey(hostKey)) {
            syncClockOffsetMs(url, certPinSha256)?.let { offset ->
                clockOffsetsMs[hostKey] = offset
            }
        }

        val clockOffset = clockOffsetsMs[hostKey] ?: 0L
        var lastError: Throwable? = null

        for (profile in candidates) {
            val attempt = executeSingleSoap(
                url = url,
                username = username,
                password = password,
                bodyXml = bodyXml,
                certPinSha256 = certPinSha256,
                soapAction = soapAction,
                profile = profile,
                clockOffsetMs = clockOffset
            )
            if (attempt.isSuccess) {
                negotiatedProfiles[hostKey] = profile
                return@withContext attempt
            }
            val err = attempt.exceptionOrNull()
            lastError = err
            val msg = err?.message.orEmpty().lowercase(Locale.US)
            val shouldFallback = msg.contains("401") ||
                msg.contains("400") ||
                msg.contains("415") ||
                msg.contains("notauthorized") ||
                msg.contains("not authorized") ||
                msg.contains("unauthorized") ||
                msg.contains("sender not authorized") ||
                msg.contains("mustunderstand") ||
                msg.contains("versionmismatch") ||
                msg.contains("failed authentication") ||
                msg.contains("invalid security") ||
                msg.contains("wsse") ||
                msg.contains("digest")
            if (!shouldFallback) {
                // Network unreachable / ActionNotSupported / real camera fault: stop retrying auth variants.
                break
            }
        }
        Result.failure(lastError ?: IllegalStateException("ONVIF không phản hồi."))
    }

    private fun executeSingleSoap(
        url: String,
        username: String,
        password: String,
        bodyXml: String,
        certPinSha256: String?,
        soapAction: String?,
        profile: SoapNegotiatedProfile,
        clockOffsetMs: Long
    ): Result<String> = runCatching {
        val host = com.example.network.LocalNetworkHelper.extractHost(url).orEmpty()
        if (com.example.network.LocalNetworkHelper.isLocalHost(host) && !com.example.network.LocalNetworkHelper.hasPermission()) {
            throw SecurityException(com.example.network.LocalNetworkHelper.friendlyErrorMessage(error = null, host = host))
        }
        val client = TlsSecurityConfig.buildPinnedOrStandardClient(certPinSha256, 6_000L, targetUrl = url)
        val envelopeNs = if (profile.version == SoapVersion.SOAP_1_2) {
            "http://www.w3.org/2003/05/soap-envelope"
        } else {
            "http://schemas.xmlsoap.org/soap/envelope/"
        }
        val securityHeader = if (username.isNotBlank()) {
            buildWsSecurityHeader(
                username = username,
                password = password,
                authMode = profile.authMode,
                mustUnderstand = profile.mustUnderstand,
                clockOffsetMs = clockOffsetMs
            )
        } else {
            ""
        }
        val envelope = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="$envelopeNs">
              <s:Header>$securityHeader</s:Header>
              <s:Body>$bodyXml</s:Body>
            </s:Envelope>
        """.trimIndent()

        val mediaType = if (profile.version == SoapVersion.SOAP_1_2) {
            val withAction = if (!soapAction.isNullOrBlank()) {
                "$SOAP_1_2_BASE; action=\"$soapAction\""
            } else {
                SOAP_1_2_BASE
            }
            withAction.toMediaType()
        } else {
            SOAP_1_1_MEDIA_TYPE
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .post(envelope.toRequestBody(mediaType))
        if (profile.version == SoapVersion.SOAP_1_1 && !soapAction.isNullOrBlank()) {
            requestBuilder.header("SOAPAction", "\"$soapAction\"")
        } else if (profile.version == SoapVersion.SOAP_1_2 && !soapAction.isNullOrBlank()) {
            // Some embedded ONVIF stacks inspect SOAPAction even on SOAP 1.2 requests.
            requestBuilder.header("SOAPAction", "\"$soapAction\"")
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val reason = extractFaultMessage(text).ifBlank { "HTTP ${response.code}" }
                throw IllegalStateException("ONVIF HTTP ${response.code}: $reason")
            }
            if (text.contains(":Fault", ignoreCase = true) || text.contains("<Fault", ignoreCase = true)) {
                val fault = extractFaultMessage(text).ifBlank { "SOAP Fault" }
                throw IllegalStateException("ONVIF Fault: $fault")
            }
            text
        }
    }

    private fun extractFaultMessage(xml: String): String {
        val text = extract(xml, "Text")
            .ifBlank { extract(xml, "faultstring") }
            .ifBlank { extract(xml, "Reason") }
        val subcode = extract(xml, "Value")
        return when {
            text.isNotBlank() && subcode.isNotBlank() && !text.contains(subcode) -> "$text ($subcode)"
            text.isNotBlank() -> text
            subcode.isNotBlank() -> subcode
            else -> ""
        }.replace(Regex("\\s+"), " ").trim()
    }

    private fun syncClockOffsetMs(serviceUrl: String, certPinSha256: String?): Long? {
        val body = """<tds:GetSystemDateAndTime xmlns:tds="http://www.onvif.org/ver10/device/wsdl"/>"""
        val resp = executeSingleSoap(
            url = serviceUrl,
            username = "",
            password = "",
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GET_DATE_TIME,
            profile = SoapNegotiatedProfile(SoapVersion.SOAP_1_2, WsAuthMode.DIGEST, mustUnderstand = false),
            clockOffsetMs = 0L
        )
        val xml = resp.getOrNull() ?: return null
        val utcBlock = OnvifDiscoveryClient.extractTag(xml, "UTCDateTime") ?: return null
        val year = extract(utcBlock, "Year").toIntOrNull() ?: return null
        val month = extract(utcBlock, "Month").toIntOrNull() ?: return null
        val day = extract(utcBlock, "Day").toIntOrNull() ?: return null
        val hour = extract(utcBlock, "Hour").toIntOrNull() ?: return null
        val minute = extract(utcBlock, "Minute").toIntOrNull() ?: return null
        val second = extract(utcBlock, "Second").toIntOrNull() ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 31))
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, second.coerceIn(0, 59))
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis - System.currentTimeMillis()
    }

    private fun buildWsSecurityHeader(
        username: String,
        password: String,
        authMode: WsAuthMode,
        mustUnderstand: Boolean,
        clockOffsetMs: Long
    ): String {
        val mustAttr = if (mustUnderstand) " s:mustUnderstand=\"1\"" else ""
        if (authMode == WsAuthMode.TEXT) {
            return """
                <wsse:Security$mustAttr xmlns:wsse="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
                  <wsse:UsernameToken>
                    <wsse:Username>${xmlEscape(username)}</wsse:Username>
                    <wsse:Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordText">${xmlEscape(password)}</wsse:Password>
                  </wsse:UsernameToken>
                </wsse:Security>
            """.trimIndent()
        }

        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val created = sdf.format(Date(System.currentTimeMillis() + clockOffsetMs))
        val md = MessageDigest.getInstance("SHA-1")
        md.update(nonceBytes)
        md.update(created.toByteArray(Charsets.UTF_8))
        md.update(password.toByteArray(Charsets.UTF_8))
        val digestB64 = Base64.encodeToString(md.digest(), Base64.NO_WRAP)
        val nonceB64 = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
        return """
            <wsse:Security$mustAttr xmlns:wsse="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd" xmlns:wsu="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">
              <wsse:UsernameToken>
                <wsse:Username>${xmlEscape(username)}</wsse:Username>
                <wsse:Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digestB64</wsse:Password>
                <wsse:Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</wsse:Nonce>
                <wsu:Created>$created</wsu:Created>
              </wsse:UsernameToken>
            </wsse:Security>
        """.trimIndent()
    }

    private fun parseProfiles(xml: String): List<OnvifMediaProfile> {
        val blockRegex = Regex(
            "<(?:[a-zA-Z0-9_-]+:)?Profiles\\s+([^>]*)>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?Profiles>",
            RegexOption.IGNORE_CASE
        )
        return blockRegex.findAll(xml).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val token = OnvifDiscoveryClient.extractAttribute(attrs, "token")
            if (token.isBlank()) return@mapNotNull null
            val name = extract(body, "Name").ifBlank { token }
            val width = extract(body, "Width")
            val height = extract(body, "Height")
            val res = if (width.isNotBlank() && height.isNotBlank()) "${width}×${height}" else ""
            val hasPtz = body.contains("PTZConfiguration", ignoreCase = true) ||
                body.contains(":PTZ", ignoreCase = true)
            val vsc = OnvifDiscoveryClient.extractTag(body, "VideoSourceConfiguration")
            val videoSourceToken = vsc?.let { extract(it, "SourceToken") }
                ?.takeIf { it.isNotBlank() }
                .orEmpty()
            OnvifMediaProfile(
                token = token,
                name = name,
                resolution = res,
                hasPtz = hasPtz,
                videoSourceToken = videoSourceToken
            )
        }.toList()
    }

    /**
     * Rewrites returned ONVIF service XAddrs so NAT/DDNS/port-forwarding continues using
     * the exact scheme, host, and port the user successfully connected to.
     */
    internal fun rewriteToReachableEndpoint(returnedUrl: String, originalServiceUrl: String): String {
        val orig = runCatching { URI(originalServiceUrl.trim()) }.getOrNull() ?: return returnedUrl.trim()
        val ret = runCatching { URI(returnedUrl.trim()) }.getOrNull() ?: return returnedUrl.trim()
        if (orig.host.isNullOrBlank()) return returnedUrl.trim()
        val origScheme = orig.scheme?.lowercase(Locale.US) ?: "http"
        val origPort = if (orig.port > 0) orig.port else if (origScheme == "https") 443 else 80
        val retPath = ret.rawPath?.takeIf { it.isNotBlank() } ?: "/onvif/device_service"
        val retQuery = ret.rawQuery?.let { "?$it" }.orEmpty()
        return "$origScheme://${orig.host}:$origPort$retPath$retQuery"
    }

    private fun rewriteLoopbackRtspHost(rtspUri: String, originalServiceUrl: String): String {
        if (rtspUri.isBlank()) return ""
        val ret = runCatching { URI(rtspUri.trim()) }.getOrNull() ?: return rtspUri
        val orig = runCatching { URI(originalServiceUrl.trim()) }.getOrNull() ?: return rtspUri
        val host = ret.host?.lowercase(Locale.US).orEmpty()
        if ((host == "127.0.0.1" || host == "localhost" || host == "0.0.0.0") && !orig.host.isNullOrBlank()) {
            val port = if (ret.port > 0) ":${ret.port}" else ":554"
            val query = ret.rawQuery?.let { "?$it" }.orEmpty()
            return "${ret.scheme ?: "rtsp"}://${orig.host}$port${ret.rawPath.orEmpty()}$query"
        }
        return rtspUri
    }

    private fun endpointKey(url: String): String {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return url.trim().lowercase(Locale.US)
        val scheme = uri.scheme?.lowercase(Locale.US) ?: "http"
        val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        return "$scheme://${uri.host?.lowercase(Locale.US).orEmpty()}:$port"
    }

    private fun extractInsideSection(xml: String, sectionName: String, childTag: String): String {
        val section = OnvifDiscoveryClient.extractTag(xml, sectionName) ?: return ""
        return OnvifDiscoveryClient.extractTag(section, childTag).orEmpty()
    }

    internal fun extract(xml: String, tag: String): String {
        return OnvifDiscoveryClient.extractTag(xml, tag).orEmpty()
    }

    internal fun xmlEscape(value: String): String {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
