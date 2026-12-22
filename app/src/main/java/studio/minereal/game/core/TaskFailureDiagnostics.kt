package studio.minereal.game.core

/** Stable categories for failures surfaced by local task execution. */
enum class TaskFailureKind(val title: String, val retryable: Boolean) {
    MODEL_RUNTIME("Локальная модель / inference", true),
    MEMORY_OR_THERMAL("Память или перегрев", true),
    WORKSPACE_IO("Файлы проекта / рабочая область", true),
    OUTPUT_PROTOCOL("Формат ответа агента", true),
    UNKNOWN("Неопределённая ошибка", true)
}

data class TaskFailureDiagnostic(
    val kind: TaskFailureKind,
    val message: String,
    val retryAsEngineer: Boolean = true
)

object TaskFailureClassifier {
    fun classify(error: Throwable): TaskFailureDiagnostic {
        val raw = (error.message ?: error::class.java.simpleName).trim().ifBlank { "Неизвестная ошибка" }
        val value = raw.lowercase()
        val kind = when {
            listOf("out of memory", "oom", "allocation failed", "не хватает памяти", "перегрев", "thermal").any { value.contains(it) } ->
                TaskFailureKind.MEMORY_OR_THERMAL
            listOf("gguf", "llama", "inference", "native", "модель", "generation").any { value.contains(it) } ->
                TaskFailureKind.MODEL_RUNTIME
            listOf("file block", "marker", "<<<file", "формат ответа", "блок файла").any { value.contains(it) } ->
                TaskFailureKind.OUTPUT_PROTOCOL
            listOf("file", "path", "workspace", "permission", "файл", "путь", "рабоч").any { value.contains(it) } ->
                TaskFailureKind.WORKSPACE_IO
            else -> TaskFailureKind.UNKNOWN
        }
        return TaskFailureDiagnostic(kind, raw.take(3000))
    }
}
