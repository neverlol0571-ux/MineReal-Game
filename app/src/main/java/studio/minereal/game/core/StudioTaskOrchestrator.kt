package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

enum class StudioTaskState { QUEUED, RUNNING, BLOCKED, COMPLETED, FAILED, CANCELLED }

data class StudioTask(
    val id: String,
    val projectId: String,
    val prompt: String,
    val roleId: String,
    val state: StudioTaskState,
    val dependencies: List<String>,
    val attempts: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val result: String? = null,
    val error: String? = null,
    val progress: String = "",
    val outputReady: Boolean = false
)

data class AgentSlot(val roleId: String, val title: String, val temporary: Boolean = false)

/**
 * Durable orchestration ledger. It plans and tracks work; it does not pretend to
 * execute generated code or launch independent LLM instances.
 * All state is app-private and every transition is validated.
 */
class StudioTaskOrchestrator internal constructor(private val root: File) {
    constructor(context: Context) : this(File(context.filesDir, "minereal_workspace/orchestrator"))

    companion object {
        private const val MAX_LEDGER_BYTES = 8 * 1024 * 1024L
        private const val MAX_TASKS = 5000
    }

    init {
        if (!root.exists() && !root.mkdirs()) throw IOException("Не удалось создать каталог очереди задач")
        if (!root.isDirectory) throw IOException("Каталог очереди задач недоступен")
    }
    private val ledger = File(root, "tasks.json")
    private val events = File(root, "events.jsonl")
    private val maxAttempts = 3
    @Volatile var eventLogWarning: String? = null
        private set

    /** Seven logical roles share one native model context and therefore run sequentially. */
    val residentAgents: List<AgentSlot> = listOf(
        AgentSlot("programmer_core", "Программист · ядро"),
        AgentSlot("programmer_ui", "Программист · интерфейс"),
        AgentSlot("programmer_integration", "Программист · интеграция"),
        AgentSlot("universal", "Универсальный помощник"),
        AgentSlot("tester_functional", "Тестировщик · функции"),
        AgentSlot("tester_regression", "Тестировщик · регрессия и безопасность"),
        AgentSlot("researcher", "Исследователь")
    )

    /** Map persisted identifiers from older app versions without losing queued work. */
    private fun migrateRoleId(roleId: String): String = when (roleId) {
        "lead" -> "universal"
        "architect" -> "researcher"
        "engineer" -> "programmer_core"
        "qa" -> "tester_functional"
        "security" -> "tester_regression"
        else -> roleId
    }

    @Synchronized
    private fun read(): JSONArray {
        if (!ledger.exists()) return JSONArray()
        if (!ledger.isFile) throw IOException("Файл очереди задач недоступен")
        if (ledger.length() > MAX_LEDGER_BYTES) throw IOException("Файл очереди задач превышает безопасный размер; исходник сохранён")
        val array = try { JSONArray(ledger.readText(Charsets.UTF_8)) } catch (error: Exception) {
            throw IOException("Не удалось прочитать очередь задач; исходный файл сохранён", error)
        }
        if (array.length() > MAX_TASKS) throw IOException("В очереди больше $MAX_TASKS задач; исходный файл сохранён")
        return array
    }

    @Synchronized
    private fun write(array: JSONArray) {
        if (array.length() > MAX_TASKS) throw IOException("Достигнут лимит задач")
        val temp = File(root, "tasks.json.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(array.toString(2).toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(temp.toPath(), ledger.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(temp.toPath(), ledger.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun decode(o: JSONObject): StudioTask {
        val id = o.getString("id")
        val projectId = o.getString("projectId")
        val prompt = o.getString("prompt")
        val roleId = migrateRoleId(o.getString("roleId"))
        val state = try { StudioTaskState.valueOf(o.getString("state")) } catch (error: Exception) {
            throw IOException("Неизвестное состояние задачи $id; исходный файл сохранён", error)
        }
        val deps = o.getJSONArray("dependencies")
        val dependencies = (0 until deps.length()).map { deps.getString(it) }
        val attempts = o.getInt("attempts")
        val createdAt = o.getLong("createdAt")
        val updatedAt = o.getLong("updatedAt")
        if (id.isBlank() || projectId.isBlank() || prompt.isBlank() || roleId.isBlank() ||
            attempts !in 0..maxAttempts || createdAt < 0L || updatedAt < createdAt ||
            dependencies.any { it.isBlank() } || dependencies.distinct().size != dependencies.size) {
            throw IOException("Повреждена запись задачи $id; исходный файл сохранён")
        }
        return StudioTask(id, projectId, prompt, roleId, state, dependencies, attempts,
            createdAt, updatedAt, o.optString("result").takeIf { it.isNotBlank() },
            o.optString("error").takeIf { it.isNotBlank() },
            o.optString("progress"),
            o.optBoolean("outputReady", false))
    }

    private fun encode(t: StudioTask) = JSONObject()
        .put("id", t.id).put("projectId", t.projectId).put("prompt", t.prompt)
        .put("roleId", t.roleId).put("state", t.state.name)
        .put("dependencies", JSONArray(t.dependencies)).put("attempts", t.attempts)
        .put("createdAt", t.createdAt).put("updatedAt", t.updatedAt)
        .put("result", t.result ?: "").put("error", t.error ?: "")
        .put("progress", t.progress).put("outputReady", t.outputReady)

    @Synchronized
    fun tasks(projectId: String? = null): List<StudioTask> {
        val snapshot = read()
        return (0 until snapshot.length()).map { i ->
            val item = snapshot.optJSONObject(i)
                ?: throw IOException("Повреждена запись №${i + 1} в очереди; исходный файл сохранён")
            try { decode(item) } catch (error: Exception) {
                if (error is IOException) throw error
                throw IOException("Не удалось прочитать задачу №${i + 1}; исходный файл сохранён", error)
            }
        }.also { all ->
            val byId = all.associateBy { it.id }
            if (byId.size != all.size) throw IOException("В очереди обнаружены повторяющиеся ID задач; исходный файл сохранён")
            all.forEach { task ->
                if (residentAgents.none { it.roleId == task.roleId }) {
                    throw IOException("У задачи ${task.id} указана неизвестная роль агента; исходный файл сохранён")
                }
                task.dependencies.forEach { dependencyId ->
                    val dependency = byId[dependencyId]
                        ?: throw IOException("У задачи ${task.id} отсутствует зависимость $dependencyId; исходный файл сохранён")
                    if (dependency.projectId != task.projectId || dependency.id == task.id) {
                        throw IOException("У задачи ${task.id} некорректная зависимость $dependencyId; исходный файл сохранён")
                    }
                }
            }
            // Validate the complete dependency graph, not just each edge.
            val visiting = HashSet<String>()
            val visited = HashSet<String>()
            fun visit(taskId: String) {
                if (taskId in visited) return
                if (!visiting.add(taskId)) throw IOException("В очереди обнаружен цикл зависимостей; исходный файл сохранён")
                byId.getValue(taskId).dependencies.forEach(::visit)
                visiting.remove(taskId)
                visited.add(taskId)
            }
            all.forEach { visit(it.id) }
        }.filter { projectId == null || it.projectId == projectId }
            .sortedBy { it.createdAt }
    }

    /**
     * A process death can leave a durable task in RUNNING forever. On the next
     * batch start, return those interrupted tasks to QUEUED without consuming a
     * retry attempt; generation did not necessarily fail and can be resumed.
     */
    @Synchronized
    fun recoverInterruptedTasks(projectId: String? = null): Int {
        val array = read()
        // Validate the complete ledger before changing any task or writing audit events.
        tasks()
        var recovered = 0
        val recoveredIds = ArrayList<String>()
        for (index in 0 until array.length()) {
            val item = try { decode(array.getJSONObject(index)) } catch (error: Exception) {
                if (error is IOException) throw error
                throw IOException("Не удалось восстановить задачу №${index + 1}; исходный файл сохранён", error)
            }
            if (item.state != StudioTaskState.RUNNING || (projectId != null && item.projectId != projectId)) continue
            val updated = item.copy(
                state = StudioTaskState.QUEUED,
                error = "Предыдущее выполнение было прервано; задача возвращена в очередь.",
                updatedAt = System.currentTimeMillis()
            )
            array.put(index, encode(updated))
            recoveredIds += item.id
            recovered++
        }
        if (recovered > 0) {
            write(array)
            recoveredIds.forEach { record("recovered_after_process_stop", it, "RUNNING->QUEUED") }
        }
        // Also reconcile a crash that happened after saving a prerequisite
        // but before its dependents were released or marked failed.
        if (projectId == null) {
            tasks().map { it.projectId }.distinct().forEach(::refreshBlocked)
        } else {
            refreshBlocked(projectId)
        }
        return recovered
    }

    @Synchronized
    fun enqueue(projectId: String, prompt: String, roleId: String = "universal", dependencies: List<String> = emptyList()): StudioTask {
        require(projectId.isNotBlank()) { "Не указан проект" }
        require(prompt.isNotBlank()) { "Описание задачи пустое" }
        require(residentAgents.any { it.roleId == roleId }) { "Неизвестная роль агента" }
        val current = tasks()
        val known = current.associateBy { it.id }
        require(dependencies.distinct().size == dependencies.size) { "Повторяются зависимости" }
        require(dependencies.none { it !in known }) { "Зависимость не найдена" }
        require(dependencies.all { known[it]?.projectId == projectId }) { "Зависимости должны относиться к тому же проекту" }
        val now = System.currentTimeMillis()
        val task = StudioTask(UUID.randomUUID().toString(), projectId, prompt.trim().take(12000),
            roleId, if (dependencies.any { known[it]?.state != StudioTaskState.COMPLETED }) StudioTaskState.BLOCKED else StudioTaskState.QUEUED,
            dependencies, 0, now, now)
        val array = read().put(encode(task))
        write(array)
        record("created", task.id, "role=$roleId")
        return task
    }

    /** Atomically inserts a bounded DAG plan; dependencies can only point backward. */
    @Synchronized
    fun enqueuePlan(projectId: String, plan: List<PlannedAgentTask>): List<StudioTask> {
        require(projectId.isNotBlank()) { "Не указан проект" }
        require(plan.size in 2..8) { "Недопустимый размер плана" }
        require(plan.any { it.roleId == "tester_functional" || it.roleId == "tester_regression" }) { "План должен содержать этап проверки качества" }
        val now = System.currentTimeMillis()
        val created = ArrayList<StudioTask>(plan.size)
        plan.forEachIndexed { index, item ->
            require(residentAgents.any { it.roleId == item.roleId }) { "Неизвестная роль агента" }
            require(item.prompt.isNotBlank() && item.prompt.length <= 3000) { "Некорректная задача плана" }
            require(item.dependencies.distinct().size == item.dependencies.size && item.dependencies.all { it in 0 until index }) { "План содержит циклическую или некорректную зависимость" }
            val dependencies = item.dependencies.map { created[it].id }
            created += StudioTask(UUID.randomUUID().toString(), projectId, item.prompt, item.roleId,
                if (dependencies.isEmpty()) StudioTaskState.QUEUED else StudioTaskState.BLOCKED,
                dependencies, 0, now, now)
        }
        tasks() // refuse to extend a ledger containing any malformed record
        val snapshot = read()
        created.forEach { snapshot.put(encode(it)) }
        write(snapshot)
        created.forEach { record("planned", it.id, "role=" + it.roleId + ";deps=" + it.dependencies.size) }
        return created
    }
    /** Claims only dependency-ready work; a task cannot be claimed twice. */
    @Synchronized
    fun claimNext(projectId: String, roleId: String): StudioTask? {
        require(residentAgents.any { it.roleId == roleId }) { "Неизвестная роль агента" }
        val all = tasks(projectId)
        val active = all.count { it.state == StudioTaskState.RUNNING }
        if (active >= 1) return null // one native model context: one active generation
        val candidate = all.firstOrNull {
            it.state == StudioTaskState.QUEUED && it.roleId == roleId &&
                it.dependencies.all { dep -> all.any { item -> item.id == dep && item.state == StudioTaskState.COMPLETED } }
        } ?: return null
        return transition(candidate.id, setOf(StudioTaskState.QUEUED), StudioTaskState.RUNNING)
    }

    /**
     * Persist resumable generation state. A ready output is a complete model
     * response that may be safely re-applied after a process death; partial
     * progress is context only and must never be treated as a finished FILE set.
     */
    @Synchronized
    fun checkpoint(taskId: String, progress: String, outputReady: Boolean = false): StudioTask {
        require(progress.length <= 50000) { "Контрольная точка превышает лимит" }
        if (outputReady) require(progress.isNotBlank()) { "Готовый результат не может быть пустым" }
        tasks()
        val array = read()
        val index = (0 until array.length()).firstOrNull { array.optJSONObject(it)?.optString("id") == taskId }
            ?: error("Задача не найдена")
        val old = decode(array.getJSONObject(index))
        require(old.state == StudioTaskState.RUNNING) { "Контрольную точку можно сохранить только для выполняемой задачи" }
        val updated = old.copy(progress = progress, outputReady = outputReady, updatedAt = System.currentTimeMillis())
        array.put(index, encode(updated))
        write(array)
        record(if (outputReady) "output_ready" else "checkpoint", taskId, "chars=" + progress.length)
        return updated
    }

    @Synchronized
    fun complete(taskId: String, result: String): StudioTask {
        require(result.isNotBlank()) { "Пустой результат задачи" }
        val done = transition(taskId, setOf(StudioTaskState.RUNNING), StudioTaskState.COMPLETED,
            result.take(50000), clearProgress = true)
        refreshBlocked(done.projectId)
        return done
    }

    @Synchronized
    fun fail(taskId: String, reason: String, retry: Boolean = true, retryRoleId: String = "programmer_core"): StudioTask {
        require(residentAgents.any { it.roleId == retryRoleId }) { "Неизвестная роль для повторной попытки" }
        val task = tasks().firstOrNull { it.id == taskId } ?: error("Задача не найдена")
        require(task.state == StudioTaskState.RUNNING) { "Задача не выполняется" }
        val canRetry = retry && task.attempts + 1 < maxAttempts
        val next = transition(taskId, setOf(StudioTaskState.RUNNING),
            if (canRetry) StudioTaskState.QUEUED else StudioTaskState.FAILED,
            errorMessage = reason.take(4000), incrementAttempts = true,
            roleId = if (canRetry) retryRoleId else task.roleId)
        if (!canRetry) refreshBlocked(next.projectId)
        return next
    }

    @Synchronized
    fun cancel(taskId: String): StudioTask {
        val cancelled = transition(taskId, setOf(StudioTaskState.QUEUED, StudioTaskState.BLOCKED, StudioTaskState.RUNNING),
            StudioTaskState.CANCELLED, errorMessage = "Отменено пользователем")
        refreshBlocked(cancelled.projectId)
        return cancelled
    }

    @Synchronized
    private fun transition(
        taskId: String,
        allowed: Set<StudioTaskState>,
        target: StudioTaskState,
        result: String? = null,
        errorMessage: String? = null,
        incrementAttempts: Boolean = false,
        roleId: String? = null,
        clearProgress: Boolean = false
    ): StudioTask {
        tasks() // validate every record before a state transition can rewrite the ledger
        val array = read()
        val index = (0 until array.length()).firstOrNull { array.optJSONObject(it)?.optString("id") == taskId }
            ?: error("Задача не найдена")
        val old = decode(array.getJSONObject(index))
        require(old.state in allowed) { "Недопустимый переход: ${old.state} → $target" }
        val now = System.currentTimeMillis()
        val updated = old.copy(state = target, roleId = roleId ?: old.roleId,
            result = result ?: old.result, error = errorMessage,
            progress = if (clearProgress) "" else old.progress,
            outputReady = if (clearProgress) false else old.outputReady,
            attempts = old.attempts + if (incrementAttempts) 1 else 0, updatedAt = now)
        array.put(index, encode(updated))
        write(array)
        record("transition", taskId, "${old.state}->$target")
        return updated
    }

    @Synchronized
    private fun refreshBlocked(projectId: String) {
        // Propagate terminal dependency failures through the DAG, then release
        // tasks only when every prerequisite has completed successfully.
        repeat(MAX_TASKS) {
            val all = tasks(projectId)
            val byId = all.associateBy { it.id }
            val blocked = all.filter { it.state == StudioTaskState.BLOCKED }
            val failedDependency = blocked.firstOrNull { task ->
                task.dependencies.any { byId[it]?.state == StudioTaskState.FAILED || byId[it]?.state == StudioTaskState.CANCELLED }
            }
            if (failedDependency != null) {
                transition(failedDependency.id, setOf(StudioTaskState.BLOCKED), StudioTaskState.FAILED,
                    errorMessage = "Зависимость завершилась ошибкой или была отменена.")
                return@repeat
            }
            val ready = blocked.firstOrNull { task ->
                task.dependencies.all { byId[it]?.state == StudioTaskState.COMPLETED }
            }
            if (ready != null) {
                transition(ready.id, setOf(StudioTaskState.BLOCKED), StudioTaskState.QUEUED)
                return@repeat
            }
            return
        }
        throw IOException("Превышен лимит распространения состояний очереди")
    }

    @Synchronized
    private fun record(type: String, taskId: String, detail: String) {
        try {
            FileOutputStream(events, true).use { stream ->
                stream.write((JSONObject().put("at", System.currentTimeMillis())
                    .put("type", type).put("taskId", taskId).put("detail", detail).toString() + "\n").toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
        } catch (error: Exception) {
            // The event log is diagnostic only. Never report a durable task
            // transition as failed after the ledger has already been committed.
            eventLogWarning = error.message ?: "Не удалось записать журнал событий"
        }
    }

    fun eventLog(): File = events
}
