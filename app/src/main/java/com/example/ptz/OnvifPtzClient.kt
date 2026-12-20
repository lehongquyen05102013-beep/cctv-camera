package com.example.ptz

import com.example.onvif.OnvifSoapClient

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
 * Real ONVIF PTZ SOAP 1.2 commands (ContinuousMove, Stop, Home, Presets, Status, Focus).
 * Never fakes movement on cameras lacking an ONVIF PTZ service endpoint.
 */
object OnvifPtzClient {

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
        val body = """
            <tptz:ContinuousMove xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl"
                                 xmlns:tt="http://www.onvif.org/ver10/schema">
              <tptz:ProfileToken>${OnvifSoapClient.xmlEscape(profileToken)}</tptz:ProfileToken>
              <tptz:Velocity>
                <tt:PanTilt x="${pan.coerceIn(-1f, 1f)}" y="${tilt.coerceIn(-1f, 1f)}"/>
                <tt:Zoom x="${zoom.coerceIn(-1f, 1f)}"/>
              </tptz:Velocity>
            </tptz:ContinuousMove>
        """.trimIndent()
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { }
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { }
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { }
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { }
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { xml ->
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { }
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { }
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { xml ->
            val regex = Regex(
                "<(?:[a-zA-Z0-9_-]+:)?Preset\\s+[^>]*token=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?Preset>",
                RegexOption.IGNORE_CASE
            )
            regex.findAll(xml).map { m ->
                val token = m.groupValues[1]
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
        return OnvifSoapClient.callSoap(ptzServiceUrl, username, password, body, certPinSha256).map { xml ->
            val pan = Regex("PanTilt[^>]*x=\"([^\"]+)\"").find(xml)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val tilt = Regex("PanTilt[^>]*y=\"([^\"]+)\"").find(xml)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val zoom = Regex("Zoom[^>]*x=\"([^\"]+)\"").find(xml)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val move = OnvifSoapClient.extract(xml, "PanTilt").ifBlank { "Sẵn sàng" }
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
                  <tt:Speed>${speed.coerceIn(-1f, 1f)}</tt:Speed>
                </tt:Continuous>
              </timg:Focus>
            </timg:Move>
        """.trimIndent()
        return OnvifSoapClient.callSoap(imagingServiceUrl, username, password, body, certPinSha256).map { }
    }
}
