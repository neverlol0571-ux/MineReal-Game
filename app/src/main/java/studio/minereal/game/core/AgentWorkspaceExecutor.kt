package studio.minereal.game.core

/** Applies validated file blocks through the bounded project workspace API. */
class AgentWorkspaceExecutor(private val workspace: ProjectWorkspaceTools) {
    data class ApplyResult(val written: List<String>, val rejected: List<String>) {
        val summary: String
            get() = buildString {
                if (written.isNotEmpty()) append("Созданы/обновлены файлы: ").append(written.joinToString()).append(". ")
                if (rejected.isNotEmpty()) append("Отклонены блоки: ").append(rejected.joinToString()).append(". ")
                if (written.isEmpty() && rejected.isEmpty()) append("Модель не вернула файловых блоков; сохранён только текстовый результат.")
            }
    }
    private val parser = AgentFileBlockParser()
    fun apply(projectId: String, generatedText: String, maxFiles: Int = 6): ApplyResult {
        val parsed = parser.parse(generatedText, maxFiles)
        val written = mutableListOf<String>()
        val rejected = parsed.rejected.toMutableList()
        parsed.files.forEach { block ->
            val result = workspace.write(projectId, block.path, block.content)
            if (result.success) written += block.path else rejected += "${block.path} (${result.message})"
        }
        return ApplyResult(written, rejected)
    }
}