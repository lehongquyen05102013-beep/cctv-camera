package com.example.device

import org.json.JSONArray
import org.json.JSONObject

data class ProfileValidationIssue(
    val profileIndex: Int,
    val modelId: String,
    val message: String
)

data class ProfileValidationReport(
    val validProfiles: List<ModelCapabilityProfile>,
    val issues: List<ProfileValidationIssue>
)

/**
 * Strict JSON schema validator & serializer for CCTV Camera V4 Model Capability Profiles.
 * Accepts both standalone profile objects and database bundle JSON files.
 * Never depends on a remote server.
 */
object ModelProfileSchema {
    private val MODEL_ID_REGEX = Regex("^[a-zA-Z0-9._\\-]{2,80}$")
    private val BRAND_ID_REGEX = Regex("^[a-z0-9_\\-]{2,40}$")
    private val RESOLUTION_REGEX = Regex("^\\d{2,5}[x×]\\d{2,5}$")

    fun parseAndValidateDatabaseJson(rawJson: String): Result<ProfileValidationReport> = runCatching {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("Tệp JSON trống.")

        val valid = mutableListOf<ModelCapabilityProfile>()
        val issues = mutableListOf<ProfileValidationIssue>()

        when {
            trimmed.startsWith("[") -> {
                val arr = JSONArray(trimmed)
                validateArray(arr, valid, issues)
            }
            else -> {
                val root = JSONObject(trimmed)
                if (root.has("profiles")) {
                    val schemaVer = root.optInt("schemaVersion", ModelCapabilityProfile.CURRENT_SCHEMA_VERSION)
                    if (schemaVer > ModelCapabilityProfile.CURRENT_SCHEMA_VERSION) {
                        throw IllegalArgumentException(
                            "Phiên bản schema ($schemaVer) mới hơn mức ứng dụng hỗ trợ (${ModelCapabilityProfile.CURRENT_SCHEMA_VERSION})."
                        )
                    }
                    val arr = root.getJSONArray("profiles")
                    validateArray(arr, valid, issues)
                } else {
                    val (profile, errs) = parseSingleObject(root, 0)
                    if (profile != null && errs.isEmpty()) {
                        valid.add(profile)
                    } else {
                        issues.addAll(errs)
                    }
                }
            }
        }

        if (valid.isEmpty() && issues.isNotEmpty()) {
            val first = issues.first()
            throw IllegalArgumentException("Schema không hợp lệ (${first.modelId}): ${first.message}")
        }
        ProfileValidationReport(validProfiles = valid, issues = issues)
    }

    fun parseAndValidateProfileJson(rawJson: String): Result<ModelCapabilityProfile> = runCatching {
        val obj = JSONObject(rawJson.trim())
        val (profile, errs) = parseSingleObject(obj, 0)
        if (errs.isNotEmpty() || profile == null) {
            throw IllegalArgumentException(errs.joinToString("; ") { it.message }.ifBlank { "Profile JSON không hợp lệ." })
        }
        profile
    }

    private fun validateArray(
        arr: JSONArray,
        valid: MutableList<ModelCapabilityProfile>,
        issues: MutableList<ProfileValidationIssue>
    ) {
        val seenIds = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i)
            if (obj == null) {
                issues.add(ProfileValidationIssue(i, "index_$i", "Phần tử không phải JSON object."))
                continue
            }
            val (profile, errs) = parseSingleObject(obj, i)
            if (errs.isNotEmpty() || profile == null) {
                issues.addAll(errs)
                continue
            }
            val key = "${profile.brandId}:${profile.modelId}".lowercase()
            if (!seenIds.add(key)) {
                issues.add(
                    ProfileValidationIssue(i, profile.modelId, "Trùng lặp modelId '${profile.modelId}' trong cùng hãng.")
                )
                continue
            }
            valid.add(profile)
        }
    }

    private fun parseSingleObject(
        obj: JSONObject,
        index: Int
    ): Pair<ModelCapabilityProfile?, List<ProfileValidationIssue>> {
        val issues = mutableListOf<ProfileValidationIssue>()
        val brandId = obj.optString("brandId").trim().lowercase()
        val modelId = obj.optString("modelId").trim()
        val modelName = obj.optString("modelName").trim()
        val series = obj.optString("series").trim().ifBlank { "General" }
        val refId = modelId.ifBlank { "index_$index" }

        fun addErr(msg: String) {
            issues.add(ProfileValidationIssue(index, refId, msg))
        }

        if (!BRAND_ID_REGEX.matches(brandId)) {
            addErr("brandId '$brandId' không hợp lệ (chỉ a-z, 0-9, -, _).")
        }
        if (!MODEL_ID_REGEX.matches(modelId)) {
            addErr("modelId '$modelId' không hợp lệ (2–80 ký tự chữ/số/._-).")
        }
        if (modelName.isBlank()) {
            addErr("Thiếu modelName.")
        }

        val schemaVersion = obj.optInt("schemaVersion", ModelCapabilityProfile.CURRENT_SCHEMA_VERSION)
        if (schemaVersion < 1 || schemaVersion > ModelCapabilityProfile.CURRENT_SCHEMA_VERSION) {
            addErr("schemaVersion $schemaVersion không được hỗ trợ.")
        }

        val defaultRtspPort = obj.optInt("defaultRtspPort", 554)
        val defaultHttpPort = obj.optInt("defaultHttpPort", 80)
        val defaultOnvifPort = obj.optInt("defaultOnvifPort", 80)
        if (defaultRtspPort !in 1..65535) addErr("defaultRtspPort ngoài dải 1..65535.")
        if (defaultHttpPort !in 1..65535) addErr("defaultHttpPort ngoài dải 1..65535.")
        if (defaultOnvifPort !in 1..65535) addErr("defaultOnvifPort ngoài dải 1..65535.")

        val onvifPath = obj.optString("onvifPath", "/onvif/device_service").trim()
        if (onvifPath.isNotBlank() && (!onvifPath.startsWith("/") || onvifPath.contains("://"))) {
            addErr("onvifPath phải bắt đầu bằng '/'.")
        }

        val firmwareList = parseStringList(obj.optJSONArray("firmwareCompatibility")).ifEmpty { listOf("*") }

        val protocolsArr = obj.optJSONArray("supportedProtocols")
        val protocols = mutableListOf<DeviceProtocol>()
        if (protocolsArr == null || protocolsArr.length() == 0) {
            addErr("Thiếu supportedProtocols (phải có ít nhất 1 giao thức).")
        } else {
            for (i in 0 until protocolsArr.length()) {
                val raw = protocolsArr.optString(i)
                val parsed = DeviceProtocol.entries.firstOrNull { it.code.equals(raw.trim(), true) }
                if (parsed == null) {
                    addErr("Giao thức không hợp lệ: '$raw'.")
                } else {
                    protocols.add(parsed)
                }
            }
        }

        val authRaw = obj.optString("authenticationMethod", AuthMethod.DIGEST_MD5.code)
        val authMethod = AuthMethod.entries.firstOrNull { it.code.equals(authRaw.trim(), true) }
        if (authMethod == null) {
            addErr("authenticationMethod không hợp lệ: '$authRaw'.")
        }

        val streamProfiles = mutableListOf<StreamProfileSpec>()
        val streamsArr = obj.optJSONArray("streamProfiles")
        if (streamsArr != null) {
            for (i in 0 until streamsArr.length()) {
                val s = streamsArr.optJSONObject(i) ?: continue
                val path = s.optString("rtspPathTemplate").trim()
                if (path.contains("://") && !path.startsWith("rtsp://", true) && !path.startsWith("rtsps://", true)) {
                    addErr("rtspPathTemplate chứa scheme không hợp lệ: '$path'.")
                    continue
                }
                val sRes = s.optString("resolution", "1920x1080").trim()
                if (sRes.isNotBlank() && !RESOLUTION_REGEX.matches(sRes)) {
                    addErr("resolution luồng không hợp lệ: '$sRes'.")
                }
                val fps = s.optInt("frameRate", 25).coerceIn(1, 240)
                val br = s.optInt("bitrateKbps", 2048).coerceIn(64, 50_000)
                streamProfiles.add(
                    StreamProfileSpec(
                        name = s.optString("name", if (i == 0) "Main" else "Sub").ifBlank { "Stream ${i + 1}" },
                        rtspPathTemplate = path,
                        codec = s.optString("codec", "H.264").ifBlank { "H.264" },
                        resolution = sRes,
                        frameRate = fps,
                        bitrateKbps = br,
                        isMain = s.optBoolean("isMain", i == 0)
                    )
                )
            }
        }

        val topResolution = obj.optString("resolution").trim()
        if (topResolution.isNotBlank() && !RESOLUTION_REGEX.matches(topResolution)) {
            addErr("resolution '$topResolution' không đúng định dạng WxH (vd: 1920x1080).")
        }
        val topFrameRate = obj.optInt("frameRate", streamProfiles.firstOrNull()?.frameRate ?: 0).coerceIn(0, 240)

        if (issues.isNotEmpty()) return null to issues

        val ptzObj = obj.optJSONObject("ptzCapability")
        val ptz = PtzCapabilitySpec(
            status = CapabilityStatus.fromCode(ptzObj?.optString("status")),
            supportsPanTilt = ptzObj?.optBoolean("supportsPanTilt", false) ?: false,
            supportsPresets = ptzObj?.optBoolean("supportsPresets", false) ?: false,
            supportsHome = ptzObj?.optBoolean("supportsHome", false) ?: false,
            supportsContinuousMove = ptzObj?.optBoolean("supportsContinuousMove", false) ?: false,
            supportsAbsoluteMove = ptzObj?.optBoolean("supportsAbsoluteMove", false) ?: false,
            supportsFocus = ptzObj?.optBoolean("supportsFocus", false) ?: false,
            supportsIris = ptzObj?.optBoolean("supportsIris", false) ?: false,
            supportsHardwareAutotracking = ptzObj?.optBoolean("supportsHardwareAutotracking", false) ?: false,
            supportsPatrol = ptzObj?.optBoolean("supportsPatrol", false) ?: false,
            maxPresets = ptzObj?.optInt("maxPresets", 0)?.coerceIn(0, 1024) ?: 0,
            protocol = DeviceProtocol.fromCode(ptzObj?.optString("protocol"))
        )

        val zoomObj = obj.optJSONObject("zoomCapability")
        val zoom = ZoomCapabilitySpec(
            opticalStatus = CapabilityStatus.fromCode(zoomObj?.optString("opticalStatus")),
            opticalMaxX = zoomObj?.optInt("opticalMaxX", 0)?.coerceIn(0, 200) ?: 0,
            digitalStatus = CapabilityStatus.fromCode(zoomObj?.optString("digitalStatus")),
            digitalMaxX = zoomObj?.optInt("digitalMaxX", 0)?.coerceIn(0, 200) ?: 0,
            motorizedVarifocal = zoomObj?.optBoolean("motorizedVarifocal", false) ?: false
        )

        val audioObj = obj.optJSONObject("audioCapability")
        val audio = AudioCapabilitySpec(
            audioIn = CapabilityStatus.fromCode(audioObj?.optString("audioIn")),
            audioOut = CapabilityStatus.fromCode(audioObj?.optString("audioOut")),
            twoWayTalk = CapabilityStatus.fromCode(audioObj?.optString("twoWayTalk")),
            codecs = parseStringList(audioObj?.optJSONArray("codecs"))
        )

        val evtObj = obj.optJSONObject("eventCapability")
        val events = EventCapabilitySpec(
            motionDetection = CapabilityStatus.fromCode(evtObj?.optString("motionDetection")),
            lineCrossing = CapabilityStatus.fromCode(evtObj?.optString("lineCrossing")),
            smartAiPersonVehicle = CapabilityStatus.fromCode(evtObj?.optString("smartAiPersonVehicle")),
            tamperAlert = CapabilityStatus.fromCode(evtObj?.optString("tamperAlert")),
            protocol = DeviceProtocol.fromCode(evtObj?.optString("protocol"))
        )

        val recObj = obj.optJSONObject("recordingCapability")
        val recording = RecordingCapabilitySpec(
            localSdCard = CapabilityStatus.fromCode(recObj?.optString("localSdCard")),
            onvifProfileG = CapabilityStatus.fromCode(recObj?.optString("onvifProfileG")),
            rtspClientRecording = CapabilityStatus.fromCode(
                recObj?.optString("rtspClientRecording", CapabilityStatus.SUPPORTED.code)
            ),
            cloudStorage = CapabilityStatus.fromCode(recObj?.optString("cloudStorage"))
        )

        val profile = ModelCapabilityProfile(
            schemaVersion = schemaVersion,
            brandId = brandId,
            modelId = modelId,
            modelName = modelName.take(80),
            series = series.take(60),
            firmwareCompatibility = firmwareList,
            supportedProtocols = protocols.distinct(),
            streamProfiles = streamProfiles,
            resolution = topResolution.ifBlank { streamProfiles.firstOrNull()?.resolution.orEmpty() },
            frameRate = topFrameRate,
            ptzCapability = ptz,
            zoomCapability = zoom,
            audioCapability = audio,
            eventCapability = events,
            recordingCapability = recording,
            authenticationMethod = authMethod ?: AuthMethod.DIGEST_MD5,
            defaultRtspPort = defaultRtspPort,
            defaultHttpPort = defaultHttpPort,
            defaultOnvifPort = defaultOnvifPort,
            onvifPath = onvifPath.ifBlank { "/onvif/device_service" },
            notes = obj.optString("notes").take(400),
            isGeneric = obj.optBoolean("isGeneric", false),
            isUserDefined = true
        )
        return profile to emptyList()
    }

    fun exportProfilesJson(profiles: List<ModelCapabilityProfile>): String {
        val arr = JSONArray()
        profiles.forEach { arr.put(toJsonObject(it)) }
        return JSONObject().apply {
            put("format", "cctv_v4_model_profiles")
            put("schemaVersion", ModelCapabilityProfile.CURRENT_SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("count", profiles.size)
            put("profiles", arr)
        }.toString(2)
    }

    fun exportSingleProfileJson(profile: ModelCapabilityProfile): String = toJsonObject(profile).toString(2)

    fun toJsonObject(p: ModelCapabilityProfile): JSONObject = JSONObject().apply {
        put("schemaVersion", p.schemaVersion)
        put("brandId", p.brandId)
        put("modelId", p.modelId)
        put("modelName", p.modelName)
        put("series", p.series)
        put("firmwareCompatibility", JSONArray(p.firmwareCompatibility))
        put("supportedProtocols", JSONArray(p.supportedProtocols.map { it.code }))
        put("resolution", p.resolution)
        put("frameRate", p.frameRate)
        put("authenticationMethod", p.authenticationMethod.code)
        put("defaultRtspPort", p.defaultRtspPort)
        put("defaultHttpPort", p.defaultHttpPort)
        put("defaultOnvifPort", p.defaultOnvifPort)
        put("onvifPath", p.onvifPath)
        put("notes", p.notes)
        put("isGeneric", p.isGeneric)

        val streams = JSONArray()
        p.streamProfiles.forEach { s ->
            streams.put(
                JSONObject().apply {
                    put("name", s.name)
                    put("rtspPathTemplate", s.rtspPathTemplate)
                    put("codec", s.codec)
                    put("resolution", s.resolution)
                    put("frameRate", s.frameRate)
                    put("bitrateKbps", s.bitrateKbps)
                    put("isMain", s.isMain)
                }
            )
        }
        put("streamProfiles", streams)

        put("ptzCapability", JSONObject().apply {
            put("status", p.ptzCapability.status.code)
            put("supportsPanTilt", p.ptzCapability.supportsPanTilt)
            put("supportsPresets", p.ptzCapability.supportsPresets)
            put("supportsHome", p.ptzCapability.supportsHome)
            put("supportsContinuousMove", p.ptzCapability.supportsContinuousMove)
            put("supportsAbsoluteMove", p.ptzCapability.supportsAbsoluteMove)
            put("supportsFocus", p.ptzCapability.supportsFocus)
            put("supportsIris", p.ptzCapability.supportsIris)
            put("supportsHardwareAutotracking", p.ptzCapability.supportsHardwareAutotracking)
            put("supportsPatrol", p.ptzCapability.supportsPatrol)
            put("maxPresets", p.ptzCapability.maxPresets)
            put("protocol", p.ptzCapability.protocol.code)
        })

        put("zoomCapability", JSONObject().apply {
            put("opticalStatus", p.zoomCapability.opticalStatus.code)
            put("opticalMaxX", p.zoomCapability.opticalMaxX)
            put("digitalStatus", p.zoomCapability.digitalStatus.code)
            put("digitalMaxX", p.zoomCapability.digitalMaxX)
            put("motorizedVarifocal", p.zoomCapability.motorizedVarifocal)
        })

        put("audioCapability", JSONObject().apply {
            put("audioIn", p.audioCapability.audioIn.code)
            put("audioOut", p.audioCapability.audioOut.code)
            put("twoWayTalk", p.audioCapability.twoWayTalk.code)
            put("codecs", JSONArray(p.audioCapability.codecs))
        })

        put("eventCapability", JSONObject().apply {
            put("motionDetection", p.eventCapability.motionDetection.code)
            put("lineCrossing", p.eventCapability.lineCrossing.code)
            put("smartAiPersonVehicle", p.eventCapability.smartAiPersonVehicle.code)
            put("tamperAlert", p.eventCapability.tamperAlert.code)
            put("protocol", p.eventCapability.protocol.code)
        })

        put("recordingCapability", JSONObject().apply {
            put("localSdCard", p.recordingCapability.localSdCard.code)
            put("onvifProfileG", p.recordingCapability.onvifProfileG.code)
            put("rtspClientRecording", p.recordingCapability.rtspClientRecording.code)
            put("cloudStorage", p.recordingCapability.cloudStorage.code)
        })
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }
}
