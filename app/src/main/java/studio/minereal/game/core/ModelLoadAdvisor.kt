package studio.minereal.game.core

enum class ModelLoadRisk { UNKNOWN, NORMAL, ELEVATED, HIGH, DEFER }

data class ModelLoadAssessment(
    val risk: ModelLoadRisk,
    val message: String
)

/**
 * Advisory preflight only. GGUF file size is not equal to peak inference RAM:
 * mmap can keep the file-backed weights demand-paged, while active tensor pages,
 * KV cache, backend allocations and other apps still consume physical memory.
 * This class never claims that a model is compatible and never blocks loading.
 */
object ModelLoadAdvisor {
    fun assess(
        modelSizeBytes: Long,
        availableRamMb: Long,
        lowMemory: Boolean,
        thermalStatus: Int,
        usesMemoryMapping: Boolean = true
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

        // Saturate instead of overflowing when a caller supplies an extreme measurement.
        val bytesPerMb = 1024L * 1024L
        val availableBytes = if (availableRamMb > Long.MAX_VALUE / bytesPerMb) {
            Long.MAX_VALUE
        } else {
            availableRamMb * bytesPerMb
        }
        val elevatedThreshold = (availableBytes / 100L) * 65L +
            (availableBytes % 100L) * 65L / 100L
        if (usesMemoryMapping && modelSizeBytes > availableBytes) {
            return ModelLoadAssessment(
                ModelLoadRisk.ELEVATED,
                "Файл больше свободной ОЗУ, но при mmap это не равно требуемой оперативной памяти: веса отображаются и подгружаются страницами. Нужны запас ОЗУ для активных страниц, KV-cache и буферов; совместимость не гарантирована."
            )
        }
        if (modelSizeBytes > availableBytes) {
            return ModelLoadAssessment(
                ModelLoadRisk.HIGH,
                "Без mmap размер файла превышает текущий объём свободной ОЗУ. Загрузка может не удаться."
            )
        }
        return if (modelSizeBytes > elevatedThreshold) {
            ModelLoadAssessment(
                ModelLoadRisk.ELEVATED,
                "Размер модели близок к свободной ОЗУ. Оставь запас для KV-cache, вычислительных буферов и Android."
            )
        } else {
            ModelLoadAssessment(
                ModelLoadRisk.NORMAL,
                "По размеру файла есть предварительный запас свободной ОЗУ. Это не гарантирует совместимость модели."
            )
        }
    }
}
