package studio.minereal.game.core

enum class ModelLoadRisk { UNKNOWN, NORMAL, ELEVATED, HIGH, DEFER }

data class ModelLoadAssessment(
    val risk: ModelLoadRisk,
    val message: String
)

/**
 * Advisory preflight only. GGUF file size is not equal to peak inference RAM:
 * context length, backend allocations, mmap behavior and other apps also matter.
 * This class never claims that a model is compatible and never blocks loading.
 */
object ModelLoadAdvisor {
    fun assess(
        modelSizeBytes: Long,
        availableRamMb: Long,
        lowMemory: Boolean,
        thermalStatus: Int
    ): ModelLoadAssessment {
        if (modelSizeBytes <= 0L || availableRamMb <= 0L) {
            return ModelLoadAssessment(ModelLoadRisk.UNKNOWN, "Недостаточно данных для оценки нагрузки")
        }
        if (lowMemory || thermalStatus >= 4) {
            return ModelLoadAssessment(
                ModelLoadRisk.DEFER,
                "Сейчас высокая системная нагрузка или критический нагрев. Лучше отложить загрузку модели."
            )
        }
        if (thermalStatus == 3) {
            return ModelLoadAssessment(
                ModelLoadRisk.ELEVATED,
                "Устройство сообщает о повышенном нагреве. Загрузка может усилить нагрузку."
            )
        }

        val availableBytes = availableRamMb * 1024L * 1024L
        return when {
            modelSizeBytes > availableBytes -> ModelLoadAssessment(
                ModelLoadRisk.HIGH,
                "Файл больше текущего объёма свободной ОЗУ. Загрузка может не удаться."
            )
            modelSizeBytes > availableBytes * 65L / 100L -> ModelLoadAssessment(
                ModelLoadRisk.ELEVATED,
                "Мало запаса свободной ОЗУ относительно размера файла. Возможна нехватка памяти."
            )
            else -> ModelLoadAssessment(
                ModelLoadRisk.NORMAL,
                "По размеру файла есть запас свободной ОЗУ. Это не гарантирует совместимость модели."
            )
        }
    }
}
