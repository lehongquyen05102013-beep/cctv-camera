package com.example.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class LocalAiModel(
    val name: String,
    val path: String,
    val sizeBytes: Long
) {
    val sizeMb: Float get() = sizeBytes.toFloat() / (1024f * 1024f)
}

/**
 * Manages app-private YOLO .onnx models imported via zero-permission Android document picker.
 * Never downloads anything automatically or uploads user frames anywhere.
 */
object AiModelManager {
    private const val MODEL_DIR = "ai_models"
    private const val MAX_MODEL_BYTES = 350L * 1024L * 1024L
    private val UNSUPPORTED_EXTENSIONS = setOf("pt", "pth", "tflite", "engine", "trt", "xml", "bin", "safetensors", "zip", "rar")

    fun getModelsDir(context: Context): File {
        return File(context.applicationContext.filesDir, MODEL_DIR).apply { mkdirs() }
    }

    fun listModels(context: Context): List<LocalAiModel> {
        return getModelsDir(context)
            .listFiles { f -> f.isFile && f.name.endsWith(".onnx", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { LocalAiModel(name = it.name, path = it.absolutePath, sizeBytes = it.length()) }
            .orEmpty()
    }

    suspend fun importModelFromUri(context: Context, uri: Uri): Result<LocalAiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.applicationContext.contentResolver
            val rawName = resolveDisplayName(context, uri) ?: "yolo_model_${System.currentTimeMillis()}.onnx"
            val ext = rawName.substringAfterLast('.', "").lowercase()
            if (ext in UNSUPPORTED_EXTENSIONS) {
                throw IllegalStateException("Định dạng .$ext chưa chạy trực tiếp. Hãy xuất model sang .onnx (FP32/FP16/UINT8) rồi nhập lại.")
            }
            val sanitized = rawName
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".onnx", ignoreCase = true)) it else "$it.onnx" }

            val target = File(getModelsDir(context), sanitized)
            val temp = File(getModelsDir(context), "$sanitized.tmp")
            var totalRead = 0L

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        totalRead += n
                        if (totalRead > MAX_MODEL_BYTES) {
                            throw IllegalStateException("Tệp model vượt quá giới hạn 350 MB.")
                        }
                        output.write(buf, 0, n)
                    }
                }
            } ?: throw IllegalStateException("Không thể đọc tệp đã chọn.")

            if (totalRead < 1024L) {
                temp.delete()
                throw IllegalStateException("Tệp .onnx quá nhỏ hoặc bị hỏng.")
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            LocalAiModel(name = target.name, path = target.absolutePath, sizeBytes = target.length())
        }
    }

    fun deleteModel(path: String): Boolean {
        return runCatching {
            val f = File(path)
            if (f.exists() && f.isFile) f.delete() else false
        }.getOrDefault(false)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
