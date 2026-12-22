package studio.minereal.game.core

/** Applies validated file blocks after persisting a pre-change snapshot. */
class AgentWorkspaceExecutor(
    private val workspace: ProjectWorkspaceTools,
    private val backups: ProjectFileBackupStore
) {
    data class ApplyResult(val written: List<String>, val rejected: List<String>, val backupId: String?) {
        val summary: String
            get() = buildString {
                if (written.isNotEmpty()) append("Созданы/обновлены файлы: ").append(written.joinToString()).append(". ")
                if (backupId != null) append("Резервная копия до изменений: ").append(backupId).append(". ")
                if (rejected.isNotEmpty()) append("Отклонены блоки: ").append(rejected.joinToString()).append(". ")
                if (written.isEmpty() && rejected.isEmpty()) append("Модель не вернула файловых блоков; сохранён только текстовый результат.")
            }
    }
    private val parser = AgentFileBlockParser()
    fun apply(projectId: String, generatedText: String, maxFiles: Int = 6): ApplyResult {
        val parsed = parser.parse(generatedText, maxFiles)
        val written = mutableListOf<String>()
        val rejected = parsed.rejected.toMutableList()
        // Treat malformed mixed output as one rejected transaction: never write only
        // the valid subset when the model also emitted unsafe or broken file blocks.
        if (rejected.isNotEmpty()) {
            rejected += "Весь пакет файлов отклонён; исправь формат и отправь его заново."
            return ApplyResult(emptyList(), rejected, null)
        }
        val backupId = if (parsed.files.isNotEmpty()) backups.create(projectId, parsed.files.map { it.path }).id else null
        if (backupId != null && !backups.matchesCurrentState(projectId, backupId)) {
            rejected += "Обнаружен конфликт: файлы изменились после создания резервной копии. Изменения агента не применены."
            return ApplyResult(emptyList(), rejected, backupId)
        }
        for (block in parsed.files) {
            val result = workspace.write(projectId, block.path, block.content)
            if (result.success) {
                written += block.path
            } else {
                rejected += block.path + " (" + result.message + ")"
                // A multi-file agent change is treated as one logical operation.
                // If any write fails, restore every path from the pre-change snapshot.
                val rollback = runCatching { backups.restore(projectId, backupId!!) }
                if (rollback.isSuccess) {
                    rejected += "Изменения отменены: восстановлено исходное состояние всех файлов."
                } else {
                    rejected += "ВНИМАНИЕ: автоматический откат не завершился: " +
                        (rollback.exceptionOrNull()?.message ?: "неизвестная ошибка")
                }
                written.clear()
                break
            }
        }
        return ApplyResult(written, rejected, backupId)
    }
}