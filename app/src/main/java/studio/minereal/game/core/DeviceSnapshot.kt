package studio.minereal.game.core

data class DeviceSnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val lowMemory: Boolean,
    /** Android thermal status constants; -1 means unavailable on this OS. */
    val thermalStatus: Int = -1,
    val processPssMb: Long = 0,
    /** Battery temperature reported by Android, in degrees Celsius; null when unavailable. */
    val batteryTemperatureCelsius: Float? = null,
    /** Hardware inventory is best-effort; empty/zero means the OS did not expose it. */
    val cpuCores: Int = 0,
    val cpuModel: String = "",
    val socModel: String = "",
    val hardwareName: String = "",
    val supportedAbis: List<String> = emptyList(),
    val totalStorageBytes: Long = 0,
    val availableStorageBytes: Long = 0,
    val openGlEsVersion: String = "",
    val hasVulkanLevelFeature: Boolean = false,
    val hasVulkanVersionFeature: Boolean = false,
    val gpuVendor: String = "",
    val gpuRenderer: String = "",
    val gpuVersion: String = ""
)
