package com.example.onvif

import android.util.Base64
import com.example.security.TlsSecurityConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
    val hasPtz: Boolean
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
    val error: String = ""
)

/**
 * Real ONVIF SOAP 1.2 client with WS-Security UsernameToken PasswordDigest authentication.
 */
object OnvifSoapClient {
    private val SOAP_MEDIA_TYPE = "application/soap+xml; charset=utf-8".toMediaType()

    suspend fun inspectCamera(
        serviceUrl: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): OnvifInspectionResult = withContext(Dispatchers.IO) {
        val infoResp = callSoap(
            url = serviceUrl,
            username = username,
            password = password,
            bodyXml = """<tds:GetDeviceInformation xmlns:tds="http://www.onvif.org/ver10/device/wsdl"/>""",
            certPinSha256 = certPinSha256
        )
        if (infoResp.isFailure) {
            return@withContext OnvifInspectionResult(
                error = infoResp.exceptionOrNull()?.message ?: "Không kết nối được dịch vụ ONVIF"
            )
        }
        val infoXml = infoResp.getOrDefault("")
        val deviceInfo = OnvifDeviceInfo(
            manufacturer = extract(infoXml, "Manufacturer"),
            model = extract(infoXml, "Model"),
            firmware = extract(infoXml, "FirmwareVersion"),
            serialNumber = extract(infoXml, "SerialNumber"),
            hardwareId = extract(infoXml, "HardwareId")
        )

        val capsXml = callSoap(
            url = serviceUrl,
            username = username,
            password = password,
            bodyXml = """
                <tds:GetCapabilities xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
                  <tds:Category>All</tds:Category>
                </tds:GetCapabilities>
            """.trimIndent(),
            certPinSha256 = certPinSha256
        ).getOrDefault("")

        val mediaUrl = extractInsideSection(capsXml, "Media", "XAddr").ifBlank { serviceUrl }
        val ptzUrl = extractInsideSection(capsXml, "PTZ", "XAddr")
        val imagingUrl = extractInsideSection(capsXml, "Imaging", "XAddr")
        val privacySupported = capsXml.contains("PrivacyMask", ignoreCase = true) ||
            capsXml.contains("Mask", ignoreCase = true)

        val profilesXml = callSoap(
            url = mediaUrl,
            username = username,
            password = password,
            bodyXml = """<trt:GetProfiles xmlns:trt="http://www.onvif.org/ver10/media/wsdl"/>""",
            certPinSha256 = certPinSha256
        ).getOrDefault("")

        val profiles = parseProfiles(profilesXml)
        val mainToken = profiles.firstOrNull()?.token.orEmpty()
        val subToken = profiles.getOrNull(1)?.token.orEmpty()
        val mainUri = if (mainToken.isNotBlank()) {
            getStreamUri(mediaUrl, mainToken, username, password, certPinSha256)
        } else ""
        val subUri = if (subToken.isNotBlank()) {
            getStreamUri(mediaUrl, subToken, username, password, certPinSha256)
        } else ""

        OnvifInspectionResult(
            deviceInfo = deviceInfo,
            capabilities = OnvifCapabilities(
                mediaServiceUrl = mediaUrl,
                ptzServiceUrl = ptzUrl,
                imagingServiceUrl = imagingUrl,
                supportsPrivacyMask = privacySupported
            ),
            profiles = profiles,
            mainStreamUri = mainUri,
            subStreamUri = subUri,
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
              <trt:ProfileToken>$profileToken</trt:ProfileToken>
            </trt:GetStreamUri>
        """.trimIndent()
        val xml = callSoap(mediaServiceUrl, username, password, body, certPinSha256).getOrDefault("")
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
        runCatching {
            val client = TlsSecurityConfig.buildPinnedOrStandardClient(certPinSha256, 6_000L)
            val securityHeader = if (username.isNotBlank()) {
                buildWsSecurityHeader(username, password)
            } else {
                ""
            }
            val envelope = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">
                  <s:Header>$securityHeader</s:Header>
                  <s:Body>$bodyXml</s:Body>
                </s:Envelope>
            """.trimIndent()

            val requestBuilder = Request.Builder()
                .url(url)
                .post(envelope.toRequestBody(SOAP_MEDIA_TYPE))
            if (!soapAction.isNullOrBlank()) {
                requestBuilder.header("SOAPAction", soapAction)
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val reason = extract(text, "Text").ifBlank { "HTTP ${response.code}" }
                    throw IllegalStateException("ONVIF lỗi: $reason")
                }
                if (text.contains(":Fault", ignoreCase = true)) {
                    val fault = extract(text, "Text").ifBlank { "SOAP Fault" }
                    throw IllegalStateException("ONVIF Fault: $fault")
                }
                text
            }
        }
    }

    private fun buildWsSecurityHeader(username: String, password: String): String {
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val created = sdf.format(Date())
        val md = MessageDigest.getInstance("SHA-1")
        md.update(nonceBytes)
        md.update(created.toByteArray(Charsets.UTF_8))
        md.update(password.toByteArray(Charsets.UTF_8))
        val digestB64 = Base64.encodeToString(md.digest(), Base64.NO_WRAP)
        val nonceB64 = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
        return """
            <wsse:Security s:mustUnderstand="1" xmlns:wsse="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd" xmlns:wsu="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">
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
            "<(?:[a-zA-Z0-9_-]+:)?Profiles\\s+[^>]*token=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?Profiles>",
            RegexOption.IGNORE_CASE
        )
        return blockRegex.findAll(xml).map { match ->
            val token = match.groupValues[1]
            val body = match.groupValues[2]
            val name = extract(body, "Name").ifBlank { token }
            val width = extract(body, "Width")
            val height = extract(body, "Height")
            val res = if (width.isNotBlank() && height.isNotBlank()) "${width}×${height}" else ""
            val hasPtz = body.contains("PTZConfiguration", ignoreCase = true)
            OnvifMediaProfile(token = token, name = name, resolution = res, hasPtz = hasPtz)
        }.toList()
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
