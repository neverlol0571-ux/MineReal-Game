package studio.minereal.game.core

import kotlinx.coroutines.flow.collect

data class TaskBatchResult(val completed: Int, val failed: Int, val remaining: Int)

/**
 * Runs queued project tasks through the selected generation provider (local GGUF or remote gateway).
 * Agent roles are bounded prompt profiles, not separate model processes.
 * Explicit generated FILE blocks are applied through bounded workspace tools.
 * Generated code is never executed and no build is claimed.
 */
class LocalTaskExecutionService(
    private val orchestrator: StudioTaskOrchestrator,
    private val conversations: ConversationStore,
    private val generation: TaskGenerationProvider,
    private val workspace: ProjectWorkspaceTools,
    backups: ProjectFileBackupStore,
    private val memory: ProjectMemoryStore
) {
    private val fileExecutor = AgentWorkspaceExecutor(workspace, backups)
    /** Ask the selected generation provider for a bounded DAG plan, validate it, then persist it in one ledger write. */
    suspend fun planAndQueue(projectId: String, goal: String): List<StudioTask> {
        require(projectId.isNotBlank()) { "Сначала выбери проект" }
        require(goal.isNotBlank() && goal.length <= 8000) { "Опиши задачу (до 8000 символов)" }
        val chat = conversations.createSession("План разработки · " + goal.take(48))
        val request = """
            Ты — планировщик команды MineReal_Studio из семи специализированных ролей. Составь исполнимый план для одной локальной LLM, которая выполняет задачи строго последовательно.
            Верни только JSON-массив от 3 до 8 объектов, без Markdown и пояснений.
            Каждый объект имеет поля: "role" (programmer_core, programmer_ui, programmer_integration, universal, tester_functional, tester_regression, researcher), "task" (конкретное самостоятельное задание на русском), "dependsOn" (массив нулевых индексов только более ранних этапов).
            Роли: programmer_core — логика и архитектура ядра; programmer_ui — Compose/UI и UX; programmer_integration — интеграции, хранение и взаимодействие модулей; universal — универсальный ведущий помощник уровня сильной coding-модели, анализирует задачу и сводит решения; tester_functional — функциональные и негативные проверки; tester_regression — регрессия, надёжность, приватность и границы безопасности; researcher — исследует варианты по доступным материалам проекта и знаниям модели, сравнивает компромиссы и не выдумывает внешние источники.
            Включи реализацию и хотя бы один этап тестирования. Назначай роли по делу; используй все семь, когда масштаб задачи оправдывает это, но не создавай искусственные этапы ради количества.
            Каждый этап должен иметь проверяемый результат. Не заявляй о выполненных тестах или сборке. Не создавай циклических зависимостей.
            ЦЕЛЬ ПОЛЬЗОВАТЕЛЯ:
            $goal
        """.trimIndent()
        val output = StringBuilder()
        generation.stream(chat.id, request, 1800, projectId).collect { output.append(it) }
        require(output.isNotBlank()) { "Модель не сформировала план" }
        val plan = TaskPlanParser.parse(output.toString())
        return orchestrator.enqueuePlan(projectId, plan)
    }
    suspend fun runBatch(projectId: String, maxTasks: Int = 6): TaskBatchResult {
        require(projectId.isNotBlank())
        require(maxTasks in 1..12)
        // Recover tasks left RUNNING by Android process reclamation or a crash.
        orchestrator.recoverInterruptedTasks(projectId)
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
                    "programmer_core" -> "Роль: программист ядра. Проектируй и реализуй бизнес-логику, модели данных, алгоритмы и устойчивые API модулей."
                    "programmer_ui" -> "Роль: программист интерфейса. Реализуй Compose UI, состояния, доступность, адаптивность и понятные UX-сценарии."
                    "programmer_integration" -> "Роль: программист интеграции. Соедини модули, хранилища и API; проверь обработку ошибок, совместимость и миграции."
                    "universal" -> "Роль: универсальный помощник и ведущий разработчик. Анализируй задачу целиком, сравнивай решения, координируй роли и формируй согласованный результат."
                    "tester_functional" -> "Роль: функциональный тестировщик. Подготовь позитивные, негативные и граничные сценарии, критерии приёмки и воспроизводимые проверки."
                    "tester_regression" -> "Роль: тестировщик регрессии и безопасности. Ищи побочные эффекты, нарушения совместимости, проблемы надёжности, приватности и границ доверия."
                    "researcher" -> "Роль: исследователь. Изучи доступные файлы и документацию проекта, сравни варианты, ограничения и риски. Не выдумывай источники или результаты внешнего поиска."
                    else -> "Роль агента. Выполни назначенную задачу и явно обозначь ограничения."
                }
                val memoryContext = memory.contextForProject(projectId).take(7000)
                // A failed directory listing must stop this task. Treating an I/O
                // failure as an empty project would make the model work without context.
                val projectFiles = workspace.list(projectId).take(16)
                val fileContext = buildString {
                    appendLine("Доступные файлы проекта (первый уровень):")
                    projectFiles.forEach { appendLine("- ${it.path}${if (it.directory) "/" else " (${it.sizeBytes} байт)"}") }
                    val relevant = projectFiles.filter { entry ->
                        !entry.directory && entry.sizeBytes in 1..12000 &&
                            (entry.path.endsWith(".md", true) ||
                             ((task.roleId == "tester_functional" || task.roleId == "tester_regression") && (entry.path.endsWith(".kt", true) ||
                              entry.path.endsWith(".java", true) || entry.path.endsWith(".gradle.kts", true) ||
                              entry.path.endsWith(".gradle", true) || entry.path.endsWith(".xml", true))))
                    }.take(if (task.roleId == "tester_functional" || task.roleId == "tester_regression") 5 else 2)
                    var budget = if (task.roleId == "tester_functional" || task.roleId == "tester_regression") 18000 else 8000
                    relevant.forEach { entry ->
                        if (budget > 0) {
                            val content = workspace.read(projectId, entry.path)
                            val excerpt = content.take(minOf(6000, budget))
                            appendLine("\nФрагмент ${entry.path}:")
                            appendLine(excerpt)
                            budget -= excerpt.length
                        }
                    }
                }
                val qaEvidence = if (task.roleId == "tester_functional" || task.roleId == "tester_regression" || task.roleId == "researcher") {
                    val readiness = BuildReadinessAnalyzer(workspace).inspect(projectId).render()
                    val dependencies = ProjectDependencyAnalyzer(workspace).inspect(projectId).render()
                    "\nСТАТИЧЕСКАЯ ПРОВЕРКА РАБОЧЕЙ ОБЛАСТИ (не запускала код и тесты):\n" +
                        readiness + "\n\n" + dependencies
                } else ""
                val request = """
                    Ты — ${role.title} внутри MineReal-Game.
                    Если задача требует создать или изменить файлы, верни каждый файл отдельным блоком строго такого вида:
                    <<<FILE: относительный/путь/файла.ext>>>
                    полное содержимое файла
                    <<<END_FILE>>>
                    Не добавляй Markdown-ограждения внутрь файловых блоков. Разрешены только текстовые файлы проекта.
                    Не используй абсолютные пути, ../, команды оболочки или инструкции по запуску.
                    Максимум 6 файлов. Не утверждай, что запускал код, собирал APK или проводил тесты.
                    Если файловые изменения не нужны, верни обычный структурированный ответ.

                    $memoryContext

                    $fileContext

                    ${if (!task.error.isNullOrBlank()) "ПРЕДЫДУЩАЯ ОШИБКА И ПЛАН ВОССТАНОВЛЕНИЯ (обязательно учти):\n${task.error}\n" else ""}

                    ЗАДАЧА:
                    ${task.prompt}
                """.trimIndent()
                // A fully persisted response is replayed without another model call.
                // Partial progress is only continuation context; it is never applied as FILE output.
                val output = StringBuilder()
                if (task.outputReady && task.progress.isNotBlank()) {
                    output.append(task.progress)
                } else {
                    if (task.progress.isNotBlank()) output.append(task.progress)
                    val resumeContext = if (task.progress.isNotBlank()) """
                        ПРЕДЫДУЩИЙ НЕПОЛНЫЙ ФРАГМЕНТ ОТВЕТА (это НЕ готовый результат и НЕ применяй его отдельно):
                        ${task.progress}
                        Продолжи генерацию с места остановки. Не повторяй уже выданный текст. Верни недостающую часть ответа.
                    """.trimIndent() else ""
                    val generationRequest = "$instruction\n\n$request\n\n$resumeContext"
                    var nextCheckpoint = output.length + 2048
                    generation.stream(chat.id, generationRequest, 2048, projectId).collect { chunk ->
                        output.append(chunk)
                        if (output.length >= nextCheckpoint) {
                            orchestrator.checkpoint(task.id, output.toString())
                            nextCheckpoint = output.length + 2048
                        }
                    }
                    if (output.isBlank()) error("Модель вернула пустой результат")
                    // Commit the complete response before parsing/applying FILE blocks.
                    orchestrator.checkpoint(task.id, output.toString(), outputReady = true)
                }
                if (output.isBlank()) error("Модель вернула пустой результат")
                val applied = fileExecutor.apply(projectId, output.toString(), 6)
                if (applied.rejected.isNotEmpty()) {
                    error("Invalid FILE block output: " + applied.rejected.joinToString("; "))
                }
                orchestrator.complete(task.id, output.toString() + "\n\n" + applied.summary)
                completed++
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) {
                    runCatching { orchestrator.cancel(task.id) }
                    throw error
                }
                val diagnostic = TaskFailureClassifier.classify(error)
                val failureText = diagnostic.recoveryPrompt()
                try {
                    orchestrator.fail(
                        task.id,
                        failureText,
                        retry = diagnostic.kind.retryable,
                        retryRoleId = if (diagnostic.retryAsEngineer) "programmer_core" else task.roleId
                    )
                } catch (ledgerError: Throwable) {
                    // Do not hide a failed durable transition: the caller must know
                    // that the task's recovery state could not be persisted.
                    ledgerError.addSuppressed(error)
                    throw ledgerError
                }
                failed++
            }
        }
        val remaining = orchestrator.tasks(projectId).count {
            it.state == StudioTaskState.QUEUED || it.state == StudioTaskState.BLOCKED
        }
        return TaskBatchResult(completed, failed, remaining)
    }
}
