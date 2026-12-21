package studio.minereal.game.core

/** Conservative workload hints; never reserves RAM or overrides Android thermal policy. */
data class RuntimeDecision(
    val mode: String,
    val maxConcurrentAgents: Int,
    val generationTokenLimit: Int,
    val allowBackgroundWork: Boolean,
    val reason: String
)

object AdaptiveResourceGovernor {
    fun decide(snapshot: DeviceSnapshot, appInForeground: Boolean): RuntimeDecision {
        val thermal = snapshot.thermalStatus
        val criticalThermal = thermal >= 5
        val severeThermal = thermal == 4
        val moderateThermal = thermal == 3
        val freeGb = snapshot.availableRamMb / 1024.0
        val memoryPressure = snapshot.lowMemory || freeGb < 1.0
        val moderate = moderateThermal || freeGb < 2.0
        val agents = when {
            criticalThermal || memoryPressure -> 0
            severeThermal -> 1
            moderate -> 2
            else -> 4
        }
        val tokens = when {
            criticalThermal || memoryPressure -> 128
            severeThermal -> 256
            moderate -> 512
            else -> 1024
        }
        val mode = when {
            criticalThermal -> "Пауза вычислений"
            memoryPressure -> "Защита памяти"
            severeThermal -> "Тепловое ограничение"
            moderate -> "Экономичный режим"
            else -> "Обычный режим"
        }
        val reason = when {
            criticalThermal -> "Android сообщает о критическом нагреве"
            memoryPressure -> "Мало доступной памяти или системный low-memory сигнал"
            severeThermal -> "Температура устройства повышена"
            moderate -> "Ресурсы ограничены; параллелизм снижен"
            else -> "Доступно достаточно ресурсов"
        }
        return RuntimeDecision(mode, agents, tokens, appInForeground && agents >= 4, reason)
    }
}
