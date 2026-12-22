package com.example.device

import com.example.onvif.OnvifSoapClient
import com.example.ptz.VapixPtzClient
import com.example.rtsp.RtspProbeClient
import com.example.security.UrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 10-step real Auto Model Detection Engine (CCTV Camera V4).
 *
 * 1. Detect brand
 * 2. Detect model
 * 3. Read firmware
 * 4. Identify protocol
 * 5. Check stream capability
 * 6. Check PTZ capability
 * 7. Check optical / digital zoom
 * 8. Check audio capability
 * 9. Check event capability
 * 10. Load matching Model Capability Profile (or truthful Generic Profile if unknown)
 */
object AutoModelDetector {

    suspend fun detect(
        host: String,
        rtspPort: Int,
        onvifPort: Int,
        useTls: Boolean,
        username: String,
        password: String,
        existingOnvifUrl: String = "",
        existingMainRtspUrl: String = "",
        existingVapixBaseUrl: String = "",
        certPinSha256: String? = null,
        brandHint: BrandId = BrandId.GENERIC,
        profileStore: ModelProfileStore
    ): DeviceCapabilityReport = withContext(Dispatchers.IO) {
        val steps = mutableListOf<String>()
        val cleanHost = host.trim()
        val effectiveOnvifPort = onvifPort.takeIf { it in 1..65535 } ?: if (useTls) 443 else 80
        val effectiveRtspPort = rtspPort.takeIf { it in 1..65535 } ?: if (useTls) 322 else 554
        val httpScheme = if (useTls) "https" else "http"

        if (cleanHost.isBlank()) {
            return@withContext DeviceCapabilityReport(
                streamCapability = CapabilityEntry(CapabilityStatus.REQUIRES_NETWORK_ACCESS, "Chưa nhập địa chỉ IP/DDNS"),
                stepsLog = listOf("Thiếu địa chỉ host để thực hiện nhận diện.")
            )
        }

        val probeReq = AdapterProbeRequest(
            host = cleanHost,
            httpPort = effectiveOnvifPort,
            rtspPort = effectiveRtspPort,
            onvifPort = effectiveOnvifPort,
            useTls = useTls,
            username = username,
            password = password,
            certPinSha256 = certPinSha256
        )

        var rawManufacturer = ""
        var rawModel = ""
        var rawFirmware = ""
        var serial = ""
        var hardwareId = ""
        var serverBanner = ""
        val protocols = linkedSetOf<DeviceProtocol>()
        var onvifAuthRequired = false
        var networkUnreachable = false
        var onvifMainUri = ""
        var onvifSubUri = ""
        var onvifPtzUrl = ""
        var onvifImagingUrl = ""
        var onvifMainToken = ""
        var onvifSubToken = ""
        var onvifVideoSourceToken = ""
        var onvifHasPtz = false
        var onvifPrivacyMask = false
        var onvifReachable = false

        // --- Steps 1-4 (Phase A): ONVIF inspection across primary + common vendor ports (80/2020/8000/8899) ---
        val candidateOnvifUrls = buildList {
            if (existingOnvifUrl.isNotBlank()) add(existingOnvifUrl.trim())
            add("$httpScheme://$cleanHost:$effectiveOnvifPort/onvif/device_service")
            listOf(80, 2020, 8000, 8899).forEach { p ->
                val url = "$httpScheme://$cleanHost:$p/onvif/device_service"
                if (url !in this && (existingOnvifUrl.isBlank() || p == effectiveOnvifPort)) add(url)
            }
        }.distinct().take(4)

        var resolvedOnvifUrl = existingOnvifUrl.trim()
        for (url in candidateOnvifUrls) {
            val res = OnvifSoapClient.inspectCamera(url, username, password, certPinSha256)
            if (res.error.isBlank()) {
                onvifReachable = true
                resolvedOnvifUrl = url
                protocols.add(DeviceProtocol.ONVIF)
                res.deviceInfo?.let {
                    if (it.manufacturer.isNotBlank()) rawManufacturer = it.manufacturer
                    if (it.model.isNotBlank()) rawModel = it.model
                    if (it.firmware.isNotBlank()) rawFirmware = it.firmware
                    if (it.serialNumber.isNotBlank()) serial = it.serialNumber
                    if (it.hardwareId.isNotBlank()) hardwareId = it.hardwareId
                }
                onvifMainUri = res.mainStreamUri
                onvifSubUri = res.subStreamUri
                res.capabilities?.let {
                    onvifPtzUrl = it.ptzServiceUrl
                    onvifImagingUrl = it.imagingServiceUrl
                    onvifPrivacyMask = it.supportsPrivacyMask
                }
                onvifMainToken = res.ptzProfileToken.ifBlank { res.profiles.firstOrNull()?.token.orEmpty() }
                onvifSubToken = res.profiles.firstOrNull { it.token != onvifMainToken }?.token.orEmpty()
                onvifVideoSourceToken = res.videoSourceToken
                onvifHasPtz = onvifPtzUrl.isNotBlank() || res.profiles.any { it.hasPtz }
                steps.add("ONVIF OK tại $url (${res.profiles.size} profile)")
                break
            } else {
                val low = res.error.lowercase()
                if ("401" in low || "unauthorized" in low || "not authorized" in low) {
                    onvifAuthRequired = true
                    resolvedOnvifUrl = url
                    protocols.add(DeviceProtocol.ONVIF)
                    steps.add("ONVIF tại $url yêu cầu xác thực (401).")
                    break
                } else if ("refused" in low || "timed out" in low || "unreachable" in low) {
                    networkUnreachable = true
                }
            }
        }

        // --- Steps 1-4 (Phase B): Probe native brand HTTP APIs if model/brand still incomplete ---
        val detectedBeforeCgi = if (brandHint != BrandId.GENERIC) brandHint else BrandId.detectFromText(rawManufacturer, rawModel, serverBanner, existingMainRtspUrl)
        val probeQueue: List<DeviceAdapter> = when {
            detectedBeforeCgi != BrandId.GENERIC -> listOf(AdapterRegistry.resolveForBrand(detectedBeforeCgi))
            else -> listOf(
                AdapterRegistry.axisAdapter,
                AdapterRegistry.hikvisionAdapter,
                AdapterRegistry.dahuaAdapter,
                AdapterRegistry.hanwhaAdapter,
                AdapterRegistry.reolinkAdapter,
                AdapterRegistry.panasonicAdapter
            )
        }

        var vendorProbeBest: AdapterDeviceProbeResult? = null
        var resolvedVapixBaseUrl = existingVapixBaseUrl.trim()
        for (adapter in probeQueue) {
            // Skip unnecessary slow probes when ONVIF already gave exact brand + model + firmware.
            if (rawManufacturer.isNotBlank() && rawModel.isNotBlank() && rawFirmware.isNotBlank() &&
                adapter.brandId != detectedBeforeCgi
            ) break
            val probe = adapter.probeDeviceInfo(probeReq)
            if (probe.serverBanner.isNotBlank() && serverBanner.isBlank()) {
                serverBanner = probe.serverBanner
            }
            if (probe.detectedProtocol != DeviceProtocol.UNKNOWN) {
                protocols.add(probe.detectedProtocol)
            }
            if (probe.reachable) {
                networkUnreachable = false
                if (probe.requiresAuth) onvifAuthRequired = true
                if (probe.manufacturer.isNotBlank() && rawManufacturer.isBlank()) rawManufacturer = probe.manufacturer
                if (probe.model.isNotBlank() && rawModel.isBlank()) rawModel = probe.model
                if (probe.firmware.isNotBlank() && rawFirmware.isBlank()) rawFirmware = probe.firmware
                if (probe.serialNumber.isNotBlank() && serial.isBlank()) serial = probe.serialNumber
                if (adapter.brandId == BrandId.AXIS && probe.detectedProtocol == DeviceProtocol.VAPIX && resolvedVapixBaseUrl.isBlank()) {
                    resolvedVapixBaseUrl = VapixPtzClient.buildBaseUrl(cleanHost, effectiveOnvifPort, useTls, "")
                }
                vendorProbeBest = probe
                steps.add("${adapter.adapterName}: ${probe.detail.ifBlank { "Phản hồi OK" }}")
                if (probe.model.isNotBlank() || probe.requiresAuth) break
            }
        }

        // --- Step 1: Final brand resolution ---
        val detectedBrand = when {
            rawManufacturer.isNotBlank() || rawModel.isNotBlank() || serverBanner.isNotBlank() ->
                BrandId.detectFromText(rawManufacturer, rawModel, serverBanner, existingMainRtspUrl).let {
                    if (it == BrandId.GENERIC && brandHint != BrandId.GENERIC) brandHint else it
                }
            brandHint != BrandId.GENERIC -> brandHint
            else -> BrandId.GENERIC
        }
        steps.add("1. Hãng: ${detectedBrand.displayName}${if (rawManufacturer.isNotBlank()) " ($rawManufacturer)" else ""}")
        steps.add("2. Model: ${rawModel.ifBlank { "Chưa xác định" }}")
        steps.add("3. Firmware: ${rawFirmware.ifBlank { "Chưa đọc được" }}")

        // --- Step 10 (early lookup to inform RTSP path & defaults without false matching) ---
        val strictMatch = profileStore.findStrictMatch(detectedBrand, rawModel, rawFirmware)
        val matchedProfile: ModelCapabilityProfile
        val isUnknownModel: Boolean
        val confidenceText: String
        if (strictMatch != null) {
            matchedProfile = strictMatch.first
            isUnknownModel = false
            confidenceText = strictMatch.second
        } else {
            matchedProfile = if (DeviceProtocol.ONVIF in protocols || onvifReachable) {
                profileStore.genericOnvifProfile()
            } else {
                profileStore.genericRtspProfile()
            }
            isUnknownModel = true
            confidenceText = if (rawModel.isBlank()) "Không đọc được model — dùng Generic Profile"
            else "Model '$rawModel' chưa có trong DB — dùng Generic Profile"
        }

        val adapter = AdapterRegistry.resolveForBrand(detectedBrand, onvifReachable || DeviceProtocol.ONVIF in protocols)
        val (adapterDefaultMain, adapterDefaultSub) = adapter.defaultStreamUrls(
            host = cleanHost,
            rtspPort = effectiveRtspPort,
            useTls = useTls,
            profile = if (!isUnknownModel) matchedProfile else null
        )

        // --- Step 5: Real Stream capability probe (RTSP OPTIONS) ---
        val candidateMainRtsp = when {
            onvifMainUri.isNotBlank() -> onvifMainUri
            existingMainRtspUrl.isNotBlank() -> existingMainRtspUrl.trim()
            adapterDefaultMain.isNotBlank() -> adapterDefaultMain
            else -> probeReq.rtspUrl("/stream1")
        }
        val candidateSubRtsp = when {
            onvifSubUri.isNotBlank() -> onvifSubUri
            adapterDefaultSub.isNotBlank() -> adapterDefaultSub
            else -> ""
        }

        val rtspProbe = RtspProbeClient.probe(
            UrlValidator.buildAuthenticatedRtspUrl(candidateMainRtsp, username, password),
            timeoutMs = 2800
        )
        if (rtspProbe.serverBanner.isNotBlank() && serverBanner.isBlank()) {
            serverBanner = rtspProbe.serverBanner
        }
        if (rtspProbe.reachable) {
            protocols.add(if (useTls) DeviceProtocol.RTSPS else DeviceProtocol.RTSP)
            networkUnreachable = false
        }

        val streamCap = when {
            detectedBrand == BrandId.XIAOMI && !rtspProbe.reachable ->
                CapabilityEntry(CapabilityStatus.REQUIRES_OFFICIAL_SDK, "Xiaomi yêu cầu Xiaomi Home SDK hoặc cầu nối RTSP.")
            rtspProbe.requiresAuth ->
                CapabilityEntry(CapabilityStatus.REQUIRES_AUTHENTICATION, "RTSP trả về 401 — kiểm tra tài khoản/mật khẩu.")
            rtspProbe.reachable ->
                CapabilityEntry(
                    CapabilityStatus.SUPPORTED,
                    "${rtspProbe.latencyMs} ms • ${rtspProbe.serverBanner.ifBlank { rtspProbe.mediaSummary }}"
                )
            networkUnreachable ->
                CapabilityEntry(CapabilityStatus.REQUIRES_NETWORK_ACCESS, rtspProbe.error.ifBlank { "Không kết nối được mạng tới $cleanHost:$effectiveRtspPort" })
            else ->
                CapabilityEntry(CapabilityStatus.UNKNOWN, rtspProbe.error.ifBlank { "Chưa xác minh được luồng RTSP" })
        }
        steps.add("4. Giao thức: ${protocols.joinToString(", ") { it.code }.ifBlank { "Chưa xác định" }}")
        steps.add("5. Stream: ${streamCap.status.code} (${streamCap.detail})")

        val primaryProtocol = when {
            DeviceProtocol.VAPIX in protocols -> DeviceProtocol.VAPIX
            DeviceProtocol.ISAPI in protocols -> DeviceProtocol.ISAPI
            DeviceProtocol.DAHUA_CGI in protocols -> DeviceProtocol.DAHUA_CGI
            DeviceProtocol.SUNAPI in protocols -> DeviceProtocol.SUNAPI
            DeviceProtocol.REOLINK_API in protocols -> DeviceProtocol.REOLINK_API
            DeviceProtocol.ONVIF in protocols -> DeviceProtocol.ONVIF
            DeviceProtocol.RTSPS in protocols -> DeviceProtocol.RTSPS
            DeviceProtocol.RTSP in protocols -> DeviceProtocol.RTSP
            else -> matchedProfile.supportedProtocols.firstOrNull() ?: DeviceProtocol.UNKNOWN
        }

        // --- Step 6: PTZ Capability ---
        val ptzCap = when {
            onvifHasPtz || vendorProbeBest?.ptzStatus == CapabilityStatus.SUPPORTED ->
                CapabilityEntry(CapabilityStatus.SUPPORTED, if (resolvedVapixBaseUrl.isNotBlank()) "VAPIX PTZ" else "ONVIF/Vendor PTZ")
            !isUnknownModel && matchedProfile.ptzCapability.status == CapabilityStatus.REQUIRES_OFFICIAL_SDK ->
                CapabilityEntry(CapabilityStatus.REQUIRES_OFFICIAL_SDK, "PTZ hãng này chỉ qua SDK chính hãng.")
            !isUnknownModel && matchedProfile.ptzCapability.status == CapabilityStatus.UNSUPPORTED ->
                CapabilityEntry(CapabilityStatus.UNSUPPORTED, "Model dạng cố định (Fixed), không có PTZ.")
            !isUnknownModel && matchedProfile.ptzCapability.status == CapabilityStatus.SUPPORTED ->
                CapabilityEntry(
                    if (onvifAuthRequired) CapabilityStatus.REQUIRES_AUTHENTICATION else CapabilityStatus.SUPPORTED,
                    "Theo profile ${matchedProfile.modelId}"
                )
            onvifAuthRequired -> CapabilityEntry(CapabilityStatus.REQUIRES_AUTHENTICATION, "Cần đăng nhập để kiểm tra PTZ.")
            networkUnreachable && !onvifReachable -> CapabilityEntry(CapabilityStatus.REQUIRES_NETWORK_ACCESS, "Không truy cập được thiết bị.")
            else -> CapabilityEntry(CapabilityStatus.UNKNOWN, "Chưa phát hiện dịch vụ PTZ.")
        }
        steps.add("6. PTZ: ${ptzCap.status.code}")

        // --- Step 7: Optical / Digital Zoom ---
        val opticalZoomCap = when {
            !isUnknownModel -> CapabilityEntry(
                matchedProfile.zoomCapability.opticalStatus,
                if (matchedProfile.zoomCapability.opticalMaxX > 0) "Optical ${matchedProfile.zoomCapability.opticalMaxX}x" else ""
            )
            vendorProbeBest?.opticalZoomStatus == CapabilityStatus.SUPPORTED ->
                CapabilityEntry(CapabilityStatus.SUPPORTED, "Phát hiện qua giao thức hãng")
            onvifHasPtz -> CapabilityEntry(CapabilityStatus.UNKNOWN, "Chưa xác định hệ số optical zoom (chưa khớp model)")
            else -> CapabilityEntry(CapabilityStatus.UNSUPPORTED, "Không có thông tin zoom quang học")
        }
        val digitalZoomCap = if (!isUnknownModel) {
            CapabilityEntry(
                matchedProfile.zoomCapability.digitalStatus,
                if (matchedProfile.zoomCapability.digitalMaxX > 0) "Digital ${matchedProfile.zoomCapability.digitalMaxX}x" else ""
            )
        } else {
            CapabilityEntry(CapabilityStatus.UNKNOWN, "Phụ thuộc model")
        }
        steps.add("7. Zoom: Optical=${opticalZoomCap.status.code}, Digital=${digitalZoomCap.status.code}")

        // --- Step 8: Audio Capability ---
        val audioCap = if (!isUnknownModel) {
            val a = matchedProfile.audioCapability
            val st = when {
                a.audioIn == CapabilityStatus.SUPPORTED || a.audioOut == CapabilityStatus.SUPPORTED -> CapabilityStatus.SUPPORTED
                a.audioIn == CapabilityStatus.REQUIRES_OFFICIAL_SDK -> CapabilityStatus.REQUIRES_OFFICIAL_SDK
                a.audioIn == CapabilityStatus.UNSUPPORTED && a.audioOut == CapabilityStatus.UNSUPPORTED -> CapabilityStatus.UNSUPPORTED
                else -> CapabilityStatus.UNKNOWN
            }
            CapabilityEntry(st, a.codecs.joinToString("/"))
        } else {
            CapabilityEntry(CapabilityStatus.UNKNOWN, "Chưa có thông tin audio cho model này")
        }
        steps.add("8. Audio: ${audioCap.status.code}")

        // --- Step 9: Event Capability ---
        val eventCap = when {
            !isUnknownModel -> {
                val e = matchedProfile.eventCapability
                val st = when {
                    e.motionDetection == CapabilityStatus.SUPPORTED || e.smartAiPersonVehicle == CapabilityStatus.SUPPORTED ->
                        CapabilityStatus.SUPPORTED
                    e.motionDetection == CapabilityStatus.REQUIRES_OFFICIAL_SDK -> CapabilityStatus.REQUIRES_OFFICIAL_SDK
                    e.motionDetection == CapabilityStatus.UNSUPPORTED -> CapabilityStatus.UNSUPPORTED
                    else -> CapabilityStatus.UNKNOWN
                }
                CapabilityEntry(st, e.protocol.labelVi)
            }
            vendorProbeBest?.eventStatus == CapabilityStatus.SUPPORTED ->
                CapabilityEntry(CapabilityStatus.SUPPORTED, primaryProtocol.labelVi)
            detectedBrand in setOf(BrandId.XIAOMI, BrandId.EZVIZ, BrandId.IMOU) ->
                CapabilityEntry(CapabilityStatus.REQUIRES_OFFICIAL_SDK, "Sự kiện đẩy cần SDK hãng")
            else -> CapabilityEntry(CapabilityStatus.UNKNOWN, "Chưa xác minh sự kiện")
        }
        steps.add("9. Sự kiện: ${eventCap.status.code}")

        val recCap = if (!isUnknownModel) {
            CapabilityEntry(matchedProfile.recordingCapability.rtspClientRecording, "Ghi hình cục bộ VMS")
        } else {
            CapabilityEntry(
                if (streamCap.status.isAvailable) CapabilityStatus.SUPPORTED else CapabilityStatus.UNKNOWN,
                "Ghi hình từ luồng RTSP"
            )
        }
        val privacyCap = CapabilityEntry(
            status = if (onvifPrivacyMask) CapabilityStatus.SUPPORTED else CapabilityStatus.UNKNOWN,
            detail = if (onvifPrivacyMask) "ONVIF PrivacyMask" else "Chưa xác nhận"
        )
        steps.add("10. Profile: ${matchedProfile.modelId} ($confidenceText)")

        val authMethod = when {
            DeviceProtocol.VAPIX in protocols && !isUnknownModel -> matchedProfile.authenticationMethod
            DeviceProtocol.ONVIF in protocols && isUnknownModel -> AuthMethod.WSSE_DIGEST
            else -> matchedProfile.authenticationMethod
        }

        DeviceCapabilityReport(
            detectedBrand = detectedBrand,
            detectedBrandRaw = rawManufacturer,
            detectedModel = rawModel,
            detectedFirmware = rawFirmware,
            serialNumber = serial,
            hardwareId = hardwareId,
            serverBanner = serverBanner,
            detectedProtocols = protocols.toList(),
            primaryProtocol = primaryProtocol,
            adapterName = adapter.adapterName,
            matchedProfile = matchedProfile,
            isUnknownModel = isUnknownModel,
            matchConfidence = confidenceText,
            streamCapability = streamCap,
            ptzCapability = ptzCap,
            opticalZoomCapability = opticalZoomCap,
            digitalZoomCapability = digitalZoomCap,
            audioCapability = audioCap,
            eventCapability = eventCap,
            recordingCapability = recCap,
            privacyMaskCapability = privacyCap,
            resolvedMainRtspUrl = candidateMainRtsp,
            resolvedSubRtspUrl = candidateSubRtsp,
            resolvedOnvifUrl = resolvedOnvifUrl,
            resolvedPtzUrl = onvifPtzUrl,
            resolvedImagingUrl = onvifImagingUrl,
            resolvedVapixBaseUrl = resolvedVapixBaseUrl,
            resolvedMainProfileToken = onvifMainToken,
            resolvedSubProfileToken = onvifSubToken,
            resolvedVideoSourceToken = onvifVideoSourceToken,
            detectedAuthMethod = authMethod,
            stepsLog = steps
        )
    }
}

/**
 * Compact JSON codec for persisting a camera's detected capability statuses inside Room (`capabilitiesJson`).
 */
object CapabilityReportCodec {
    fun encode(report: DeviceCapabilityReport): String = JSONObject().apply {
        put("brand", report.detectedBrand.id)
        put("adapter", report.adapterName)
        put("primaryProtocol", report.primaryProtocol.code)
        put("isUnknownModel", report.isUnknownModel)
        put("confidence", report.matchConfidence)
        put("protocols", JSONArray(report.detectedProtocols.map { it.code }))
        put("stream", encodeEntry(report.streamCapability))
        put("ptz", encodeEntry(report.ptzCapability))
        put("opticalZoom", encodeEntry(report.opticalZoomCapability))
        put("digitalZoom", encodeEntry(report.digitalZoomCapability))
        put("audio", encodeEntry(report.audioCapability))
        put("event", encodeEntry(report.eventCapability))
        put("recording", encodeEntry(report.recordingCapability))
        put("privacyMask", encodeEntry(report.privacyMaskCapability))
        put("checkedAtMs", report.checkedAtMs)
    }.toString()

    fun decodeSummary(json: String?): Map<String, CapabilityEntry> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            mapOf(
                "stream" to decodeEntry(obj.optJSONObject("stream")),
                "ptz" to decodeEntry(obj.optJSONObject("ptz")),
                "opticalZoom" to decodeEntry(obj.optJSONObject("opticalZoom")),
                "digitalZoom" to decodeEntry(obj.optJSONObject("digitalZoom")),
                "audio" to decodeEntry(obj.optJSONObject("audio")),
                "event" to decodeEntry(obj.optJSONObject("event")),
                "recording" to decodeEntry(obj.optJSONObject("recording")),
                "privacyMask" to decodeEntry(obj.optJSONObject("privacyMask"))
            )
        }.getOrDefault(emptyMap())
    }

    private fun encodeEntry(entry: CapabilityEntry) = JSONObject().apply {
        put("status", entry.status.code)
        put("detail", entry.detail)
    }

    private fun decodeEntry(obj: JSONObject?): CapabilityEntry = CapabilityEntry(
        status = CapabilityStatus.fromCode(obj?.optString("status")),
        detail = obj?.optString("detail").orEmpty()
    )
}
