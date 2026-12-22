package studio.minereal.game.core

/**
 * Applies only explicitly marked text-file blocks returned by the local model.
 * No commands are executed and all writes pass through ProjectWorkspaceTools.
 */
class AgentWorkspaceExecutor(private val workspace: ProjectWorkspaceTools) {
    data class ApplyResult(val written: List<String>, val rejected: List<String>) {
        val summary: String
            get() = buildString {
                if (written.isNotEmpty()) append("Созданы/обновлены файлы: ").append(written.joinToString()).append(". ")
                if (rejected.isNotEmpty()) append("Отклонены блоки: ").append(rejected.joinToString()).append(". ")
                if (written.isEmpty() && rejected.isEmpty()) append("Модель не вернула файловых блоков; сохранён только текстовый результат.")
            }
    }

    fun apply(projectId: String, generatedText: String, maxFiles: Int = 6): ApplyResult {
        require(maxFiles in 1..12)
        val marker = Regex("(?s)<<<FILE:\\s*([^>\\r\\n]+)>>>\\s*\\n(.*?)\\n<<<END_FILE>>>")
        val matches = marker.findAll(generatedText).take(maxFiles + 1).toList()
        val written = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        matches.take(maxFiles).forEach { match ->
            val path = match.groupValues[1].trim()
            val body = match.groupValues[2]
            val result = workspace.write(projectId, path, body)
            if (result.success) written += path else rejected += "$path (${result.message})"
        }
        if (matches.size > maxFiles) rejected += "превышен лимит файлов ($maxFiles)"
        return ApplyResult(written, rejected)
    }
}
