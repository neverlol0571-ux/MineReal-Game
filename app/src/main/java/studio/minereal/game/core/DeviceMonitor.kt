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
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20

/** Read-only telemetry; never changes CPU/GPU clocks or Android thermal policy. */
object DeviceMonitor {
    private val cachedGpuInfo: Triple<String, String, String> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { probeGpu() }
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
        val gpu = cachedGpuInfo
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
            hasVulkanVersionFeature = vulkanVersion,
            gpuVendor = gpu.first,
            gpuRenderer = gpu.second,
            gpuVersion = gpu.third
        )
    }

    /** Reads GL strings through a temporary off-screen EGL context; unavailable on some devices. */
    private fun probeGpu(): Triple<String, String, String> = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY)
        val versions = IntArray(2)
        check(EGL14.eglInitialize(display, versions, 0, versions, 1))
        val attrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 4, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] > 0)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(surface != EGL14.EGL_NO_SURFACE)
        val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT)
        check(EGL14.eglMakeCurrent(display, surface, surface, context))
        val result = Triple(GLES20.glGetString(GLES20.GL_VENDOR).orEmpty(), GLES20.glGetString(GLES20.GL_RENDERER).orEmpty(), GLES20.glGetString(GLES20.GL_VERSION).orEmpty())
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglTerminate(display)
        result
    }.getOrDefault(Triple("", "", ""))

    /** Best-effort descriptive CPU label; Android may redact or omit /proc/cpuinfo. */
    private fun readCpuSummary(): String = runCatching {
        val lines = File("/proc/cpuinfo").readLines()
        lines.firstOrNull { it.startsWith("Hardware", ignoreCase = true) || it.startsWith("model name", ignoreCase = true) || it.startsWith("Processor", ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
    }.getOrDefault("")
}
