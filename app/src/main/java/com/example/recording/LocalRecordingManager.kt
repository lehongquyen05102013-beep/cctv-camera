package com.example.recording

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.StatFs
import android.view.TextureView
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StorageStats(
    val totalDeviceBytes: Long = 0L,
    val freeDeviceBytes: Long = 0L,
    val snapshotsBytes: Long = 0L,
    val videosBytes: Long = 0L,
    val snapshotCount: Int = 0,
    val videoCount: Int = 0
) {
    val usedAppBytes: Long get() = snapshotsBytes + videosBytes
    val freeMb: Long get() = freeDeviceBytes / (1024L * 1024L)
}

data class SavedMediaResult(
    val file: File,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val resolution: String
)

/**
 * Manages real local snapshot captures (JPEG) and manual H.264 MP4 clip recordings from active
 * live TextureView frames. Refuses to fabricate media when no video surface is rendering.
 * Note: Remote NVR server-side recording is NOT simulated here.
 */
object LocalRecordingManager {

    fun snapshotsDir(context: Context): File =
        File(context.filesDir, "recordings/snapshots").apply { mkdirs() }

    fun clipsDir(context: Context): File =
        File(context.filesDir, "recordings/clips").apply { mkdirs() }

    fun exportsDir(context: Context): File =
        File(context.cacheDir, "exports").apply { mkdirs() }

    suspend fun captureSnapshot(
        context: Context,
        cameraName: String,
        bitmap: Bitmap?
    ): Result<SavedMediaResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
                throw IllegalStateException("Chưa có khung hình trực tiếp để chụp ảnh.")
            }
            val safeName = cameraName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(snapshotsDir(context), "SNAP_${safeName}_$stamp.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
            }
            SavedMediaResult(
                file = outFile,
                mimeType = "image/jpeg",
                sizeBytes = outFile.length(),
                durationMs = 0L,
                resolution = "${bitmap.width}×${bitmap.height}"
            )
        }
    }

    fun getStorageStats(context: Context): StorageStats {
        val statFs = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val total = statFs?.totalBytes ?: 0L
        val free = statFs?.availableBytes ?: 0L
        val snaps = snapshotsDir(context).listFiles().orEmpty().filter { it.isFile }
        val clips = clipsDir(context).listFiles().orEmpty().filter { it.isFile }
        return StorageStats(
            totalDeviceBytes = total,
            freeDeviceBytes = free,
            snapshotsBytes = snaps.sumOf { it.length() },
            videosBytes = clips.sumOf { it.length() },
            snapshotCount = snaps.size,
            videoCount = clips.size
        )
    }

    fun shareFile(context: Context, file: File, mimeType: String) {
        if (!file.exists()) return
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ tệp ghi hình").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

/**
 * Encodes live frames sampled from a rendering TextureView into a genuine playable H.264 MP4 file
 * using Android MediaCodec (Surface input) + MediaMuxer.
 */
class LiveClipRecorder(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private var recordingJob: Job? = null
    private var outputFile: File? = null
    private var startTimeMs: Long = 0L
    private var width: Int = 640
    private var height: Int = 360

    @Volatile
    var isRecording: Boolean = false
        private set

    fun start(
        cameraName: String,
        textureViewProvider: () -> TextureView?,
        onStarted: (File) -> Unit,
        onFinished: (Result<SavedMediaResult>) -> Unit
    ) {
        if (isRecording) return
        val tv = textureViewProvider()
        if (tv == null || !tv.isAvailable || tv.width < 16 || tv.height < 16) {
            onFinished(Result.failure(IllegalStateException("Không có khung hình video đang phát để ghi.")))
            return
        }
        val targetW = ((tv.width.coerceAtMost(960) / 16) * 16).coerceAtLeast(320)
        val targetH = ((tv.height.coerceAtMost(540) / 16) * 16).coerceAtLeast(240)
        width = targetW
        height = targetH

        val safeName = cameraName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(LocalRecordingManager.clipsDir(context), "REC_${safeName}_$stamp.mp4")
        outputFile = outFile
        isRecording = true
        startTimeMs = System.currentTimeMillis()
        onStarted(outFile)

        recordingJob = scope.launch(Dispatchers.Default) {
            var encoder: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            var trackIndex = -1
            var framesWritten = 0L
            try {
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
                    setInteger(
                        MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                    )
                    setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, 12)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                    configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                }
                val inputSurface = encoder.createInputSurface()
                encoder.start()
                muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val bufferInfo = MediaCodec.BufferInfo()
                val destRect = Rect(0, 0, targetW, targetH)

                var drainResult = drainEncoder(encoder, muxer, bufferInfo, endOfStream = false, muxerStarted, trackIndex)
                while (isActive && isRecording) {
                    val frameStart = System.currentTimeMillis()
                    val bmp = withContext(Dispatchers.Main) {
                        textureViewProvider()?.takeIf { it.isAvailable }?.getBitmap(targetW, targetH)
                    }
                    if (bmp != null) {
                        val canvas: Canvas = inputSurface.lockCanvas(null)
                        try {
                            canvas.drawBitmap(bmp, null, destRect, null)
                        } finally {
                            inputSurface.unlockCanvasAndPost(canvas)
                        }
                        bmp.recycle()
                        framesWritten++
                    }
                    drainResult = drainEncoder(encoder, muxer, bufferInfo, endOfStream = false, muxerStarted, trackIndex)
                    muxerStarted = drainResult.first
                    trackIndex = drainResult.second
                    val elapsed = System.currentTimeMillis() - frameStart
                    val waitMs = (83L - elapsed).coerceAtLeast(16L) // ~12 FPS
                    delay(waitMs)
                }

                runCatching { encoder.signalEndOfInputStream() }
                drainResult = drainEncoder(encoder, muxer, bufferInfo, endOfStream = true, muxerStarted, trackIndex)
                muxerStarted = drainResult.first
                trackIndex = drainResult.second
                if (!muxerStarted || trackIndex < 0 || framesWritten == 0L) {
                    outFile.delete()
                    onFinished(Result.failure(IllegalStateException("Không ghi được khung hình nào từ luồng.")))
                } else {
                    val duration = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(0L)
                    onFinished(
                        Result.success(
                            SavedMediaResult(
                                file = outFile,
                                mimeType = "video/mp4",
                                sizeBytes = outFile.length(),
                                durationMs = duration,
                                resolution = "${targetW}×${targetH}"
                            )
                        )
                    )
                }
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                onFinished(Result.failure(e))
            } finally {
                isRecording = false
                runCatching { encoder?.stop() }
                runCatching { encoder?.release() }
                runCatching {
                    if (muxerStarted) muxer?.stop()
                    muxer?.release()
                }
            }
        }
    }

    fun stop() {
        isRecording = false
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        startedIn: Boolean,
        trackIn: Int
    ): Pair<Boolean, Int> {
        var muxerReady = startedIn
        var trackIndex = trackIn
        var retries = 0
        while (true) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++retries > 10) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerReady) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerReady = true
                    }
                }
                status >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(status)
                    if (encodedData != null && bufferInfo.size > 0 && muxerReady && trackIndex >= 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        runCatching { muxer.writeSampleData(trackIndex, encodedData, bufferInfo) }
                    }
                    encoder.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
                else -> break
            }
        }
        return muxerReady to trackIndex
    }
}
