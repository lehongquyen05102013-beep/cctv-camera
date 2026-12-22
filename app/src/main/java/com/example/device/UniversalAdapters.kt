package com.example.device

import com.example.camera.CameraDevice
import com.example.ptz.OnvifPtzClient
import com.example.ptz.PtzRemotePreset
import com.example.ptz.PtzStatusReport
import com.example.rtsp.RtspProbeClient
import com.example.security.UrlValidator

data class AdapterProbeRequest(
    val host: String,
    val httpPort: Int = 80,
    val rtspPort: Int = 554,
    val onvifPort: Int = 80,
    val useTls: Boolean = false,
    val username: String = "",
    val password: String = "",
    val certPinSha256: String? = null
) {
    val httpBaseUrl: String
        get() {
            val scheme = if (useTls) "https" else "http"
            val effectivePort = if (httpPort > 0) httpPort else if (useTls) 443 else 80
            return "$scheme://$host:$effectivePort"
        }

    fun rtspUrl(path: String): String {
        val scheme = if (useTls) "rtsps" else "rtsp"
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val effectivePort = if (rtspPort > 0) rtspPort else if (useTls) 322 else 554
        return "$scheme://$host:$effectivePort$cleanPath"
    }
}

data class AdapterDeviceProbeResult(
    val reachable: Boolean = false,
    val requiresAuth: Boolean = false,
    val manufacturer: String = "",
    val model: String = "",
    val firmware: String = "",
    val serialNumber: String = "",
    val serverBanner: String = "",
    val detectedProtocol: DeviceProtocol = DeviceProtocol.UNKNOWN,
    val ptzStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val opticalZoomStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val audioStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val eventStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val detail: String = ""
)

/**
 * Independent protocol/brand adapter contract for CCTV Camera V4.
 * Each adapter implements ONLY features genuinely supported by its protocol or SDK.
 */
interface DeviceAdapter {
    val brandId: BrandId
    val adapterName: String
    val supportedProtocols: List<DeviceProtocol>

    suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult =
        AdapterDeviceProbeResult(detail = "$adapterName không hỗ trợ đọc thông tin HTTP riêng.")

    fun defaultStreamUrls(
        host: String,
        rtspPort: Int,
        useTls: Boolean,
        profile: ModelCapabilityProfile?
    ): Pair<String, String> {
        val scheme = if (useTls) "rtsps" else "rtsp"
        val port = if (rtspPort > 0) rtspPort else if (useTls) 322 else 554
        val mainPath = profile?.mainStreamSpec?.rtspPathTemplate.orEmpty()
        val subPath = profile?.subStreamSpec?.rtspPathTemplate.orEmpty()
        val main = if (mainPath.isNotBlank()) "$scheme://$host:$port${if (mainPath.startsWith("/")) mainPath else "/$mainPath"}" else ""
        val sub = if (subPath.isNotBlank()) "$scheme://$host:$port${if (subPath.startsWith("/")) subPath else "/$subPath"}" else ""
        return main to sub
    }

    suspend fun movePtz(
        device: CameraDevice,
        pan: Float,
        tilt: Float,
        zoom: Float
    ): Result<String> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ điều khiển PTZ trực tiếp cho thiết bị này.")
    )

    suspend fun stopPtz(device: CameraDevice): Result<String> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ lệnh dừng PTZ.")
    )

    suspend fun gotoHome(device: CameraDevice): Result<String> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ về vị trí Home.")
    )

    suspend fun gotoPreset(device: CameraDevice, token: String): Result<String> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ gọi preset.")
    )

    suspend fun setPreset(device: CameraDevice, name: String): Result<String> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ lưu preset.")
    )

    suspend fun getPresets(device: CameraDevice): Result<List<PtzRemotePreset>> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ đọc danh sách preset.")
    )

    suspend fun getPtzStatus(device: CameraDevice): Result<PtzStatusReport> = Result.failure(
        UnsupportedOperationException("$adapterName chưa hỗ trợ đọc trạng thái PTZ.")
    )
}

/**
 * Shared ONVIF Profile S/T PTZ execution helper so ONVIF-compatible brand adapters reuse real SOAP calls.
 */
internal object SharedOnvifPtzDelegate {
    suspend fun move(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL hoặc profile token."))
        }
        return OnvifPtzClient.continuousMove(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            username = device.username,
            password = device.passwordPlain,
            pan = pan,
            tilt = tilt,
            zoom = zoom,
            certPinSha256 = device.certPinSha256
        ).map { "ONVIF PTZ" }
    }

    suspend fun stop(device: CameraDevice): Result<String> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL."))
        }
        return OnvifPtzClient.stop(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            username = device.username,
            password = device.passwordPlain,
            certPinSha256 = device.certPinSha256
        ).map { "ONVIF PTZ" }
    }

    suspend fun home(device: CameraDevice): Result<String> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL."))
        }
        return OnvifPtzClient.gotoHome(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            username = device.username,
            password = device.passwordPlain,
            certPinSha256 = device.certPinSha256
        ).map { "ONVIF PTZ" }
    }

    suspend fun gotoPreset(device: CameraDevice, token: String): Result<String> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL."))
        }
        return OnvifPtzClient.gotoPreset(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            presetToken = token,
            username = device.username,
            password = device.passwordPlain,
            certPinSha256 = device.certPinSha256
        ).map { "ONVIF PTZ" }
    }

    suspend fun setPreset(device: CameraDevice, name: String): Result<String> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL."))
        }
        return OnvifPtzClient.setPreset(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            presetName = name,
            username = device.username,
            password = device.passwordPlain,
            certPinSha256 = device.certPinSha256
        )
    }

    suspend fun getPresets(device: CameraDevice): Result<List<PtzRemotePreset>> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL."))
        }
        return OnvifPtzClient.getPresets(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            username = device.username,
            password = device.passwordPlain,
            certPinSha256 = device.certPinSha256
        )
    }

    suspend fun getStatus(device: CameraDevice): Result<PtzStatusReport> {
        if (device.ptzServiceUrl.isBlank() || device.mainProfileToken.isBlank()) {
            return Result.failure(IllegalStateException("Thiếu ONVIF PTZ service URL."))
        }
        return OnvifPtzClient.getStatus(
            ptzServiceUrl = device.ptzServiceUrl,
            profileToken = device.mainProfileToken,
            username = device.username,
            password = device.passwordPlain,
            certPinSha256 = device.certPinSha256
        )
    }
}

class GenericOnvifAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.GENERIC
    override val adapterName: String = "Generic ONVIF Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}

class GenericRtspAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.GENERIC
    override val adapterName: String = "Generic RTSP Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.RTSP, DeviceProtocol.RTSPS)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val url = UrlValidator.buildAuthenticatedRtspUrl(req.rtspUrl("/stream1"), req.username, req.password)
        val probe = RtspProbeClient.probe(url, timeoutMs = 2500)
        return AdapterDeviceProbeResult(
            reachable = probe.reachable,
            requiresAuth = probe.requiresAuth,
            serverBanner = probe.serverBanner,
            detectedProtocol = if (req.useTls) DeviceProtocol.RTSPS else DeviceProtocol.RTSP,
            ptzStatus = CapabilityStatus.UNSUPPORTED,
            opticalZoomStatus = CapabilityStatus.UNSUPPORTED,
            audioStatus = CapabilityStatus.UNKNOWN,
            eventStatus = CapabilityStatus.UNSUPPORTED,
            detail = probe.error.ifBlank { probe.mediaSummary }
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> =
        Result.failure(UnsupportedOperationException("Luồng RTSP thuần không hỗ trợ điều khiển PTZ."))
}

/**
 * Registry exposing all independent brand/protocol adapters required by V4.
 */
object AdapterRegistry {
    val xiaomiAdapter = XiaomiAdapter()
    val hikvisionAdapter = HikvisionAdapter()
    val dahuaAdapter = DahuaAdapter()
    val axisAdapter = AxisAdapter()
    val tapoAdapter = TapoAdapter()
    val ezvizAdapter = EzvizAdapter()
    val imouAdapter = ImouAdapter()
    val honeywellAdapter = HoneywellAdapter()
    val hanwhaAdapter = HanwhaAdapter()
    val boschAdapter = BoschAdapter()
    val panasonicAdapter = PanasonicAdapter()
    val reolinkAdapter = ReolinkAdapter()
    val genericOnvifAdapter = GenericOnvifAdapter()
    val genericRtspAdapter = GenericRtspAdapter()

    val allAdapters: List<DeviceAdapter> = listOf(
        xiaomiAdapter,
        hikvisionAdapter,
        dahuaAdapter,
        axisAdapter,
        tapoAdapter,
        ezvizAdapter,
        imouAdapter,
        honeywellAdapter,
        hanwhaAdapter,
        boschAdapter,
        panasonicAdapter,
        reolinkAdapter,
        genericOnvifAdapter,
        genericRtspAdapter
    )

    fun resolveForBrand(brand: BrandId, supportsOnvif: Boolean = true): DeviceAdapter = when (brand) {
        BrandId.XIAOMI -> xiaomiAdapter
        BrandId.HIKVISION -> hikvisionAdapter
        BrandId.DAHUA, BrandId.KBVISION -> dahuaAdapter
        BrandId.AXIS -> axisAdapter
        BrandId.TAPO -> tapoAdapter
        BrandId.EZVIZ -> ezvizAdapter
        BrandId.IMOU -> imouAdapter
        BrandId.HONEYWELL -> honeywellAdapter
        BrandId.HANWHA, BrandId.SAMSUNG -> hanwhaAdapter
        BrandId.BOSCH -> boschAdapter
        BrandId.PANASONIC -> panasonicAdapter
        BrandId.REOLINK -> reolinkAdapter
        BrandId.UNIVIEW, BrandId.VANTECH, BrandId.GENERIC ->
            if (supportsOnvif) genericOnvifAdapter else genericRtspAdapter
    }

    fun resolveForDevice(device: CameraDevice): DeviceAdapter {
        val brand = if (device.brandId.isNotBlank()) {
            BrandId.fromId(device.brandId)
        } else {
            BrandId.detectFromText(device.manufacturer, device.model, device.serverBanner, device.mainStreamUrl)
        }
        return resolveForBrand(brand, device.supportsOnvif || device.onvifServiceUrl.isNotBlank())
    }
}
