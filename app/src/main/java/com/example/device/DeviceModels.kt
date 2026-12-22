package com.example.device

/**
 * Explicit capability status enum mandated by CCTV Camera V4.
 * Distinguishes clearly between verified support, lack of support, missing auth,
 * proprietary cloud/SDK requirements, network reachability, and unknown state.
 */
enum class CapabilityStatus(val code: String, val labelVi: String) {
    SUPPORTED("SUPPORTED", "Hỗ trợ"),
    UNSUPPORTED("UNSUPPORTED", "Không hỗ trợ"),
    UNKNOWN("UNKNOWN", "Chưa xác định"),
    REQUIRES_AUTHENTICATION("REQUIRES_AUTHENTICATION", "Cần xác thực"),
    REQUIRES_OFFICIAL_SDK("REQUIRES_OFFICIAL_SDK", "Cần SDK chính hãng"),
    REQUIRES_NETWORK_ACCESS("REQUIRES_NETWORK_ACCESS", "Cần truy cập mạng LAN");

    val isAvailable: Boolean get() = this == SUPPORTED

    companion object {
        fun fromCode(raw: String?): CapabilityStatus =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

enum class DeviceProtocol(val code: String, val labelVi: String) {
    ONVIF("ONVIF", "ONVIF SOAP"),
    RTSP("RTSP", "RTSP"),
    RTSPS("RTSPS", "RTSPS (TLS)"),
    HTTP_CGI("HTTP_CGI", "HTTP CGI"),
    VAPIX("VAPIX", "Axis VAPIX"),
    ISAPI("ISAPI", "Hikvision ISAPI"),
    DAHUA_CGI("DAHUA_CGI", "Dahua CGI"),
    SUNAPI("SUNAPI", "Hanwha SUNAPI"),
    RCP_PLUS("RCP_PLUS", "Bosch RCP+"),
    REOLINK_API("REOLINK_API", "Reolink HTTP API"),
    PANASONIC_CGI("PANASONIC_CGI", "Panasonic/i-PRO CGI"),
    MI_IO("MI_IO", "Xiaomi MIoT SDK"),
    EZVIZ_SDK("EZVIZ_SDK", "EZVIZ OpenSDK"),
    IMOU_SDK("IMOU_SDK", "Imou OpenSDK"),
    UNKNOWN("UNKNOWN", "Chưa xác định");

    companion object {
        fun fromCode(raw: String?): DeviceProtocol =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

enum class AuthMethod(val code: String, val labelVi: String) {
    NONE("NONE", "Không cần"),
    BASIC("BASIC", "HTTP Basic"),
    DIGEST_MD5("DIGEST_MD5", "HTTP Digest (MD5)"),
    DIGEST_SHA256("DIGEST_SHA256", "HTTP Digest (SHA-256)"),
    WSSE_DIGEST("WSSE_DIGEST", "ONVIF WS-Security Digest"),
    WSSE_TEXT("WSSE_TEXT", "ONVIF WS-Security Text"),
    TOKEN_AUTH("TOKEN_AUTH", "Session Token"),
    SDK_OAUTH("SDK_OAUTH", "SDK / OAuth Cloud");

    companion object {
        fun fromCode(raw: String?): AuthMethod =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: DIGEST_MD5
    }
}

enum class BrandId(
    val id: String,
    val displayName: String,
    val aliases: List<String> = emptyList()
) {
    XIAOMI("xiaomi", "Xiaomi", listOf("xiaomi", "mi home", "mijia", "chuangmi", "imilab", "mjsxj")),
    HIKVISION("hikvision", "Hikvision", listOf("hikvision", "hik", "ds-2cd", "ds-2de", "ds-2df", "hilook")),
    DAHUA("dahua", "Dahua", listOf("dahua", "ipc-hdw", "ipc-hfw", "ipc-hdbw", "sd49", "sd59", "dh-")),
    AXIS("axis", "Axis", listOf("axis", "axis communications", "vapix", "p56", "q61", "m30", "q35")),
    TAPO("tapo", "Tapo", listOf("tapo", "tp-link", "tplink")),
    EZVIZ("ezviz", "EZVIZ", listOf("ezviz", "cs-c6", "cs-c3", "cs-h8", "cs-cv")),
    IMOU("imou", "Imou", listOf("imou", "lechange", "ipc-a22", "ipc-f22", "ipc-s22", "ranger", "cruiser")),
    HONEYWELL("honeywell", "Honeywell", listOf("honeywell", "hc35", "hc60", "hdzp", "equip")),
    HANWHA("hanwha", "Hanwha", listOf("hanwha", "hanwha vision", "hanwha techwin", "wisenet", "xnp-", "qno-", "pnv-")),
    BOSCH("bosch", "Bosch", listOf("bosch", "flexidome", "autodome", "dinion", "bosch security")),
    PANASONIC("panasonic", "Panasonic / i-PRO", listOf("panasonic", "i-pro", "ipro", "wv-s", "wv-u", "wv-x")),
    REOLINK("reolink", "Reolink", listOf("reolink", "rlc-", "e1 zoom", "trackmix", "duow")),
    UNIVIEW("uniview", "Uniview", listOf("uniview", "unv", "ipc212", "ipc361", "ipc642")),
    KBVISION("kbvision", "KBVISION", listOf("kbvision", "kx-", "kh-sd", "kb-")),
    VANTECH("vantech", "Vantech", listOf("vantech", "vp-", "vtc-", "vt-")),
    SAMSUNG("samsung", "Samsung", listOf("samsung", "samsung techwin", "sno-", "snp-", "snd-")),
    GENERIC("generic", "Khác (Generic)", emptyList());

    companion object {
        fun fromId(raw: String?): BrandId {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.id == clean } ?: GENERIC
        }

        fun detectFromText(vararg hints: String): BrandId {
            val combined = hints.joinToString(" ").lowercase()
            if (combined.isBlank()) return GENERIC
            // Check exact brand matches before shorter aliases (avoid false positives on generic strings).
            val ordered = entries.filter { it != GENERIC }
            ordered.firstOrNull { brand ->
                combined.contains(brand.id) || combined.contains(brand.displayName.lowercase())
            }?.let { return it }
            return ordered.firstOrNull { brand ->
                brand.aliases.any { alias -> combined.contains(alias) }
            } ?: GENERIC
        }
    }
}

data class StreamProfileSpec(
    val name: String,
    val rtspPathTemplate: String,
    val codec: String = "H.264",
    val resolution: String = "1920x1080",
    val frameRate: Int = 25,
    val bitrateKbps: Int = 2048,
    val isMain: Boolean = true
)

data class PtzCapabilitySpec(
    val status: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val supportsPanTilt: Boolean = false,
    val supportsPresets: Boolean = false,
    val supportsHome: Boolean = false,
    val supportsContinuousMove: Boolean = false,
    val supportsAbsoluteMove: Boolean = false,
    val supportsFocus: Boolean = false,
    val supportsIris: Boolean = false,
    val supportsHardwareAutotracking: Boolean = false,
    val supportsPatrol: Boolean = false,
    val maxPresets: Int = 0,
    val protocol: DeviceProtocol = DeviceProtocol.UNKNOWN
)

data class ZoomCapabilitySpec(
    val opticalStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val opticalMaxX: Int = 0,
    val digitalStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val digitalMaxX: Int = 0,
    val motorizedVarifocal: Boolean = false
)

data class AudioCapabilitySpec(
    val audioIn: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val audioOut: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val twoWayTalk: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val codecs: List<String> = emptyList()
)

data class EventCapabilitySpec(
    val motionDetection: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val lineCrossing: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val smartAiPersonVehicle: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val tamperAlert: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val protocol: DeviceProtocol = DeviceProtocol.UNKNOWN
)

data class RecordingCapabilitySpec(
    val localSdCard: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val onvifProfileG: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val rtspClientRecording: CapabilityStatus = CapabilityStatus.SUPPORTED,
    val cloudStorage: CapabilityStatus = CapabilityStatus.UNKNOWN
)

/**
 * Serializable JSON-backed capability profile unique to a brand + model + series + firmware set.
 */
data class ModelCapabilityProfile(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val brandId: String,
    val modelId: String,
    val modelName: String,
    val series: String,
    val firmwareCompatibility: List<String> = listOf("*"),
    val supportedProtocols: List<DeviceProtocol> = listOf(DeviceProtocol.RTSP),
    val streamProfiles: List<StreamProfileSpec> = emptyList(),
    val resolution: String = "",
    val frameRate: Int = 0,
    val ptzCapability: PtzCapabilitySpec = PtzCapabilitySpec(),
    val zoomCapability: ZoomCapabilitySpec = ZoomCapabilitySpec(),
    val audioCapability: AudioCapabilitySpec = AudioCapabilitySpec(),
    val eventCapability: EventCapabilitySpec = EventCapabilitySpec(),
    val recordingCapability: RecordingCapabilitySpec = RecordingCapabilitySpec(),
    val authenticationMethod: AuthMethod = AuthMethod.DIGEST_MD5,
    val defaultRtspPort: Int = 554,
    val defaultHttpPort: Int = 80,
    val defaultOnvifPort: Int = 80,
    val onvifPath: String = "/onvif/device_service",
    val notes: String = "",
    val isGeneric: Boolean = false,
    val isUserDefined: Boolean = false
) {
    val brand: BrandId get() = BrandId.fromId(brandId)
    val mainStreamSpec: StreamProfileSpec? get() = streamProfiles.firstOrNull { it.isMain } ?: streamProfiles.firstOrNull()
    val subStreamSpec: StreamProfileSpec? get() = streamProfiles.firstOrNull { !it.isMain }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class CapabilityEntry(
    val status: CapabilityStatus,
    val detail: String = ""
)

/**
 * Runtime detection output produced by AutoModelDetector after probing an actual camera.
 */
data class DeviceCapabilityReport(
    val detectedBrand: BrandId = BrandId.GENERIC,
    val detectedBrandRaw: String = "",
    val detectedModel: String = "",
    val detectedFirmware: String = "",
    val serialNumber: String = "",
    val hardwareId: String = "",
    val serverBanner: String = "",
    val detectedProtocols: List<DeviceProtocol> = emptyList(),
    val primaryProtocol: DeviceProtocol = DeviceProtocol.UNKNOWN,
    val adapterName: String = "",
    val matchedProfile: ModelCapabilityProfile? = null,
    val isUnknownModel: Boolean = true,
    val matchConfidence: String = "Không khớp model",
    val streamCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val ptzCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val opticalZoomCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val digitalZoomCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val audioCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val eventCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val recordingCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val privacyMaskCapability: CapabilityEntry = CapabilityEntry(CapabilityStatus.UNKNOWN),
    val resolvedMainRtspUrl: String = "",
    val resolvedSubRtspUrl: String = "",
    val resolvedOnvifUrl: String = "",
    val resolvedPtzUrl: String = "",
    val resolvedImagingUrl: String = "",
    val resolvedVapixBaseUrl: String = "",
    val resolvedMainProfileToken: String = "",
    val resolvedSubProfileToken: String = "",
    val resolvedVideoSourceToken: String = "",
    val detectedAuthMethod: AuthMethod = AuthMethod.DIGEST_MD5,
    val stepsLog: List<String> = emptyList(),
    val checkedAtMs: Long = System.currentTimeMillis()
)
