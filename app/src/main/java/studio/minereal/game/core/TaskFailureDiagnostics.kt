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
    val retryAsEngineer: Boolean = true,
    val recoverySteps: List<String> = emptyList()
) {
    /** Short, deterministic guidance; this is advice, not an automatic system action. */
    fun recoveryPrompt(): String = buildString {
        appendLine("ДИАГНОСТИКА ПРЕДЫДУЩЕЙ ПОПЫТКИ: ${kind.title}")
        appendLine(message)
        if (recoverySteps.isNotEmpty()) {
            appendLine("ПЛАН ВОССТАНОВЛЕНИЯ:")
            recoverySteps.forEachIndexed { index, step -> appendLine("${index + 1}. $step") }
        }
        append("Не повторяй прежний подход без изменений. Сначала устрани указанную причину, затем проверь согласованность результата.")
    }
}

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
        val steps = when (kind) {
            TaskFailureKind.MEMORY_OR_THERMAL -> listOf(
                "Сократи объём контекста и размер генерируемого ответа.",
                "Разбей изменение на меньшие независимые файлы, не увеличивая число одновременно выполняемых генераций.",
                "Не удаляй данные проекта и не меняй настройки устройства."
            )
            TaskFailureKind.MODEL_RUNTIME -> listOf(
                "Проверь, что выбранная GGUF-модель доступна и путь к ней корректен.",
                "Уменьши запрашиваемый объём генерации и избегай повторной загрузки модели без необходимости.",
                "Если ошибка сохраняется, верни понятный отчёт вместо выдуманного результата."
            )
            TaskFailureKind.OUTPUT_PROTOCOL -> listOf(
                "Верни каждый изменяемый файл отдельным блоком <<<FILE: относительный/путь>>> и <<<END_FILE>>>.",
                "Не добавляй Markdown-ограждения внутрь файлов и не превышай лимит файлов.",
                "Не используй абсолютные пути, ../ или команды запуска."
            )
            TaskFailureKind.WORKSPACE_IO -> listOf(
                "Проверь относительный путь, допустимое расширение и размер файла.",
                "Не обходи границы рабочей папки и не используй символические ссылки.",
                "При конфликте содержимого перечитай актуальный файл и подготовь совместимое изменение."
            )
            TaskFailureKind.UNKNOWN -> listOf(
                "Сначала локализуй причину по сообщению ошибки и текущему контексту.",
                "Сделай минимальное обратимое исправление и явно перечисли непроверенные предположения."
            )
        }
        return TaskFailureDiagnostic(kind, raw.take(3000), recoverySteps = steps)
    }
}
