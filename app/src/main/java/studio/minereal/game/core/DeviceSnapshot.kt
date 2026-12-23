package studio.minereal.game.core

data class DeviceSnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val lowMemory: Boolean,
    /** Android thermal status constants; -1 means unavailable on this OS. */
    val thermalStatus: Int = -1,
    val processPssMb: Long = 0,
    /** Battery temperature reported by Android, in degrees Celsius; null when unavailable. */
    val batteryTemperatureCelsius: Float? = null
)
