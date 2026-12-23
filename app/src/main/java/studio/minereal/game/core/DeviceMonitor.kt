package studio.minereal.game.core

import android.app.ActivityManager
import android.content.Intent
import android.content.IntentFilter
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager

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
        return DeviceSnapshot(
            totalRamMb = info.totalMem / (1024 * 1024),
            availableRamMb = info.availMem / (1024 * 1024),
            lowMemory = info.lowMemory,
            thermalStatus = thermal,
            processPssMb = Debug.getPss().toLong() / 1024,
            batteryTemperatureCelsius = batteryTemperature
        )
    }
}
