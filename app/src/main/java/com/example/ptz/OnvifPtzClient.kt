package com.example.ptz

import com.example.onvif.OnvifDiscoveryClient
import com.example.onvif.OnvifSoapClient
import java.util.Locale
import kotlin.math.abs

data class PtzRemotePreset(
    val token: String,
    val name: String
)

data class PtzStatusReport(
    val pan: Float? = null,
    val tilt: Float? = null,
    val zoom: Float? = null,
    val moveStatus: String = "Không xác định"
)

/**
 * Real ONVIF PTZ SOAP client (ContinuousMove, Stop, Home, Presets, Status, Focus/Stop).
 * Never fakes movement on cameras lacking an ONVIF PTZ service endpoint.
 */
object OnvifPtzClient {
    private const val ACTION_CONTINUOUS_MOVE = "http://www.onvif.org/ver20/ptz/wsdl/ContinuousMove"
    private const val ACTION_STOP = "http://www.onvif.org/ver20/ptz/wsdl/Stop"
    private const val ACTION_GOTO_HOME = "http://www.onvif.org/ver20/ptz/wsdl/GotoHomePosition"
    private const val ACTION_SET_HOME = "http://www.onvif.org/ver20/ptz/wsdl/SetHomePosition"
    private const val ACTION_SET_PRESET = "http://www.onvif.org/ver20/ptz/wsdl/SetPreset"
    private const val ACTION_GOTO_PRESET = "http://www.onvif.org/ver20/ptz/wsdl/GotoPreset"
    private const val ACTION_REMOVE_PRESET = "http://www.onvif.org/ver20/ptz/wsdl/RemovePreset"
    private const val ACTION_GET_PRESETS = "http://www.onvif.org/ver20/ptz/wsdl/GetPresets"
    private const val ACTION_GET_STATUS = "http://www.onvif.org/ver20/ptz/wsdl/GetStatus"
    private const val ACTION_IMAGING_MOVE = "http://www.onvif.org/ver20/imaging/wsdl/Move"
    private const val ACTION_IMAGING_STOP = "http://www.onvif.org/ver20/imaging/wsdl/Stop"

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v.coerceIn(-1f, 1f))

    suspend fun continuousMove(
        ptzServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        pan: Float,
        tilt: Float,
        zoom: Float,
        certPinSha256: String? = null
    ): Result<Unit> {
        val hasPanTilt = abs(pan) > 0.001f || abs(tilt) > 0.001f
        val hasZoom = abs(zoom) > 0.001f
        val velocityParts = buildString {
            if (hasPanTilt) {
                append("""<tt:PanTilt x="${fmt(pan)}" y="${fmt(tilt)}"/>""")
            }
            if (hasZoom) {
                append("""<tt:Zoom x="${fmt(zoom)}"/>""")
            }
            if (!hasPanTilt && !hasZoom) {
                append("""<tt:PanTilt x="0.00" y="0.00"/>""")
            }
        }
        val body = """
            <tptz:ContinuousMove xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl"
                                 xmlns:tt="http://www.onvif.org/ver10/schema">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
              <tptz:Velocity>
                $velocityParts
              </tptz:Velocity>
              <tptz:Timeout>PT2S</tptz:Timeout>
            </tptz:ContinuousMove>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_CONTINUOUS_MOVE
        ).map { }
    }

    suspend fun stop(
        ptzServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <tptz:Stop xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
              <tptz:PanTilt>true</tptz:PanTilt>
              <tptz:Zoom>true</tptz:Zoom>
            </tptz:Stop>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_STOP
        ).map { }
    }

    suspend fun gotoHome(
        ptzServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <tptz:GotoHomePosition xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
            </tptz:GotoHomePosition>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GOTO_HOME
        ).map { }
    }

    suspend fun setHome(
        ptzServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <tptz:SetHomePosition xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
            </tptz:SetHomePosition>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_SET_HOME
        ).map { }
    }

    suspend fun setPreset(
        ptzServiceUrl: String,
        profileToken: String,
        presetName: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<String> {
        val body = """
            <tptz:SetPreset xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
              <tptz:PresetName>${OnvifSoapClient.xmlEscape(presetName)}</tptz:PresetName>
            </tptz:SetPreset>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_SET_PRESET
        ).map { xml ->
            OnvifSoapClient.extract(xml, "PresetToken").ifBlank { presetName }
        }
    }

    suspend fun gotoPreset(
        ptzServiceUrl: String,
        profileToken: String,
        presetToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <tptz:GotoPreset xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
              <tptz:PresetToken>${OnvifSoapClient.xmlEscape(presetToken)}</tptz:PresetToken>
            </tptz:GotoPreset>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GOTO_PRESET
        ).map { }
    }

    suspend fun removePreset(
        ptzServiceUrl: String,
        profileToken: String,
        presetToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <tptz:RemovePreset xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
              <tptz:PresetToken>${OnvifSoapClient.xmlEscape(presetToken)}</tptz:PresetToken>
            </tptz:RemovePreset>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_REMOVE_PRESET
        ).map { }
    }

    suspend fun getPresets(
        ptzServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<List<PtzRemotePreset>> {
        val body = """
            <tptz:GetPresets xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
            </tptz:GetPresets>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GET_PRESETS
        ).map { xml ->
            val regex = Regex(
                "<(?:[a-zA-Z0-9_-]+:)?Preset\\s+([^>]*)>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?Preset>",
                RegexOption.IGNORE_CASE
            )
            regex.findAll(xml).mapNotNull { m ->
                val token = OnvifDiscoveryClient.extractAttribute(m.groupValues[1], "token")
                if (token.isBlank()) return@mapNotNull null
                val name = OnvifSoapClient.extract(m.groupValues[2], "Name").ifBlank { token }
                PtzRemotePreset(token = token, name = name)
            }.toList()
        }
    }

    suspend fun getStatus(
        ptzServiceUrl: String,
        profileToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<PtzStatusReport> {
        val body = """
            <tptz:GetStatus xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
            </tptz:GetStatus>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = ptzServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_GET_STATUS
        ).map { xml ->
            val pan = Regex("PanTilt[^>]*x=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val tilt = Regex("PanTilt[^>]*y=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val zoom = Regex("Zoom[^>]*x=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val moveBlock = OnvifDiscoveryClient.extractTag(xml, "MoveStatus") ?: xml
            val move = OnvifSoapClient.extract(moveBlock, "PanTilt").ifBlank { "Sẵn sàng" }
            PtzStatusReport(pan = pan, tilt = tilt, zoom = zoom, moveStatus = move)
        }
    }

    suspend fun moveFocus(
        imagingServiceUrl: String,
        videoSourceToken: String,
        speed: Float,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <timg:Move xmlns:timg="http://www.onvif.org/ver20/imaging/wsdl"
                       xmlns:tt="http://www.onvif.org/ver10/schema">
              <timg:VideoSourceToken>${OnvifSoapClient.xmlEscape(videoSourceToken)}</timg:VideoSourceToken>
              <timg:Focus>
                <tt:Continuous>
                  <tt:Speed>${fmt(speed)}</tt:Speed>
                </tt:Continuous>
              </timg:Focus>
            </timg:Move>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = imagingServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_IMAGING_MOVE
        ).map { }
    }

    suspend fun stopFocus(
        imagingServiceUrl: String,
        videoSourceToken: String,
        username: String,
        password: String,
        certPinSha256: String? = null
    ): Result<Unit> {
        val body = """
            <timg:Stop xmlns:timg="http://www.onvif.org/ver20/imaging/wsdl">
              <timg:VideoSourceToken>${OnvifSoapClient.xmlEscape(videoSourceToken)}</timg:VideoSourceToken>
            </timg:Stop>
        """.trimIndent()
        return OnvifSoapClient.callSoap(
            url = imagingServiceUrl,
            username = username,
            password = password,
            bodyXml = body,
            certPinSha256 = certPinSha256,
            soapAction = ACTION_IMAGING_STOP
        ).map { }
    }
}
