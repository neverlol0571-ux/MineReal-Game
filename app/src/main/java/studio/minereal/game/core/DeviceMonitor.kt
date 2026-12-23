package studio.minereal.game.core

import android.app.ActivityManager
import android.content.Intent
import android.content.IntentFilter
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import java.io.File
import android.os.StatFs

/** Read-only telemetry; never changes CPU/GPU clocks or Android thermal policy. */
object DeviceMonitor {
    fun snapshot(context: Context): DeviceSnapshot {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
            }.getOrDefault(-1)
        } else -1
        val batteryTemperature = runCatching {
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            battery?.getIntExtra("temperature", Int.MIN_VALUE)
                ?.takeIf { it != Int.MIN_VALUE }
                ?.div(10f)
        }.getOrNull()
        val storage = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val cpuSummary = readCpuSummary()
        val glEsVersion = runCatching {
            manager.deviceConfigurationInfo?.glEsVersion
        }.getOrNull()
        val vulkanLevel = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.packageManager.hasSystemFeature("android.hardware.vulkan.level")
            } else false
        }.getOrDefault(false)
        val vulkanVersion = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.packageManager.hasSystemFeature("android.hardware.vulkan.version")
            } else false
        }.getOrDefault(false)
        return DeviceSnapshot(
            totalRamMb = info.totalMem / (1024 * 1024),
            availableRamMb = info.availMem / (1024 * 1024),
            lowMemory = info.lowMemory,
            thermalStatus = thermal,
            processPssMb = Debug.getPss().toLong() / 1024,
            batteryTemperatureCelsius = batteryTemperature,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            cpuModel = cpuSummary,
            socModel = Build.SOC_MODEL.orEmpty(),
            hardwareName = Build.HARDWARE.orEmpty(),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            totalStorageBytes = storage?.totalBytes ?: 0L,
            availableStorageBytes = storage?.availableBytes ?: 0L,
            openGlEsVersion = glEsVersion.orEmpty(),
            hasVulkanLevelFeature = vulkanLevel,
            hasVulkanVersionFeature = vulkanVersion
        )
    }

    /** Best-effort descriptive CPU label; Android may redact or omit /proc/cpuinfo. */
    private fun readCpuSummary(): String = runCatching {
        val lines = File("/proc/cpuinfo").readLines()
        lines.firstOrNull { it.startsWith("Hardware", ignoreCase = true) || it.startsWith("model name", ignoreCase = true) || it.startsWith("Processor", ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
    }.getOrDefault("")
}
