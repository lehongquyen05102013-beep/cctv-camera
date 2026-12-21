package com.example.ai

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock

data class ThermalHealth(
    val thermalLevel: Int = 0,
    val labelVi: String = "Bình thường",
    val throttled: Boolean = false,
    val cpuUsagePct: Float = 0f,
    val aiMemoryMb: Float = 0f
)

/**
 * Reads genuine Android thermal status (API 29+), process CPU usage delta,
 * and JVM + native heap allocation (includes ONNX Runtime native tensors).
 */
class SystemThermalMonitor(context: Context) {
    private val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var lastCpuTimeMs: Long = Process.getElapsedCpuTime()
    private var lastWallTimeMs: Long = SystemClock.elapsedRealtime()
    private val cores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    fun sample(): ThermalHealth {
        val nowWall = SystemClock.elapsedRealtime()
        val nowCpu = Process.getElapsedCpuTime()
        val wallDelta = (nowWall - lastWallTimeMs).coerceAtLeast(1L)
        val cpuDelta = (nowCpu - lastCpuTimeMs).coerceAtLeast(0L)
        val cpuPct = if (wallDelta >= 200L) {
            lastWallTimeMs = nowWall
            lastCpuTimeMs = nowCpu
            ((cpuDelta.toFloat() / (wallDelta.toFloat() * cores.toFloat())) * 100f).coerceIn(0f, 100f)
        } else {
            0f
        }

        val rt = Runtime.getRuntime()
        val javaHeapMb = (rt.totalMemory() - rt.freeMemory()).toFloat() / (1024f * 1024f)
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize().toFloat() / (1024f * 1024f)
        val totalMb = javaHeapMb + nativeHeapMb

        val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { powerManager?.currentThermalStatus ?: 0 }.getOrDefault(0)
        } else {
            0
        }

        val (label, throttled) = when {
            level >= PowerManager.THERMAL_STATUS_CRITICAL -> "Quá nóng (tạm giảm sâu)" to true
            level == PowerManager.THERMAL_STATUS_SEVERE -> "Nóng cao (giảm tải)" to true
            level == PowerManager.THERMAL_STATUS_MODERATE -> "Ấm (giảm FPS AI)" to true
            level == PowerManager.THERMAL_STATUS_LIGHT -> "Hơi ấm" to false
            else -> "Bình thường" to false
        }

        return ThermalHealth(
            thermalLevel = level,
            labelVi = label,
            throttled = throttled,
            cpuUsagePct = cpuPct,
            aiMemoryMb = totalMb
        )
    }

    /**
     * Adjusts inference interval and input size automatically when device runs hot.
     */
    fun adjustForThermal(
        requestedIntervalMs: Long,
        requestedInputSize: Int,
        thermalLevel: Int,
        throttleEnabled: Boolean
    ): Pair<Long, Int> {
        if (!throttleEnabled || thermalLevel < PowerManager.THERMAL_STATUS_MODERATE) {
            return requestedIntervalMs to requestedInputSize
        }
        return when {
            thermalLevel >= PowerManager.THERMAL_STATUS_CRITICAL -> (requestedIntervalMs * 4L).coerceAtLeast(1500L) to 320
            thermalLevel == PowerManager.THERMAL_STATUS_SEVERE -> (requestedIntervalMs * 2L).coerceAtLeast(800L) to 320
            else -> (requestedIntervalMs * 3L / 2L).coerceAtLeast(450L) to minOf(requestedInputSize, 416)
        }
    }
}
