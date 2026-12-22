package com.example.device

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class ProfileImportSummary(
    val importedCount: Int,
    val skippedIssues: List<ProfileValidationIssue>,
    val totalProfiles: Int
)

/**
 * Local JSON-backed Model Capability Profile manager (no server required).
 * Combines built-in multi-brand profiles with user-imported or manually saved profiles
 * stored safely in app-private storage (`filesDir/v4_model_profiles.json`).
 */
class ModelProfileStore(
    private val storageFile: File? = null,
    private val builtIn: List<ModelCapabilityProfile> = BuiltInModelDatabase.profiles
) {
    constructor(context: Context) : this(
        storageFile = File(context.applicationContext.filesDir, FILE_NAME)
    )

    private val userProfiles = linkedMapOf<String, ModelCapabilityProfile>()
    private val _profiles = MutableStateFlow(builtIn)
    val profiles: StateFlow<List<ModelCapabilityProfile>> = _profiles.asStateFlow()

    init {
        loadFromDiskSync()
    }

    private fun keyOf(brandId: String, modelId: String): String =
        "${brandId.trim().lowercase()}:${modelId.trim().lowercase()}"

    private fun loadFromDiskSync() {
        val file = storageFile ?: return
        if (!file.exists()) return
        runCatching {
            val text = file.readText(Charsets.UTF_8)
            val parsed = ModelProfileSchema.parseAndValidateDatabaseJson(text).getOrNull() ?: return@runCatching
            userProfiles.clear()
            parsed.validProfiles.forEach { p ->
                userProfiles[keyOf(p.brandId, p.modelId)] = p.copy(isUserDefined = true)
            }
            publishMerged()
        }
    }

    private fun publishMerged() {
        val merged = linkedMapOf<String, ModelCapabilityProfile>()
        builtIn.forEach { merged[keyOf(it.brandId, it.modelId)] = it }
        // User profiles override built-in profiles cleanly by brand+modelId key.
        userProfiles.forEach { (k, v) -> merged[k] = v }
        _profiles.value = merged.values.toList()
    }

    private suspend fun persistUserProfiles() = withContext(Dispatchers.IO) {
        val file = storageFile ?: return@withContext
        val json = ModelProfileSchema.exportProfilesJson(userProfiles.values.toList())
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun getAllProfiles(): List<ModelCapabilityProfile> = _profiles.value

    fun findById(modelId: String?, brandId: String? = null): ModelCapabilityProfile? {
        if (modelId.isNullOrBlank()) return null
        val targetModel = modelId.trim()
        val all = _profiles.value
        if (!brandId.isNullOrBlank()) {
            all.firstOrNull {
                it.brandId.equals(brandId.trim(), true) && it.modelId.equals(targetModel, true)
            }?.let { return it }
        }
        return all.firstOrNull { it.modelId.equals(targetModel, true) }
    }

    /**
     * Strictly matches a real device's reported brand/model/firmware to a profile.
     * Returns null instead of guessing the wrong model when uncertain (Requirement F).
     */
    fun findStrictMatch(
        brand: BrandId,
        rawModel: String,
        firmware: String = ""
    ): Pair<ModelCapabilityProfile, String>? {
        val cleanModel = normalizeModelToken(rawModel)
        if (cleanModel.isBlank()) return null

        val candidates = _profiles.value.filter { !it.isGeneric }
        // 1. Exact normalized match within detected brand (or across all brands if brand UNKNOWN).
        val scoped = if (brand != BrandId.GENERIC) {
            candidates.filter { it.brand == brand }
        } else {
            candidates
        }

        val exactMatches = scoped.filter { normalizeModelToken(it.modelId) == cleanModel }
        if (exactMatches.isNotEmpty()) {
            val best = pickByFirmware(exactMatches, firmware)
            return best.first to if (best.second) "Khớp chính xác model & firmware" else "Khớp chính xác model (cần xác nhận firmware)"
        }

        // 2. Prefix/contains match only when unambiguous and specific (>= 5 chars).
        if (cleanModel.length >= 5) {
            val fuzzyMatches = scoped.filter { prof ->
                val pNorm = normalizeModelToken(prof.modelId)
                pNorm.length >= 5 && (cleanModel.startsWith(pNorm) || pNorm.startsWith(cleanModel))
            }
            if (fuzzyMatches.size == 1) {
                val best = pickByFirmware(fuzzyMatches, firmware)
                return best.first to if (best.second) "Khớp dòng model & firmware" else "Khớp biến thể model"
            }
        }
        return null
    }

    fun genericOnvifProfile(): ModelCapabilityProfile =
        findById("GENERIC-ONVIF", "generic") ?: BuiltInModelDatabase.profiles.first { it.modelId == "GENERIC-ONVIF" }

    fun genericRtspProfile(): ModelCapabilityProfile =
        findById("GENERIC-RTSP", "generic") ?: BuiltInModelDatabase.profiles.first { it.modelId == "GENERIC-RTSP" }

    suspend fun saveUserProfile(profile: ModelCapabilityProfile): Result<ModelCapabilityProfile> = runCatching {
        val validated = ModelProfileSchema.parseAndValidateProfileJson(
            ModelProfileSchema.exportSingleProfileJson(profile)
        ).getOrThrow().copy(isUserDefined = true)
        synchronized(userProfiles) {
            userProfiles[keyOf(validated.brandId, validated.modelId)] = validated
            publishMerged()
        }
        persistUserProfiles()
        validated
    }

    suspend fun deleteUserProfile(brandId: String, modelId: String): Boolean {
        val removed = synchronized(userProfiles) {
            val had = userProfiles.remove(keyOf(brandId, modelId)) != null
            if (had) publishMerged()
            had
        }
        if (removed) persistUserProfiles()
        return removed
    }

    suspend fun importJson(rawJson: String, replaceExistingUser: Boolean = false): Result<ProfileImportSummary> =
        runCatching {
            val report = ModelProfileSchema.parseAndValidateDatabaseJson(rawJson).getOrThrow()
            synchronized(userProfiles) {
                if (replaceExistingUser) userProfiles.clear()
                report.validProfiles.forEach { p ->
                    userProfiles[keyOf(p.brandId, p.modelId)] = p.copy(isUserDefined = true)
                }
                publishMerged()
            }
            persistUserProfiles()
            ProfileImportSummary(
                importedCount = report.validProfiles.size,
                skippedIssues = report.issues,
                totalProfiles = _profiles.value.size
            )
        }

    fun exportJson(includeBuiltIn: Boolean = false): String {
        val list = if (includeBuiltIn) _profiles.value else synchronized(userProfiles) { userProfiles.values.toList() }
        return ModelProfileSchema.exportProfilesJson(list)
    }

    companion object {
        private const val FILE_NAME = "v4_model_profiles.json"

        fun normalizeModelToken(raw: String): String =
            raw.uppercase().replace(Regex("[^A-Z0-9]"), "")

        fun isFirmwareCompatible(firmware: String, patterns: List<String>): Boolean {
            if (patterns.isEmpty() || patterns.any { it.trim() == "*" }) return true
            val cleanFw = firmware.trim().uppercase()
            if (cleanFw.isBlank()) return false
            return patterns.any { rawPat ->
                val pat = rawPat.trim().uppercase()
                when {
                    pat.endsWith(".*") -> cleanFw.startsWith(pat.removeSuffix(".*"))
                    pat.endsWith("*") -> cleanFw.startsWith(pat.removeSuffix("*"))
                    else -> cleanFw == pat || cleanFw.startsWith(pat)
                }
            }
        }

        private fun pickByFirmware(
            candidates: List<ModelCapabilityProfile>,
            firmware: String
        ): Pair<ModelCapabilityProfile, Boolean> {
            val fwMatch = candidates.firstOrNull { isFirmwareCompatible(firmware, it.firmwareCompatibility) }
            return if (fwMatch != null) fwMatch to true else candidates.first() to false
        }
    }
}
