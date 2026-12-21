package studio.minereal.game.core

import android.app.ActivityManager
import android.content.Context

/** Read-only telemetry; never changes CPU/GPU clocks or Android thermal policy. */
object DeviceMonitor {
    fun snapshot(context: Context): DeviceSnapshot {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return DeviceSnapshot(info.totalMem / (1024 * 1024), info.availMem / (1024 * 1024), info.lowMemory)
    }
}
