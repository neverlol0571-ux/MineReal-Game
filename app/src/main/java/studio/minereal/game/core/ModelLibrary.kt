package studio.minereal.game.core

import java.util.Locale

/**
 * Metadata for the model library. The manifest contains metadata only; model weights are
 * downloaded on demand and remain on device after being disabled.
 */
enum class ModelCategory { TEXT, MEDIA, GAME, AGENT }

enum class ModelQuantization {
    Q2_K, Q3_K_S, Q3_K_M, Q3_K_L, Q4_0, Q4_1, Q4_K_S, Q4_K_M,
    Q5_0, Q5_1, Q5_K_S, Q5_K_M, Q6_K, Q8_0, F16, BF16, UNKNOWN;

    companion object {
        fun parse(value: String): ModelQuantization =
            entries.firstOrNull { it.name.equals(value.trim().replace('-', '_'), true) } ?: UNKNOWN
    }
}

data class ModelLibraryEntry(
    val id: String,
    val displayName: String,
    val publisher: String,
    val category: ModelCategory,
    /** Parameter count in billions, e.g. 7.0 for a 7B model. */
    val parametersBillions: Double,
    val quantization: ModelQuantization,
    /** Exact downloadable artifact size; null means the provider has not supplied it. */
    val downloadBytes: Long?,
    /** Estimated RAM requirement is advisory and must not be treated as a guarantee. */
    val estimatedRamMb: Int?,
    val contextLength: Int?,
    val architecture: String,
    val format: String = "GGUF",
    val languageTags: Set<String> = emptySet(),
    val capabilities: Set<String> = emptySet(),
    val license: String,
    val sourceName: String,
    val downloadUrl: String,
    val sha256: String,
    val recommendedFor: Set<String> = emptySet()
) {
    fun validate(): String? {
        if (!id.matches(Regex("[a-zA-Z0-9._-]{1,120}"))) return "Некорректный ID модели"
        if (displayName.isBlank() || publisher.isBlank()) return "Не указано имя модели или издатель"
        if (!parametersBillions.isFinite() || parametersBillions <= 0.0) return "Некорректное число параметров"
        if (downloadBytes == null || downloadBytes <= 0L) return "Не указан точный размер файла"
        if (estimatedRamMb == null || estimatedRamMb <= 0) return "Не указана оценка требуемой ОЗУ"
        if (contextLength != null && contextLength <= 0) return "Некорректный контекст"
        if (architecture.isBlank() || license.isBlank() || sourceName.isBlank()) return "Не заполнены сведения об архитектуре, лицензии или источнике"
        val sourceUri = runCatching { java.net.URI(downloadUrl) }.getOrNull()
        if (!downloadUrl.startsWith("https://", true) || !sourceUri?.scheme.equals("https", true) ||
            sourceUri.host.isNullOrBlank() || sourceUri.userInfo != null) {
            return "Разрешён только корректный HTTPS-адрес без встроенных учётных данных"
        }
        if (!sha256.matches(Regex("[a-fA-F0-9]{64}"))) return "Нет корректной SHA-256 контрольной суммы"
        return null
    }
}

data class ModelLibrarySnapshot(
    val entries: List<ModelLibraryEntry>,
    val sourceVersion: String,
    val fetchedAtEpochMs: Long
) {
    fun byCategory(category: ModelCategory): List<ModelLibraryEntry> =
        entries.filter { it.category == category }

    fun search(query: String): List<ModelLibraryEntry> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return entries
        return entries.filter {
            it.displayName.lowercase(Locale.ROOT).contains(q) ||
                it.publisher.lowercase(Locale.ROOT).contains(q) ||
                it.architecture.lowercase(Locale.ROOT).contains(q) ||
                it.capabilities.any { capability -> capability.lowercase(Locale.ROOT).contains(q) }
        }
    }

    /** Rejects duplicate IDs and any entry without verifiable download metadata. */
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (sourceVersion.isBlank()) errors += "Не указана версия каталога"
        entries.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach {
            errors += "Повторяющийся ID модели: $it"
        }
        entries.forEach { entry ->
            entry.validate()?.let { errors += "${entry.id}: $it" }
        }
        return errors
    }
}

/**
 * User selection for the main developer agent. The main model is separate from up to seven
 * optional helper agents. Only installed models can be enabled; disabling never deletes weights.
 */
data class DeveloperAgentSelection(
    val mainModelId: String = "f16-7b",
    val enabledHelperModelIds: Set<String> = emptySet()
) {
    fun validate(installedModelIds: Set<String>): String? {
        if (mainModelId !in installedModelIds) return "Сначала установи основную модель разработчика"
        if (enabledHelperModelIds.size > MAX_HELPERS) return "Можно включить не более $MAX_HELPERS агентов-помощников"
        if (enabledHelperModelIds.any { it !in installedModelIds }) return "Сначала загрузи выбранные модели-помощники"
        if (mainModelId in enabledHelperModelIds) return "Основная модель не может быть собственным помощником"
        return null
    }

    companion object { const val MAX_HELPERS = 7 }
}

/** Storage states deliberately distinguish downloaded weights from the enabled runtime state. */
enum class ModelInstallState { NOT_INSTALLED, DOWNLOADING, VERIFYING, INSTALLED, FAILED }

data class ModelRuntimeToggle(
    val modelId: String,
    val installState: ModelInstallState,
    val enabled: Boolean
) {
    fun validate(): String? = when {
        modelId.isBlank() -> "Пустой ID модели"
        enabled && installState != ModelInstallState.INSTALLED ->
            "Нельзя включить модель до полной загрузки и проверки"
        else -> null
    }

    /** Disabling changes runtime availability only; installed weights remain untouched. */
    fun setEnabled(value: Boolean): Result<ModelRuntimeToggle> {
        val updated = copy(enabled = value)
        val error = updated.validate()
        return if (error == null) Result.success(updated) else Result.failure(IllegalStateException(error))
    }

    /** A removed/corrupt artifact cannot remain enabled in the persisted selection. */
    fun withInstallState(state: ModelInstallState): ModelRuntimeToggle =
        copy(installState = state, enabled = enabled && state == ModelInstallState.INSTALLED)
}
