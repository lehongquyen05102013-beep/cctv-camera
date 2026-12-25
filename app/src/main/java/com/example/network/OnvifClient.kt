package com.example.network

import android.util.Base64
import com.example.data.CameraBrand
import com.example.data.CameraDevice
import com.example.data.CameraUrlBuilder
import com.example.data.OnvifProbeResult
import com.example.data.PtzCommandResult
import com.example.data.PtzPreset
import com.example.data.PtzProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Real multi-brand ONVIF SOAP client + vendor-native PTZ fallback (Axis VAPIX, Hikvision ISAPI,
 * Dahua CGI, Foscam CGI) covering enterprise cameras through budget Yoosee/XMeye devices.
 */
object OnvifClient {

    private val nonceRandom = SecureRandom()

    suspend fun probeDevice(camera: CameraDevice): OnvifProbeResult = withContext(Dispatchers.IO) {
        val cleanHost = camera.host.trim()
        if (!CameraUrlBuilder.isValidHost(cleanHost)) {
            return@withContext OnvifProbeResult(
                success = false,
                message = "Địa chỉ IP / tên miền không hợp lệ.",
            )
        }

        val candidateEndpoints = buildList {
            if (camera.onvifPort > 0) add("http://$cleanHost:${camera.onvifPort}/onvif/device_service")
            if (camera.onvifPort != 80) add("http://$cleanHost:80/onvif/device_service")
            if (camera.onvifPort != 5000 && camera.brand == CameraBrand.YOOSEE) {
                add("http://$cleanHost:5000/onvif/device_service")
            }
            if (camera.onvifPort != 8899 && (camera.brand == CameraBrand.XMEYE || camera.brand == CameraBrand.V380)) {
                add("http://$cleanHost:8899/onvif/device_service")
            }
            if (camera.onvifPort != 2020 && camera.brand == CameraBrand.TAPO) {
                add("http://$cleanHost:2020/onvif/device_service")
            }
            if (camera.onvifPort != 8000 && camera.brand == CameraBrand.REOLINK) {
                add("http://$cleanHost:8000/onvif/device_service")
            }
            add("http://$cleanHost:${camera.onvifPort}/onvif/services")
        }.distinct()

        var workingDeviceUrl: String? = null
        var mediaUrl = ""
        var ptzUrl = ""
        var lastError = "Không nhận được phản hồi ONVIF"

        for (endpoint in candidateEndpoints) {
            val capBody = """<GetCapabilities xmlns="http://www.onvif.org/ver10/device/wsdl"><Category>All</Category></GetCapabilities>"""
            val resp = sendSoap(
                endpoint = endpoint,
                innerBody = capBody,
                username = camera.username,
                password = camera.password,
                action = "http://www.onvif.org/ver10/device/wsdl/GetCapabilities",
            )
            if (resp.code in 200..299 && resp.body.contains("Capabilities", ignoreCase = true)) {
                workingDeviceUrl = endpoint
                mediaUrl = extractTagText(resp.body, "Media", "XAddr")
                    .ifBlank { extractTagText(resp.body, "XAddr") }
                    .ifBlank { endpoint }
                ptzUrl = extractTagText(resp.body, "PTZ", "XAddr")
                break
            } else if (resp.code == 401 || resp.body.contains("NotAuthorized", ignoreCase = true)) {
                lastError = "Sai tài khoản/mật khẩu ONVIF (HTTP ${resp.code})"
                break
            } else if (resp.code > 0) {
                lastError = "HTTP ${resp.code} từ $endpoint"
            }
        }

        val deviceUrl = workingDeviceUrl
            ?: return@withContext OnvifProbeResult(
                success = false,
                message = lastError,
            )

        // Fetch Device Information
        var manufacturer = ""
        var model = ""
        var firmware = ""
        val devInfoResp = sendSoap(
            endpoint = deviceUrl,
            innerBody = """<GetDeviceInformation xmlns="http://www.onvif.org/ver10/device/wsdl"/>""",
            username = camera.username,
            password = camera.password,
            action = "http://www.onvif.org/ver10/device/wsdl/GetDeviceInformation",
        )
        if (devInfoResp.code in 200..299) {
            manufacturer = extractSimpleTag(devInfoResp.body, "Manufacturer")
            model = extractSimpleTag(devInfoResp.body, "Model")
            firmware = extractSimpleTag(devInfoResp.body, "FirmwareVersion")
        }

        // Normalize XAddrs if camera returns an internal/Docker IP behind NAT
        mediaUrl = normalizeXAddrHost(mediaUrl, cleanHost, camera.onvifPort)
        if (ptzUrl.isNotBlank()) {
            ptzUrl = normalizeXAddrHost(ptzUrl, cleanHost, camera.onvifPort)
        }

        // Fetch Media Profiles
        val profilesResp = sendSoap(
            endpoint = mediaUrl,
            innerBody = """<GetProfiles xmlns="http://www.onvif.org/ver10/media/wsdl"/>""",
            username = camera.username,
            password = camera.password,
            action = "http://www.onvif.org/ver10/media/wsdl/GetProfiles",
        )
        val tokens = extractProfileTokens(profilesResp.body)
        val mainToken = tokens.firstOrNull().orEmpty()
        val subToken = tokens.getOrNull(1) ?: mainToken

        var mainUri = ""
        var subUri = ""
        if (mainToken.isNotBlank()) {
            mainUri = fetchStreamUri(mediaUrl, mainToken, camera.username, camera.password)
            mainUri = CameraUrlBuilder.injectCredentialsIfMissing(mainUri, camera.username, camera.password)
            if (subToken.isNotBlank() && subToken != mainToken) {
                subUri = fetchStreamUri(mediaUrl, subToken, camera.username, camera.password)
                subUri = CameraUrlBuilder.injectCredentialsIfMissing(subUri, camera.username, camera.password)
            }
        }

        // Parse real video/audio/analytics capabilities from GetProfiles XML
        val videoEncBlock = extractTagText(profilesResp.body, "VideoEncoderConfiguration")
        val codec = extractSimpleTag(videoEncBlock, "Encoding")
        val widthStr = extractTagText(videoEncBlock, "Resolution", "Width")
        val heightStr = extractTagText(videoEncBlock, "Resolution", "Height")
        val resolution = if (widthStr.isNotBlank() && heightStr.isNotBlank()) "${widthStr}×${heightStr}" else ""
        val fps = extractTagText(videoEncBlock, "RateControl", "FrameRateLimit").toIntOrNull() ?: 0
        val hasAudio = profilesResp.body.contains("AudioEncoderConfiguration", ignoreCase = true) ||
            profilesResp.body.contains("AudioSourceConfiguration", ignoreCase = true)
        val hasAnalytics = profilesResp.body.contains("Analytics", ignoreCase = true)
        val hasEvents = profilesResp.body.contains("<Events", ignoreCase = true) ||
            profilesResp.body.contains(":Events", ignoreCase = true)

        val label = listOf(manufacturer, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank {
            camera.brand.displayName
        }

        OnvifProbeResult(
            success = true,
            message = "$label · ${tokens.size} profile" + if (resolution.isNotBlank()) " · $resolution" else "",
            manufacturer = manufacturer,
            model = model,
            firmware = firmware,
            mediaUrl = mediaUrl,
            ptzUrl = ptzUrl,
            profileToken = mainToken,
            profileCount = tokens.size,
            mainRtspUrl = mainUri,
            subRtspUrl = subUri,
            hasPtz = ptzUrl.isNotBlank(),
            resolution = resolution,
            codec = codec,
            fps = fps,
            hasAudio = hasAudio,
            hasAnalytics = hasAnalytics,
            hasEvents = hasEvents,
        )
    }

    suspend fun ptzContinuousMove(
        camera: CameraDevice,
        pan: Float,
        tilt: Float,
        zoom: Float,
    ): PtzCommandResult = withContext(Dispatchers.IO) {
        val protocol = resolveEffectiveProtocol(camera)
        if (protocol == PtzProtocol.NONE) {
            return@withContext PtzCommandResult(false, "Camera đang tắt PTZ (chỉ xem RTSP)")
        }

        val result = when (protocol) {
            PtzProtocol.AXIS_VAPIX -> sendAxisVapixMove(camera, pan, tilt, zoom)
            PtzProtocol.HIKVISION_ISAPI -> sendHikvisionIsapiMove(camera, pan, tilt, zoom)
            PtzProtocol.DAHUA_CGI -> sendDahuaCgiMove(camera, pan, tilt, zoom, stop = false)
            PtzProtocol.FOSCAM_CGI -> sendFoscamCgiMove(camera, pan, tilt, zoom, stop = false)
            PtzProtocol.ONVIF -> sendOnvifMove(camera, pan, tilt, zoom)
            PtzProtocol.AUTO -> {
                val onvif = sendOnvifMove(camera, pan, tilt, zoom)
                if (onvif.success) onvif else sendVendorFallbackMove(camera, pan, tilt, zoom)
            }

            PtzProtocol.NONE -> PtzCommandResult(false, "Tắt PTZ")
        }
        result
    }

    suspend fun ptzStop(camera: CameraDevice): PtzCommandResult = withContext(Dispatchers.IO) {
        val protocol = resolveEffectiveProtocol(camera)
        when (protocol) {
            PtzProtocol.AXIS_VAPIX -> sendAxisVapixMove(camera, 0f, 0f, 0f)
            PtzProtocol.HIKVISION_ISAPI -> sendHikvisionIsapiMove(camera, 0f, 0f, 0f)
            PtzProtocol.DAHUA_CGI -> sendDahuaCgiMove(camera, 0f, 0f, 0f, stop = true)
            PtzProtocol.FOSCAM_CGI -> sendFoscamCgiMove(camera, 0f, 0f, 0f, stop = true)
            PtzProtocol.ONVIF -> sendOnvifStop(camera)
            PtzProtocol.AUTO -> {
                val onvif = sendOnvifStop(camera)
                if (onvif.success) onvif else sendVendorFallbackStop(camera)
            }

            PtzProtocol.NONE -> PtzCommandResult(true, "")
        }
    }

    suspend fun ptzGotoHome(camera: CameraDevice): PtzCommandResult = withContext(Dispatchers.IO) {
        try {
            when (resolveEffectiveProtocol(camera)) {
                PtzProtocol.AXIS_VAPIX -> {
                    val url = "http://${camera.host}:${camera.onvifPort}/axis-cgi/com/ptz.cgi?move=home&camera=${camera.channel}"
                    val r = HttpAuthHelper.execute(url, username = camera.username, password = camera.password)
                    PtzCommandResult(r.code in 200..299, "Axis Home (HTTP ${r.code})")
                }

                PtzProtocol.DAHUA_CGI -> {
                    val url = "http://${camera.host}:${camera.onvifPort}/cgi-bin/ptz.cgi?action=start&channel=${camera.channel}&code=GotoPreset&arg1=0&arg2=1&arg3=0"
                    val r = HttpAuthHelper.execute(url, username = camera.username, password = camera.password)
                    PtzCommandResult(r.code in 200..299, "Dahua Home (HTTP ${r.code})")
                }

                PtzProtocol.NONE -> PtzCommandResult(false, "PTZ đã tắt")

                else -> {
                    val ptzEndpoint = resolvePtzEndpoint(camera)
                    val token = HttpAuthHelper.escapeXml(resolveProfileToken(camera))
                    val body = """<GotoHomePosition xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>$token</ProfileToken></GotoHomePosition>"""
                    val r = sendSoap(ptzEndpoint, body, camera.username, camera.password, "http://www.onvif.org/ver20/ptz/wsdl/GotoHomePosition")
                    PtzCommandResult(r.code in 200..299, "ONVIF Home (HTTP ${r.code})")
                }
            }
        } catch (e: Exception) {
            PtzCommandResult(false, e.localizedMessage ?: "Lỗi mạng khi về gốc")
        }
    }

    suspend fun getPresets(camera: CameraDevice): List<PtzPreset> = withContext(Dispatchers.IO) {
        try {
            val ptzEndpoint = resolvePtzEndpoint(camera)
            val token = HttpAuthHelper.escapeXml(resolveProfileToken(camera))
            val body = """<GetPresets xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>$token</ProfileToken></GetPresets>"""
            val r = sendSoap(ptzEndpoint, body, camera.username, camera.password, "http://www.onvif.org/ver20/ptz/wsdl/GetPresets")
            if (r.code !in 200..299) return@withContext emptyList()
            parsePresets(r.body)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun gotoPreset(camera: CameraDevice, presetToken: String): PtzCommandResult =
        withContext(Dispatchers.IO) {
            try {
                if (resolveEffectiveProtocol(camera) == PtzProtocol.DAHUA_CGI) {
                    val url = "http://${camera.host}:${camera.onvifPort}/cgi-bin/ptz.cgi?action=start&channel=${camera.channel}&code=GotoPreset&arg1=0&arg2=${encode(presetToken)}&arg3=0"
                    val r = HttpAuthHelper.execute(url, username = camera.username, password = camera.password)
                    return@withContext PtzCommandResult(r.code in 200..299, "Dahua Preset $presetToken (HTTP ${r.code})")
                }
                val ptzEndpoint = resolvePtzEndpoint(camera)
                val pToken = HttpAuthHelper.escapeXml(resolveProfileToken(camera))
                val preToken = HttpAuthHelper.escapeXml(presetToken)
                val body = """<GotoPreset xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>$pToken</ProfileToken><PresetToken>$preToken</PresetToken></GotoPreset>"""
                val r = sendSoap(ptzEndpoint, body, camera.username, camera.password, "http://www.onvif.org/ver20/ptz/wsdl/GotoPreset")
                PtzCommandResult(r.code in 200..299, "Preset #$presetToken (HTTP ${r.code})")
            } catch (e: Exception) {
                PtzCommandResult(false, e.localizedMessage ?: "Lỗi gọi preset")
            }
        }

    suspend fun setPreset(camera: CameraDevice, presetName: String): PtzCommandResult =
        withContext(Dispatchers.IO) {
            try {
                val ptzEndpoint = resolvePtzEndpoint(camera)
                val pToken = HttpAuthHelper.escapeXml(resolveProfileToken(camera))
                val name = HttpAuthHelper.escapeXml(presetName.ifBlank { "Preset" })
                val body = """<SetPreset xmlns="http://www.onvif.org/ver20/ptz/wsdl"><ProfileToken>$pToken</ProfileToken><PresetName>$name</PresetName></SetPreset>"""
                val r = sendSoap(ptzEndpoint, body, camera.username, camera.password, "http://www.onvif.org/ver20/ptz/wsdl/SetPreset")
                PtzCommandResult(r.code in 200..299, "Đã lưu '$presetName' (HTTP ${r.code})")
            } catch (e: Exception) {
                PtzCommandResult(false, e.localizedMessage ?: "Lỗi lưu preset")
            }
        }

    private fun resolveEffectiveProtocol(camera: CameraDevice): PtzProtocol {
        return when (camera.ptzProtocol) {
            PtzProtocol.AUTO -> if (camera.onvifPtzUrl.isNotBlank()) PtzProtocol.ONVIF else PtzProtocol.AUTO
            else -> camera.ptzProtocol
        }
    }

    private fun sendVendorFallbackMove(
        camera: CameraDevice,
        pan: Float,
        tilt: Float,
        zoom: Float,
    ): PtzCommandResult {
        return when (camera.brand) {
            CameraBrand.AXIS -> sendAxisVapixMove(camera, pan, tilt, zoom)
            CameraBrand.HIKVISION, CameraBrand.EZVIZ -> sendHikvisionIsapiMove(camera, pan, tilt, zoom)
            CameraBrand.DAHUA, CameraBrand.IMOU -> sendDahuaCgiMove(camera, pan, tilt, zoom, stop = false)
            CameraBrand.FOSCAM -> sendFoscamCgiMove(camera, pan, tilt, zoom, stop = false)
            else -> PtzCommandResult(false, "Camera không phản hồi lệnh PTZ ONVIF")
        }
    }

    private fun sendVendorFallbackStop(camera: CameraDevice): PtzCommandResult {
        return when (camera.brand) {
            CameraBrand.AXIS -> sendAxisVapixMove(camera, 0f, 0f, 0f)
            CameraBrand.HIKVISION, CameraBrand.EZVIZ -> sendHikvisionIsapiMove(camera, 0f, 0f, 0f)
            CameraBrand.DAHUA, CameraBrand.IMOU -> sendDahuaCgiMove(camera, 0f, 0f, 0f, stop = true)
            CameraBrand.FOSCAM -> sendFoscamCgiMove(camera, 0f, 0f, 0f, stop = true)
            else -> PtzCommandResult(false, "Không gửi được Stop PTZ")
        }
    }

    private fun sendOnvifMove(camera: CameraDevice, pan: Float, tilt: Float, zoom: Float): PtzCommandResult {
        return try {
            val ptzEndpoint = resolvePtzEndpoint(camera)
            val token = HttpAuthHelper.escapeXml(resolveProfileToken(camera))
            val panStr = String.format(Locale.US, "%.2f", pan.coerceIn(-1f, 1f))
            val tiltStr = String.format(Locale.US, "%.2f", tilt.coerceIn(-1f, 1f))
            val zoomStr = String.format(Locale.US, "%.2f", zoom.coerceIn(-1f, 1f))
            val body = """
                <ContinuousMove xmlns="http://www.onvif.org/ver20/ptz/wsdl">
                  <ProfileToken>$token</ProfileToken>
                  <Velocity>
                    <PanTilt x="$panStr" y="$tiltStr" xmlns="http://www.onvif.org/ver10/schema"/>
                    <Zoom x="$zoomStr" xmlns="http://www.onvif.org/ver10/schema"/>
                  </Velocity>
                </ContinuousMove>
            """.trimIndent()
            val r = sendSoap(ptzEndpoint, body, camera.username, camera.password, "http://www.onvif.org/ver20/ptz/wsdl/ContinuousMove")
            if (r.code in 200..299) {
                PtzCommandResult(true, "ONVIF PTZ OK")
            } else {
                PtzCommandResult(false, "ONVIF lỗi HTTP ${r.code}")
            }
        } catch (e: Exception) {
            PtzCommandResult(false, "ONVIF: ${e.localizedMessage ?: "Timeout"}")
        }
    }

    private fun sendOnvifStop(camera: CameraDevice): PtzCommandResult {
        return try {
            val ptzEndpoint = resolvePtzEndpoint(camera)
            val token = HttpAuthHelper.escapeXml(resolveProfileToken(camera))
            val body = """
                <Stop xmlns="http://www.onvif.org/ver20/ptz/wsdl">
                  <ProfileToken>$token</ProfileToken>
                  <PanTilt>true</PanTilt>
                  <Zoom>true</Zoom>
                </Stop>
            """.trimIndent()
            val r = sendSoap(ptzEndpoint, body, camera.username, camera.password, "http://www.onvif.org/ver20/ptz/wsdl/Stop")
            PtzCommandResult(r.code in 200..299, if (r.code in 200..299) "ONVIF Stop OK" else "HTTP ${r.code}")
        } catch (e: Exception) {
            PtzCommandResult(false, "Stop: ${e.localizedMessage ?: "Timeout"}")
        }
    }

    private fun sendAxisVapixMove(camera: CameraDevice, pan: Float, tilt: Float, zoom: Float): PtzCommandResult {
        return try {
            val p = (pan * 100f).roundToInt().coerceIn(-100, 100)
            val t = (tilt * 100f).roundToInt().coerceIn(-100, 100)
            val z = (zoom * 100f).roundToInt().coerceIn(-100, 100)
            val query = "camera=${camera.channel}&continuouspantiltmove=$p,$t&continuouszoommove=$z"
            val url = "http://${camera.host}:${camera.onvifPort}/axis-cgi/com/ptz.cgi?$query"
            val r = HttpAuthHelper.execute(url, username = camera.username, password = camera.password)
            PtzCommandResult(r.code in 200..299, "Axis VAPIX (HTTP ${r.code})")
        } catch (e: Exception) {
            PtzCommandResult(false, "Axis: ${e.localizedMessage ?: "Lỗi"}")
        }
    }

    private fun sendHikvisionIsapiMove(camera: CameraDevice, pan: Float, tilt: Float, zoom: Float): PtzCommandResult {
        return try {
            val p = (pan * 100f).roundToInt().coerceIn(-100, 100)
            val t = (tilt * 100f).roundToInt().coerceIn(-100, 100)
            val z = (zoom * 100f).roundToInt().coerceIn(-100, 100)
            val xml = """<?xml version="1.0" encoding="UTF-8"?><PTZData><pan>$p</pan><tilt>$t</tilt><zoom>$z</zoom></PTZData>"""
            val url = "http://${camera.host}:${camera.onvifPort}/ISAPI/PTZCtrl/channels/${camera.channel}/continuous"
            val r = HttpAuthHelper.execute(
                urlStr = url,
                method = "PUT",
                body = xml,
                contentType = "application/xml",
                username = camera.username,
                password = camera.password,
            )
            PtzCommandResult(r.code in 200..299, "Hikvision ISAPI (HTTP ${r.code})")
        } catch (e: Exception) {
            PtzCommandResult(false, "Hikvision: ${e.localizedMessage ?: "Lỗi"}")
        }
    }

    private fun sendDahuaCgiMove(
        camera: CameraDevice,
        pan: Float,
        tilt: Float,
        zoom: Float,
        stop: Boolean,
    ): PtzCommandResult {
        return try {
            val code = when {
                zoom > 0.1f -> "ZoomTele"
                zoom < -0.1f -> "ZoomWide"
                pan > 0.1f && tilt > 0.1f -> "RightUp"
                pan < -0.1f && tilt > 0.1f -> "LeftUp"
                pan > 0.1f && tilt < -0.1f -> "RightDown"
                pan < -0.1f && tilt < -0.1f -> "LeftDown"
                pan > 0.1f -> "Right"
                pan < -0.1f -> "Left"
                tilt > 0.1f -> "Up"
                tilt < -0.1f -> "Down"
                else -> "Up"
            }
            val speed = (maxOf(kotlin.math.abs(pan), kotlin.math.abs(tilt), kotlin.math.abs(zoom)) * 8f)
                .roundToInt().coerceIn(1, 8)
            val action = if (stop) "stop" else "start"
            val url = "http://${camera.host}:${camera.onvifPort}/cgi-bin/ptz.cgi?action=$action&channel=${camera.channel}&code=$code&arg1=0&arg2=$speed&arg3=0"
            val r = HttpAuthHelper.execute(url, username = camera.username, password = camera.password)
            PtzCommandResult(r.code in 200..299, "Dahua CGI (HTTP ${r.code})")
        } catch (e: Exception) {
            PtzCommandResult(false, "Dahua: ${e.localizedMessage ?: "Lỗi"}")
        }
    }

    private fun sendFoscamCgiMove(
        camera: CameraDevice,
        pan: Float,
        tilt: Float,
        zoom: Float,
        stop: Boolean,
    ): PtzCommandResult {
        return try {
            val cmd = when {
                stop -> "ptzStopRun"
                zoom > 0.1f -> "zoomIn"
                zoom < -0.1f -> "zoomOut"
                pan > 0.1f && tilt > 0.1f -> "ptzMoveTopRight"
                pan < -0.1f && tilt > 0.1f -> "ptzMoveTopLeft"
                pan > 0.1f && tilt < -0.1f -> "ptzMoveBottomRight"
                pan < -0.1f && tilt < -0.1f -> "ptzMoveBottomLeft"
                pan > 0.1f -> "ptzMoveRight"
                pan < -0.1f -> "ptzMoveLeft"
                tilt > 0.1f -> "ptzMoveUp"
                tilt < -0.1f -> "ptzMoveDown"
                else -> "ptzStopRun"
            }
            val url = "http://${camera.host}:${camera.onvifPort}/cgi-bin/CGIProxy.fcgi?cmd=$cmd&usr=${encode(camera.username)}&pwd=${encode(camera.password)}"
            val r = HttpAuthHelper.execute(url)
            PtzCommandResult(r.code in 200..299, "Foscam CGI (HTTP ${r.code})")
        } catch (e: Exception) {
            PtzCommandResult(false, "Foscam: ${e.localizedMessage ?: "Lỗi"}")
        }
    }

    private fun fetchStreamUri(
        mediaUrl: String,
        profileToken: String,
        username: String,
        password: String,
    ): String {
        val escToken = HttpAuthHelper.escapeXml(profileToken)
        val body = """
            <GetStreamUri xmlns="http://www.onvif.org/ver10/media/wsdl">
              <StreamSetup>
                <Stream xmlns="http://www.onvif.org/ver10/schema">RTP-Unicast</Stream>
                <Transport xmlns="http://www.onvif.org/ver10/schema"><Protocol>RTSP</Protocol></Transport>
              </StreamSetup>
              <ProfileToken>$escToken</ProfileToken>
            </GetStreamUri>
        """.trimIndent()
        val r = sendSoap(mediaUrl, body, username, password, "http://www.onvif.org/ver10/media/wsdl/GetStreamUri")
        return if (r.code in 200..299) {
            extractSimpleTag(r.body, "Uri").replace("&amp;", "&")
        } else {
            ""
        }
    }

    private fun sendSoap(
        endpoint: String,
        innerBody: String,
        username: String,
        password: String,
        action: String,
    ): HttpResponse {
        // Primary: WS-Security UsernameToken PasswordDigest (Axis, Hikvision, Dahua, Hanwha, Reolink)
        val digestEnvelope = buildSoapEnvelope(innerBody, username, password, useDigest = true)
        val r1 = HttpAuthHelper.execute(
            urlStr = endpoint,
            method = "POST",
            body = digestEnvelope,
            contentType = "application/soap+xml; charset=utf-8; action=\"$action\"",
            soapAction = "\"$action\"",
            username = username,
            password = password,
        )
        if (r1.code in 200..299 || username.isBlank()) return r1

        // Fallback: PasswordText (required by older Yoosee / XMeye ONVIF stacks)
        if (r1.code == 400 || r1.code == 401 || r1.body.contains("NotAuthorized", ignoreCase = true) || r1.body.contains("FailedAuthentication", ignoreCase = true)) {
            val textEnvelope = buildSoapEnvelope(innerBody, username, password, useDigest = false)
            return HttpAuthHelper.execute(
                urlStr = endpoint,
                method = "POST",
                body = textEnvelope,
                contentType = "text/xml; charset=utf-8",
                soapAction = "\"$action\"",
                username = username,
                password = password,
            )
        }
        return r1
    }

    private fun buildSoapEnvelope(
        innerBody: String,
        username: String,
        password: String,
        useDigest: Boolean,
    ): String {
        val header = if (username.isBlank()) {
            ""
        } else {
            val escUser = HttpAuthHelper.escapeXml(username)
            if (useDigest) {
                val nonceBytes = ByteArray(16)
                nonceRandom.nextBytes(nonceBytes)
                val nonceB64 = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)
                val created = isoUtcTimestamp()
                val sha1 = MessageDigest.getInstance("SHA-1")
                sha1.update(nonceBytes)
                sha1.update(created.toByteArray(StandardCharsets.UTF_8))
                sha1.update(password.toByteArray(StandardCharsets.UTF_8))
                val digestB64 = Base64.encodeToString(sha1.digest(), Base64.NO_WRAP)
                """
                <s:Header>
                  <Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
                    <UsernameToken>
                      <Username>$escUser</Username>
                      <Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digestB64</Password>
                      <Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</Nonce>
                      <Created xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">$created</Created>
                    </UsernameToken>
                  </Security>
                </s:Header>
                """.trimIndent()
            } else {
                val escPass = HttpAuthHelper.escapeXml(password)
                """
                <s:Header>
                  <Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
                    <UsernameToken>
                      <Username>$escUser</Username>
                      <Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordText">$escPass</Password>
                    </UsernameToken>
                  </Security>
                </s:Header>
                """.trimIndent()
            }
        }
        return """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">$header<s:Body>$innerBody</s:Body></s:Envelope>"""
    }

    private fun resolvePtzEndpoint(camera: CameraDevice): String {
        return camera.onvifPtzUrl.ifBlank {
            "http://${camera.host}:${camera.onvifPort}/onvif/PTZ"
        }
    }

    private fun resolveProfileToken(camera: CameraDevice): String {
        return camera.onvifProfileToken.ifBlank { "Profile_1" }
    }

    private fun normalizeXAddrHost(xAddr: String, targetHost: String, fallbackPort: Int): String {
        if (xAddr.isBlank()) return "http://$targetHost:$fallbackPort/onvif/media_service"
        return try {
            val url = java.net.URL(xAddr)
            val port = if (url.port > 0) url.port else fallbackPort
            "${url.protocol}://$targetHost:$port${url.file}"
        } catch (_: Exception) {
            xAddr
        }
    }

    private fun extractSimpleTag(xml: String, localName: String): String {
        val regex = Regex("""<(?:\w+:)?$localName(?:\s[^>]*)?>([^<]*)</(?:\w+:)?$localName>""", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun extractTagText(xml: String, parentTag: String, childTag: String? = null): String {
        val parentRegex = Regex("""<(?:\w+:)?$parentTag(?:\s[^>]*)?>(.*?)</(?:\w+:)?$parentTag>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val parentInner = parentRegex.find(xml)?.groupValues?.get(1) ?: return ""
        return if (childTag != null) extractSimpleTag(parentInner, childTag) else parentInner.trim()
    }

    private fun extractProfileTokens(xml: String): List<String> {
        val regex = Regex("""<(?:\w+:)?Profiles\s[^>]*token="([^"]+)"""", RegexOption.IGNORE_CASE)
        return regex.findAll(xml).map { it.groupValues[1] }.distinct().toList()
    }

    private fun parsePresets(xml: String): List<PtzPreset> {
        val regex = Regex("""<(?:\w+:)?Preset\s[^>]*token="([^"]+)"[^>]*>(.*?)</(?:\w+:)?Preset>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return regex.findAll(xml).map { match ->
            val token = match.groupValues[1]
            val name = extractSimpleTag(match.groupValues[2], "Name").ifBlank { "Preset $token" }
            PtzPreset(token = token, name = name)
        }.toList()
    }

    private fun isoUtcTimestamp(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    private fun encode(v: String): String = URLEncoder.encode(v, StandardCharsets.UTF_8.name())
}
