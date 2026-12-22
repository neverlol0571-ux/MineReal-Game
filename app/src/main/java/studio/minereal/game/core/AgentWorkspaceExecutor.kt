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

    @Synchronized
    fun apply(projectId: String, generatedText: String, maxFiles: Int = 6): ApplyResult {
        val parsed = parser.parse(generatedText, maxFiles)
        val rejected = parsed.rejected.toMutableList()
        // Never apply a valid subset when any block in the same model response is invalid.
        if (rejected.isNotEmpty()) {
            rejected += "Весь пакет файлов отклонён; исправь формат и отправь его заново."
            return ApplyResult(emptyList(), rejected, null)
        }
        if (parsed.files.isEmpty()) return ApplyResult(emptyList(), emptyList(), null)

        val backup = try {
            backups.create(projectId, parsed.files.map { it.path })
        } catch (error: Exception) {
            rejected += "Пакет не применён: не удалось создать резервную копию (${error.message ?: "ошибка"})."
            return ApplyResult(emptyList(), rejected, null)
        }
        if (!backups.matchesCurrentState(projectId, backup.id)) {
            rejected += "Обнаружен конфликт: файлы изменились после создания резервной копии. Изменения агента не применены."
            return ApplyResult(emptyList(), rejected, backup.id)
        }

        val written = mutableListOf<String>()
        for (block in parsed.files) {
            val result = workspace.write(projectId, block.path, block.content)
            if (result.success) {
                written += block.path
                continue
            }
            rejected += block.path + " (" + result.message + ")"
            val rollback = runCatching { backups.restore(projectId, backup.id) }
            if (rollback.isSuccess) {
                rejected += "Пакет отменён: исходное состояние файлов восстановлено."
            } else {
                rejected += "КРИТИЧЕСКАЯ ОШИБКА: автоматический откат не завершился: " +
                    (rollback.exceptionOrNull()?.message ?: "неизвестная ошибка")
            }
            written.clear()
            break
        }
        return ApplyResult(written, rejected, backup.id)
    }
}
