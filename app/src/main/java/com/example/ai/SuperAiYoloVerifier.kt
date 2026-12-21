package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.max

private const val TAG = "SuperAiYoloVerifier"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_INLINE_EDGE = 640

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class SuperAiTrackVerdict(
    val trackId: Int,
    val labelVi: String,
    val category: TargetCategory,
    val confidence: Float,
    val isFalsePositive: Boolean,
    val isThreat: Boolean,
    val noteVi: String
)

data class SuperAiFusionResult(
    val verdicts: List<SuperAiTrackVerdict>,
    val priorityTrackId: Int?,
    val threatLevel: String,
    val sceneSummaryVi: String,
    val analyzedAtMs: Long,
    val modelUsed: String
)

/**
 * Multimodal "Super AI" verifier powered by Firebase AI Logic (Gemini) that fuses
 * semantic scene understanding with real-time on-device YOLO + ByteTrack outputs.
 *
 * Uses lazy model initialization, explicit thinkingConfig, streaming structured JSON,
 * and split-timeout transient failover (gemini-4-hydrogen -> gemini-3.5-flash-lite).
 */
class SuperAiYoloVerifier {

    private val trackVerdictSchema = Schema.obj(
        properties = mapOf(
            "trackId" to Schema.integer(description = "Matching ByteTrack ID from the prompt"),
            "labelVi" to Schema.string(description = "Accurate short Vietnamese object label, e.g. Người, Ô tô, Xe máy, Chó, Bóng đổ"),
            "category" to Schema.enumeration(
                values = listOf("PERSON", "CAR", "MOTORCYCLE", "BICYCLE", "VEHICLE_OTHER", "ANIMAL", "OTHER"),
                description = "Semantic target category"
            ),
            "confidence" to Schema.double(description = "Verification confidence between 0.0 and 1.0"),
            "isFalsePositive" to Schema.boolean(description = "True if the box is noise like rain, glare, headlight flash, swaying tree, or shadow"),
            "isThreat" to Schema.boolean(description = "True if the object represents a real security event worth tracking or alerting"),
            "noteVi" to Schema.string(description = "Short Vietnamese reason")
        ),
        optionalProperties = listOf("noteVi")
    )

    private val fusionSchema = Schema.obj(
        properties = mapOf(
            "verdicts" to Schema.array(
                items = trackVerdictSchema,
                description = "Verification verdict for each provided trackId"
            ),
            "priorityTrackId" to Schema.integer(
                description = "Best trackId to prioritize for PTZ tracking, or -1 if none",
                nullable = true
            ),
            "threatLevel" to Schema.enumeration(
                values = listOf("NONE", "LOW", "MEDIUM", "HIGH"),
                description = "Overall security threat level for this CCTV frame"
            ),
            "sceneSummaryVi" to Schema.string(description = "One concise Vietnamese sentence describing the real objects seen")
        ),
        optionalProperties = listOf("priorityTrackId")
    )

    private val systemPrompt = content("system") {
        text(
            "Bạn là lõi Siêu AI thẩm định khung hình camera an ninh CCTV kết hợp với bộ phát hiện YOLO/ByteTrack trên thiết bị. " +
                "Hãy quan sát kỹ ảnh camera thực tế cùng danh sách track ID và tọa độ khung chuẩn hóa [x1,y1,x2,y2] trong khoảng 0..1. " +
                "Nhiệm vụ: (1) Xác định đúng vật thể thật bên trong từng khung (đặc biệt khi YOLO chưa nạp và nhãn tạm là 'Chuyển động'). " +
                "(2) Đánh dấu isFalsePositive=true nếu chỉ là nhiễu, mưa, côn trùng sát ống kính, lóa đèn, bóng đổ hoặc cành cây rung. " +
                "(3) Chọn priorityTrackId ưu tiên người/phương tiện đang di chuyển bất thường hoặc xâm nhập vùng quan trọng. " +
                "(4) Chỉ mô tả đúng những gì thật sự nhìn thấy, không suy diễn bịa đặt."
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = fusionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun runWithFallback(
        block: suspend (GenerativeModel, String) -> String
    ): Pair<String, String> {
        try {
            val json = withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel, PRIMARY_MODEL) }
            return json to PRIMARY_MODEL
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; failing over to $FALLBACK_MODEL", e)
        }
        val fallbackJson = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel, FALLBACK_MODEL) }
        return fallbackJson to FALLBACK_MODEL
    }

    /**
     * Verifies live ByteTrack detections against the actual camera snapshot using Gemini multimodal reasoning.
     * Caller owns [frameBitmap] and must ensure it is not recycled during this call.
     */
    suspend fun verifyFrameAndTracks(
        frameBitmap: Bitmap,
        tracks: List<TrackedObject>,
        engineMode: DetectionSource,
        cameraName: String,
        analyzedAtMs: Long
    ): Result<SuperAiFusionResult> {
        if (tracks.isEmpty()) {
            return Result.failure(IllegalArgumentException("Không có mục tiêu cần thẩm định."))
        }
        val scaledBitmap = downscaleForUpload(frameBitmap)
        val shouldRecycleScaled = scaledBitmap !== frameBitmap
        return try {
            val trackSummary = tracks.take(8).joinToString(separator = "\n") { tr ->
                "- trackId=${tr.trackId}, label=${tr.labelVi}, source=${tr.source.labelVi}, " +
                    "conf=${"%.2f".format(tr.confidence)}, " +
                    "box=[${"%.2f".format(tr.box.x1)},${"%.2f".format(tr.box.y1)},${"%.2f".format(tr.box.x2)},${"%.2f".format(tr.box.y2)}], " +
                    "moving=${tr.inMotion}"
            }

            val prompt = content {
                image(scaledBitmap)
                text(
                    "Camera: $cameraName\n" +
                        "Bộ phát hiện nền: ${engineMode.labelVi}\n" +
                        "Danh sách mục tiêu hiện tại từ ByteTrack:\n$trackSummary\n" +
                        "Hãy kiểm tra từng trackId dựa trên ảnh đính kèm và trả về JSON theo đúng schema."
                )
            }

            val (rawJson, modelUsed) = runWithFallback { model, _ ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Siêu AI trả về phản hồi rỗng."))
            }

            val parsed = parseFusionJson(rawJson, analyzedAtMs, modelUsed)
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Super AI verification timed out after failover", e)
            Result.failure(IllegalStateException("Siêu AI hết thời gian phản hồi, tiếp tục chạy YOLO cục bộ."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Super AI verification failed", e)
            Result.failure(e)
        } finally {
            if (shouldRecycleScaled && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }
    }

    private fun parseFusionJson(
        rawJson: String,
        analyzedAtMs: Long,
        modelUsed: String
    ): SuperAiFusionResult {
        val root = JSONObject(rawJson)
        val verdictsArr = root.optJSONArray("verdicts")
        val verdicts = mutableListOf<SuperAiTrackVerdict>()
        if (verdictsArr != null) {
            for (i in 0 until verdictsArr.length()) {
                val obj = verdictsArr.optJSONObject(i) ?: continue
                val id = obj.optInt("trackId", -1)
                if (id < 0) continue
                val catCode = obj.optString("category", "OTHER").uppercase()
                val category = TargetCategory.entries.firstOrNull { it.code == catCode }
                    ?: TargetCategory.OTHER
                val labelVi = obj.optString("labelVi", category.labelVi).ifBlank { category.labelVi }
                val conf = obj.optDouble("confidence", 0.5).toFloat().coerceIn(0f, 1f)
                val isFalsePos = obj.optBoolean("isFalsePositive", false)
                val isThreat = obj.optBoolean("isThreat", false)
                val note = obj.optString("noteVi", "")
                verdicts.add(
                    SuperAiTrackVerdict(
                        trackId = id,
                        labelVi = labelVi,
                        category = category,
                        confidence = conf,
                        isFalsePositive = isFalsePos,
                        isThreat = isThreat,
                        noteVi = note
                    )
                )
            }
        }
        val rawPriority = if (root.has("priorityTrackId") && !root.isNull("priorityTrackId")) {
            root.optInt("priorityTrackId", -1)
        } else {
            -1
        }
        val priorityId = rawPriority.takeIf { it > 0 }
        val threat = root.optString("threatLevel", "NONE").uppercase()
            .takeIf { it in setOf("NONE", "LOW", "MEDIUM", "HIGH") } ?: "NONE"
        val summary = root.optString("sceneSummaryVi", "").trim()

        return SuperAiFusionResult(
            verdicts = verdicts,
            priorityTrackId = priorityId,
            threatLevel = threat,
            sceneSummaryVi = summary,
            analyzedAtMs = analyzedAtMs,
            modelUsed = modelUsed
        )
    }

    private fun downscaleForUpload(src: Bitmap): Bitmap {
        val safeSrc = if (src.config == Bitmap.Config.HARDWARE) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            src
        }
        val maxSide = max(safeSrc.width, safeSrc.height)
        if (maxSide <= MAX_INLINE_EDGE) return safeSrc
        val ratio = MAX_INLINE_EDGE.toFloat() / maxSide.toFloat()
        val w = (safeSrc.width * ratio).toInt().coerceAtLeast(1)
        val h = (safeSrc.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(safeSrc, w, h, true)
        if (safeSrc !== src && !safeSrc.isRecycled) {
            safeSrc.recycle()
        }
        return scaled
    }
}
