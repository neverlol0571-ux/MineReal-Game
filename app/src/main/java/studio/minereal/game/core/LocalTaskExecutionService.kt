package studio.minereal.game.core

import kotlinx.coroutines.flow.collect

data class TaskBatchResult(val completed: Int, val failed: Int, val remaining: Int)

/**
 * Runs queued project tasks through the one loaded local model context.
 * Agent roles are bounded prompt profiles, not separate model processes.
 * Generated output is recorded as a task result; file edits/builds are not
 * performed until a separately permissioned workspace tool layer exists.
 */
class LocalTaskExecutionService(
    private val orchestrator: StudioTaskOrchestrator,
    private val conversations: ConversationStore,
    private val generation: GenerationCoordinator
) {
    suspend fun runBatch(projectId: String, maxTasks: Int = 6): TaskBatchResult {
        require(projectId.isNotBlank())
        require(maxTasks in 1..12)
        var completed = 0
        var failed = 0
        for (iteration in 0 until maxTasks) {
            val task = orchestrator.residentAgents.asSequence()
                .mapNotNull { slot -> orchestrator.claimNext(projectId, slot.roleId) }
                .firstOrNull() ?: break
            try {
                val chat = conversations.createSession("Задача ${task.id.take(8)} · ${task.roleId}")
                val role = orchestrator.residentAgents.first { it.roleId == task.roleId }
                val instruction = when (task.roleId) {
                    "architect" -> "Роль: архитектор. Сформируй архитектуру, компоненты, интерфейсы и риски."
                    "engineer" -> "Роль: инженер. Предложи конкретную реализацию, файлы, алгоритмы и кодовые фрагменты при необходимости."
                    "qa" -> "Роль: тестировщик. Составь проверяемые сценарии, критерии приёмки, негативные и регрессионные проверки."
                    "security" -> "Роль: специалист безопасности. Проверь границы доверия, приватность, разрешения, ввод и безопасные ограничения."
                    else -> "Роль: главный разработчик. Скоординируй решение, сформируй итоговый план и критерии готовности."
                }
                val request = """
                    Ты — ${role.title} внутри MineReal-Game.
                    Работаешь только с предоставленным описанием. Не утверждай, что запускал код,
                    изменял файлы, собирал APK или проводил тесты, если это не было реально сделано.
                    Отделяй готовые предложения от непроверенных предположений.
                    Верни структурированный результат с конкретными действиями и критериями проверки.

                    ЗАДАЧА:
                    ${task.prompt}
                """.trimIndent()
                val output = StringBuilder()
                generation.stream(chat.id, "$instruction\n\n$request", 1024).collect { output.append(it) }
                if (output.isBlank()) error("Модель вернула пустой результат")
                orchestrator.complete(task.id, output.toString())
                completed++
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) {
                    runCatching { orchestrator.cancel(task.id) }
                    throw error
                }
                runCatching { orchestrator.fail(task.id, error.message ?: "Ошибка локальной генерации") }
                failed++
            }
        }
        val remaining = orchestrator.tasks(projectId).count {
            it.state == StudioTaskState.QUEUED || it.state == StudioTaskState.BLOCKED
        }
        return TaskBatchResult(completed, failed, remaining)
    }
}
