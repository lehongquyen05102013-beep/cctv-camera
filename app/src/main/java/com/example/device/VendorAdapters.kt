package com.example.device

import com.example.camera.CameraDevice
import com.example.onvif.OnvifDiscoveryClient
import com.example.ptz.VapixPtzClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale

class XiaomiAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.XIAOMI
    override val adapterName: String = "Xiaomi Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.MI_IO, DeviceProtocol.RTSP)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult =
        AdapterDeviceProbeResult(
            reachable = false,
            manufacturer = "Xiaomi",
            detectedProtocol = DeviceProtocol.MI_IO,
            ptzStatus = CapabilityStatus.REQUIRES_OFFICIAL_SDK,
            opticalZoomStatus = CapabilityStatus.UNSUPPORTED,
            audioStatus = CapabilityStatus.REQUIRES_OFFICIAL_SDK,
            eventStatus = CapabilityStatus.REQUIRES_OFFICIAL_SDK,
            detail = "Camera Xiaomi/MIoT không mở API cục bộ chuẩn; cần Xiaomi Home SDK hoặc cầu nối RTSP."
        )

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> =
        Result.failure(UnsupportedOperationException("Điều khiển PTZ Xiaomi yêu cầu Xiaomi Home SDK chính hãng."))
}

class HikvisionAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.HIKVISION
    override val adapterName: String = "Hikvision Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.ISAPI, DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val url = "${req.httpBaseUrl}/ISAPI/System/deviceInfo"
        val res = VendorHttpClient.get(url, req.username, req.password, req.certPinSha256)
            .getOrElse { return AdapterDeviceProbeResult(detail = it.message.orEmpty()) }
        if (res.requiresAuth) {
            return AdapterDeviceProbeResult(
                reachable = true,
                requiresAuth = true,
                manufacturer = "Hikvision",
                serverBanner = res.serverBanner,
                detectedProtocol = DeviceProtocol.ISAPI,
                detail = "ISAPI phản hồi 401 — cần tài khoản/mật khẩu."
            )
        }
        if (!res.isSuccess || !res.body.contains("DeviceInfo", ignoreCase = true)) {
            return AdapterDeviceProbeResult(
                reachable = res.code in 200..499,
                serverBanner = res.serverBanner,
                detail = "ISAPI HTTP ${res.code}"
            )
        }
        val model = OnvifDiscoveryClient.extractTag(res.body, "model").orEmpty()
        val fw = OnvifDiscoveryClient.extractTag(res.body, "firmwareVersion").orEmpty()
        val serial = OnvifDiscoveryClient.extractTag(res.body, "serialNumber").orEmpty()
        val devType = OnvifDiscoveryClient.extractTag(res.body, "deviceType").orEmpty()
        val ptzCap = if (model.contains("DS-2DE", true) || model.contains("DS-2DF", true) || devType.contains("PTZ", true)) {
            CapabilityStatus.SUPPORTED
        } else {
            CapabilityStatus.UNKNOWN
        }
        return AdapterDeviceProbeResult(
            reachable = true,
            manufacturer = "Hikvision",
            model = model,
            firmware = fw,
            serialNumber = serial,
            serverBanner = res.serverBanner,
            detectedProtocol = DeviceProtocol.ISAPI,
            ptzStatus = ptzCap,
            eventStatus = CapabilityStatus.SUPPORTED,
            detail = "ISAPI OK • $model"
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> {
        if (device.username.isNotBlank() && device.passwordPlain.isNotBlank()) {
            val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, "")
            val p = (pan * 100).toInt().coerceIn(-100, 100)
            val t = (tilt * 100).toInt().coerceIn(-100, 100)
            val z = (zoom * 100).toInt().coerceIn(-100, 100)
            val xml = """<PTZData><pan>$p</pan><tilt>$t</tilt><zoom>$z</zoom></PTZData>"""
            val res = VendorHttpClient.request(
                method = "PUT",
                url = "$base/ISAPI/PTZCtrl/channels/1/continuous",
                body = xml.toRequestBody("application/xml".toMediaType()),
                username = device.username,
                password = device.passwordPlain,
                certPinSha256 = device.certPinSha256
            )
            if (res.getOrNull()?.isSuccess == true) return Result.success("Hikvision ISAPI")
        }
        return SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)
    }

    override suspend fun stopPtz(device: CameraDevice): Result<String> {
        val isapiStop = movePtz(device, 0f, 0f, 0f)
        return if (isapiStop.isSuccess) isapiStop else SharedOnvifPtzDelegate.stop(device)
    }

    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}

class DahuaAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.DAHUA
    override val adapterName: String = "Dahua CGI Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.DAHUA_CGI, DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val url = "${req.httpBaseUrl}/cgi-bin/magicBox.cgi?action=getSystemInfo"
        val res = VendorHttpClient.get(url, req.username, req.password, req.certPinSha256)
            .getOrElse { return AdapterDeviceProbeResult(detail = it.message.orEmpty()) }
        if (res.requiresAuth) {
            return AdapterDeviceProbeResult(
                reachable = true,
                requiresAuth = true,
                manufacturer = "Dahua",
                serverBanner = res.serverBanner,
                detectedProtocol = DeviceProtocol.DAHUA_CGI,
                detail = "Dahua CGI phản hồi 401 — cần xác thực."
            )
        }
        if (!res.isSuccess || !res.body.contains("deviceType", ignoreCase = true)) {
            return AdapterDeviceProbeResult(reachable = res.code in 200..499, serverBanner = res.serverBanner)
        }
        val kv = parseKeyValues(res.body)
        val model = kv["devicetype"].orEmpty().ifBlank { kv["hardwareversion"].orEmpty() }
        val serial = kv["serialnumber"].orEmpty()
        val fwRes = VendorHttpClient.get(
            "${req.httpBaseUrl}/cgi-bin/magicBox.cgi?action=getSoftwareVersion",
            req.username, req.password, req.certPinSha256
        ).getOrNull()
        val fw = fwRes?.body?.let { parseKeyValues(it)["version"] }.orEmpty()
        return AdapterDeviceProbeResult(
            reachable = true,
            manufacturer = if (model.startsWith("KX-", true) || model.startsWith("KH-", true)) "KBVISION" else "Dahua",
            model = model,
            firmware = fw,
            serialNumber = serial,
            serverBanner = res.serverBanner,
            detectedProtocol = DeviceProtocol.DAHUA_CGI,
            eventStatus = CapabilityStatus.SUPPORTED,
            detail = "Dahua CGI OK • $model"
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> {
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
            else -> return stopPtz(device)
        }
        val speed = (maxOf(kotlin.math.abs(pan), kotlin.math.abs(tilt), kotlin.math.abs(zoom)) * 8)
            .toInt().coerceIn(1, 8)
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, "")
        val res = VendorHttpClient.get(
            "$base/cgi-bin/ptz.cgi?action=start&channel=1&code=$code&arg1=0&arg2=$speed&arg3=0",
            device.username, device.passwordPlain, device.certPinSha256
        )
        if (res.getOrNull()?.isSuccess == true) return Result.success("Dahua CGI")
        return SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)
    }

    override suspend fun stopPtz(device: CameraDevice): Result<String> {
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, "")
        val res = VendorHttpClient.get(
            "$base/cgi-bin/ptz.cgi?action=stop&channel=1&code=Up&arg1=0&arg2=1&arg3=0",
            device.username, device.passwordPlain, device.certPinSha256
        )
        if (res.getOrNull()?.isSuccess == true) return Result.success("Dahua CGI")
        return SharedOnvifPtzDelegate.stop(device)
    }

    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)

    private fun parseKeyValues(text: String): Map<String, String> =
        text.lines().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.substring(0, idx).trim().lowercase(Locale.US) to line.substring(idx + 1).trim()
        }.toMap()
}

class AxisAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.AXIS
    override val adapterName: String = "Axis VAPIX Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.VAPIX, DeviceProtocol.ONVIF, DeviceProtocol.RTSP, DeviceProtocol.RTSPS)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val base = req.httpBaseUrl
        val probe = VapixPtzClient.probeVapix(base, req.username, req.password, req.certPinSha256)
        val paramRes = VendorHttpClient.get(
            "$base/axis-cgi/param.cgi?action=list&group=Brand,Properties.Firmware",
            req.username, req.password, req.certPinSha256
        ).getOrNull()
        val kv = paramRes?.body.orEmpty().lines().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
        }.toMap()
        val prodNbr = kv["root.Brand.ProdNbr"].orEmpty()
        val fw = kv["root.Properties.Firmware.Version"].orEmpty()
        val isAuth = paramRes?.requiresAuth == true || probe.exceptionOrNull()?.message?.contains("401") == true
        return AdapterDeviceProbeResult(
            reachable = probe.isSuccess || paramRes?.code in 200..499,
            requiresAuth = isAuth,
            manufacturer = if (probe.isSuccess || prodNbr.isNotBlank()) "Axis" else "",
            model = prodNbr,
            firmware = fw,
            serverBanner = paramRes?.serverBanner.orEmpty(),
            detectedProtocol = if (probe.isSuccess) DeviceProtocol.VAPIX else DeviceProtocol.UNKNOWN,
            ptzStatus = if (probe.isSuccess) CapabilityStatus.SUPPORTED else if (isAuth) CapabilityStatus.REQUIRES_AUTHENTICATION else CapabilityStatus.UNKNOWN,
            opticalZoomStatus = if (probe.isSuccess) CapabilityStatus.SUPPORTED else CapabilityStatus.UNKNOWN,
            eventStatus = if (probe.isSuccess || prodNbr.isNotBlank()) CapabilityStatus.SUPPORTED else CapabilityStatus.UNKNOWN,
            detail = probe.getOrElse { it.message.orEmpty() }
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> {
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, device.vapixBaseUrl)
        val res = VapixPtzClient.continuousMove(base, device.vapixChannel, pan, tilt, zoom, device.username, device.passwordPlain, device.certPinSha256)
        return if (res.isSuccess) Result.success("Axis VAPIX") else SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)
    }

    override suspend fun stopPtz(device: CameraDevice): Result<String> {
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, device.vapixBaseUrl)
        val res = VapixPtzClient.stop(base, device.vapixChannel, device.username, device.passwordPlain, device.certPinSha256)
        return if (res.isSuccess) Result.success("Axis VAPIX") else SharedOnvifPtzDelegate.stop(device)
    }

    override suspend fun gotoHome(device: CameraDevice): Result<String> {
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, device.vapixBaseUrl)
        return VapixPtzClient.gotoHome(base, device.vapixChannel, device.username, device.passwordPlain, device.certPinSha256).map { "Axis VAPIX" }
    }

    override suspend fun gotoPreset(device: CameraDevice, token: String): Result<String> {
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, device.vapixBaseUrl)
        return VapixPtzClient.gotoPreset(base, device.vapixChannel, token, device.username, device.passwordPlain, device.certPinSha256).map { "Axis VAPIX" }
    }

    override suspend fun setPreset(device: CameraDevice, name: String): Result<String> {
        val base = VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, device.vapixBaseUrl)
        return VapixPtzClient.setPreset(base, device.vapixChannel, name, device.username, device.passwordPlain, device.certPinSha256)
    }

    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)

    override suspend fun getPtzStatus(device: CameraDevice) =
        VapixPtzClient.getStatus(
            VapixPtzClient.buildBaseUrl(device.host, device.onvifPort, device.useTls, device.vapixBaseUrl),
            device.vapixChannel, device.username, device.passwordPlain, device.certPinSha256
        )
}

class TapoAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.TAPO
    override val adapterName: String = "Tapo Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, 0f) // Tapo consumer cams do not support optical zoom.

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}

class EzvizAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.EZVIZ
    override val adapterName: String = "EZVIZ Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.RTSP, DeviceProtocol.EZVIZ_SDK)

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float): Result<String> =
        Result.failure(UnsupportedOperationException("PTZ/Sự kiện EZVIZ yêu cầu EZVIZ OpenSDK chính hãng (RTSP cục bộ chỉ phát hình)."))
}

class ImouAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.IMOU
    override val adapterName: String = "Imou Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.ONVIF, DeviceProtocol.RTSP, DeviceProtocol.IMOU_SDK)

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, 0f)

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
}

class HoneywellAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.HONEYWELL
    override val adapterName: String = "Honeywell Adapter"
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

class HanwhaAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.HANWHA
    override val adapterName: String = "Hanwha SUNAPI Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.SUNAPI, DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val url = "${req.httpBaseUrl}/stw-cgi/system.cgi?msubmenu=deviceinfo&action=view"
        val res = VendorHttpClient.get(url, req.username, req.password, req.certPinSha256)
            .getOrElse { return AdapterDeviceProbeResult(detail = it.message.orEmpty()) }
        if (res.requiresAuth) {
            return AdapterDeviceProbeResult(reachable = true, requiresAuth = true, manufacturer = "Hanwha", detectedProtocol = DeviceProtocol.SUNAPI, detail = "SUNAPI 401")
        }
        if (!res.isSuccess || !res.body.contains("Model", ignoreCase = true)) {
            return AdapterDeviceProbeResult(reachable = res.code in 200..499, serverBanner = res.serverBanner)
        }
        val kv = res.body.lines().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.substring(0, idx).trim().lowercase(Locale.US) to line.substring(idx + 1).trim()
        }.toMap()
        return AdapterDeviceProbeResult(
            reachable = true,
            manufacturer = "Hanwha",
            model = kv["model"].orEmpty(),
            firmware = kv["firmwareversion"].orEmpty(),
            serialNumber = kv["serialnumber"].orEmpty(),
            serverBanner = res.serverBanner,
            detectedProtocol = DeviceProtocol.SUNAPI,
            eventStatus = CapabilityStatus.SUPPORTED,
            detail = "SUNAPI OK • ${kv["model"].orEmpty()}"
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}

class BoschAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.BOSCH
    override val adapterName: String = "Bosch Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.ONVIF, DeviceProtocol.RTSP, DeviceProtocol.RCP_PLUS)

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}

class PanasonicAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.PANASONIC
    override val adapterName: String = "Panasonic / i-PRO Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.PANASONIC_CGI, DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val res = VendorHttpClient.get("${req.httpBaseUrl}/cgi-bin/getinfo?FILE=1", req.username, req.password, req.certPinSha256)
            .getOrElse { return AdapterDeviceProbeResult(detail = it.message.orEmpty()) }
        if (res.requiresAuth) {
            return AdapterDeviceProbeResult(reachable = true, requiresAuth = true, manufacturer = "Panasonic / i-PRO", detectedProtocol = DeviceProtocol.PANASONIC_CGI)
        }
        val model = Regex("NAME=([^\\r\\n]+)", RegexOption.IGNORE_CASE).find(res.body)?.groupValues?.getOrNull(1).orEmpty().trim()
        val fw = Regex("VERSION=([^\\r\\n]+)", RegexOption.IGNORE_CASE).find(res.body)?.groupValues?.getOrNull(1).orEmpty().trim()
        return AdapterDeviceProbeResult(
            reachable = res.isSuccess,
            manufacturer = if (model.isNotBlank()) "Panasonic / i-PRO" else "",
            model = model,
            firmware = fw,
            serverBanner = res.serverBanner,
            detectedProtocol = if (model.isNotBlank()) DeviceProtocol.PANASONIC_CGI else DeviceProtocol.UNKNOWN,
            detail = if (model.isNotBlank()) "i-PRO CGI OK • $model" else "HTTP ${res.code}"
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}

class ReolinkAdapter : DeviceAdapter {
    override val brandId: BrandId = BrandId.REOLINK
    override val adapterName: String = "Reolink Adapter"
    override val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.REOLINK_API, DeviceProtocol.ONVIF, DeviceProtocol.RTSP)

    override suspend fun probeDeviceInfo(req: AdapterProbeRequest): AdapterDeviceProbeResult {
        val url = "${req.httpBaseUrl}/cgi-bin/api.cgi?cmd=GetDevInfo&user=${java.net.URLEncoder.encode(req.username, "UTF-8")}&password=${java.net.URLEncoder.encode(req.password, "UTF-8")}"
        val res = VendorHttpClient.get(url, "", "", req.certPinSha256)
            .getOrElse { return AdapterDeviceProbeResult(detail = it.message.orEmpty()) }
        if (!res.isSuccess || !res.body.contains("DevInfo", ignoreCase = true)) {
            return AdapterDeviceProbeResult(reachable = res.code in 200..499, serverBanner = res.serverBanner)
        }
        val info = runCatching {
            org.json.JSONArray(res.body).optJSONObject(0)?.optJSONObject("value")?.optJSONObject("DevInfo")
        }.getOrNull() ?: return AdapterDeviceProbeResult(reachable = true, serverBanner = res.serverBanner)
        val model = info.optString("model").trim()
        val fw = info.optString("firmVer").trim()
        val serial = info.optString("serial").trim()
        return AdapterDeviceProbeResult(
            reachable = true,
            manufacturer = "Reolink",
            model = model,
            firmware = fw,
            serialNumber = serial,
            serverBanner = res.serverBanner,
            detectedProtocol = DeviceProtocol.REOLINK_API,
            eventStatus = CapabilityStatus.SUPPORTED,
            detail = "Reolink API OK • $model"
        )
    }

    override suspend fun movePtz(device: CameraDevice, pan: Float, tilt: Float, zoom: Float) =
        SharedOnvifPtzDelegate.move(device, pan, tilt, zoom)

    override suspend fun stopPtz(device: CameraDevice) = SharedOnvifPtzDelegate.stop(device)
    override suspend fun gotoHome(device: CameraDevice) = SharedOnvifPtzDelegate.home(device)
    override suspend fun gotoPreset(device: CameraDevice, token: String) = SharedOnvifPtzDelegate.gotoPreset(device, token)
    override suspend fun setPreset(device: CameraDevice, name: String) = SharedOnvifPtzDelegate.setPreset(device, name)
    override suspend fun getPresets(device: CameraDevice) = SharedOnvifPtzDelegate.getPresets(device)
    override suspend fun getPtzStatus(device: CameraDevice) = SharedOnvifPtzDelegate.getStatus(device)
}
