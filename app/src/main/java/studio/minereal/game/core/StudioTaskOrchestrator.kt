package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    val error: String? = null
)

data class AgentSlot(val roleId: String, val title: String, val temporary: Boolean = false)

/**
 * Durable orchestration ledger. It plans and tracks work; it does not pretend to
 * execute generated code or launch independent LLM instances.
 * All state is app-private and every transition is validated.
 */
class StudioTaskOrchestrator(context: Context) {
    private val root = File(context.filesDir, "minereal_workspace/orchestrator").apply { mkdirs() }
    private val ledger = File(root, "tasks.json")
    private val events = File(root, "events.jsonl")
    private val maxAttempts = 3

    val residentAgents: List<AgentSlot> = listOf(
        AgentSlot("lead", "Главный разработчик"),
        AgentSlot("architect", "Архитектор"),
        AgentSlot("engineer", "Инженер"),
        AgentSlot("qa", "Тестировщик"),
        AgentSlot("security", "Специалист безопасности")
    )

    @Synchronized
    private fun read(): JSONArray = if (ledger.isFile) {
        runCatching { JSONArray(ledger.readText()) }.getOrElse { JSONArray() }
    } else JSONArray()

    @Synchronized
    private fun write(array: JSONArray) {
        val temp = File(root, "tasks.json.tmp")
        temp.writeText(array.toString(2))
        if (!temp.renameTo(ledger)) {
            ledger.writeText(temp.readText())
            temp.delete()
        }
    }

    private fun decode(o: JSONObject): StudioTask {
        val deps = o.optJSONArray("dependencies") ?: JSONArray()
        return StudioTask(
            o.getString("id"), o.getString("projectId"), o.getString("prompt"),
            o.optString("roleId", "lead"),
            runCatching { StudioTaskState.valueOf(o.optString("state", "QUEUED")) }.getOrDefault(StudioTaskState.FAILED),
            (0 until deps.length()).map { deps.getString(it) },
            o.optInt("attempts"), o.optLong("createdAt"), o.optLong("updatedAt"),
            o.optString("result").takeIf { it.isNotBlank() },
            o.optString("error").takeIf { it.isNotBlank() }
        )
    }

    private fun encode(t: StudioTask) = JSONObject()
        .put("id", t.id).put("projectId", t.projectId).put("prompt", t.prompt)
        .put("roleId", t.roleId).put("state", t.state.name)
        .put("dependencies", JSONArray(t.dependencies)).put("attempts", t.attempts)
        .put("createdAt", t.createdAt).put("updatedAt", t.updatedAt)
        .put("result", t.result ?: "").put("error", t.error ?: "")

    @Synchronized
    fun tasks(projectId: String? = null): List<StudioTask> {
        val snapshot = read()
        return (0 until snapshot.length()).mapNotNull { i ->
            runCatching { decode(snapshot.getJSONObject(i)) }.getOrNull()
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
        var recovered = 0
        for (index in 0 until array.length()) {
            val item = runCatching { decode(array.getJSONObject(index)) }.getOrNull() ?: continue
            if (item.state != StudioTaskState.RUNNING || (projectId != null && item.projectId != projectId)) continue
            val updated = item.copy(
                state = StudioTaskState.QUEUED,
                error = "Предыдущее выполнение было прервано; задача возвращена в очередь.",
                updatedAt = System.currentTimeMillis()
            )
            array.put(index, encode(updated))
            record("recovered_after_process_stop", item.id, "RUNNING->QUEUED")
            recovered++
        }
        if (recovered > 0) write(array)
        return recovered
    }

    @Synchronized
    fun enqueue(projectId: String, prompt: String, roleId: String = "lead", dependencies: List<String> = emptyList()): StudioTask {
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
        require(plan.any { it.roleId == "qa" }) { "План должен содержать этап проверки качества" }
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

    @Synchronized
    fun complete(taskId: String, result: String): StudioTask {
        require(result.isNotBlank()) { "Пустой результат задачи" }
        val done = transition(taskId, setOf(StudioTaskState.RUNNING), StudioTaskState.COMPLETED, result.take(50000))
        refreshBlocked(done.projectId)
        return done
    }

    @Synchronized
    fun fail(taskId: String, reason: String, retry: Boolean = true, retryRoleId: String = "engineer"): StudioTask {
        require(residentAgents.any { it.roleId == retryRoleId }) { "Неизвестная роль для повторной попытки" }
        val task = tasks().firstOrNull { it.id == taskId } ?: error("Задача не найдена")
        require(task.state == StudioTaskState.RUNNING) { "Задача не выполняется" }
        val canRetry = retry && task.attempts + 1 < maxAttempts
        val next = transition(taskId, setOf(StudioTaskState.RUNNING),
            if (canRetry) StudioTaskState.QUEUED else StudioTaskState.FAILED,
            errorMessage = reason.take(4000), incrementAttempts = true,
            roleId = if (canRetry) retryRoleId else task.roleId)
        return next
    }

    @Synchronized
    fun cancel(taskId: String): StudioTask =
        transition(taskId, setOf(StudioTaskState.QUEUED, StudioTaskState.BLOCKED, StudioTaskState.RUNNING),
            StudioTaskState.CANCELLED, errorMessage = "Отменено пользователем")

    @Synchronized
    private fun transition(
        taskId: String,
        allowed: Set<StudioTaskState>,
        target: StudioTaskState,
        result: String? = null,
        errorMessage: String? = null,
        incrementAttempts: Boolean = false,
        roleId: String? = null
    ): StudioTask {
        val array = read()
        val index = (0 until array.length()).firstOrNull { array.optJSONObject(it)?.optString("id") == taskId }
            ?: error("Задача не найдена")
        val old = decode(array.getJSONObject(index))
        require(old.state in allowed) { "Недопустимый переход: ${old.state} → $target" }
        val now = System.currentTimeMillis()
        val updated = old.copy(state = target, roleId = roleId ?: old.roleId,
            result = result ?: old.result, error = errorMessage,
            attempts = old.attempts + if (incrementAttempts) 1 else 0, updatedAt = now)
        array.put(index, encode(updated))
        write(array)
        record("transition", taskId, "${old.state}->$target")
        return updated
    }

    @Synchronized
    private fun refreshBlocked(projectId: String) {
        val all = tasks(projectId)
        all.filter { it.state == StudioTaskState.BLOCKED &&
            it.dependencies.all { dep -> all.any { item -> item.id == dep && item.state == StudioTaskState.COMPLETED } }
        }.forEach { task ->
            transition(task.id, setOf(StudioTaskState.BLOCKED), StudioTaskState.QUEUED)
        }
    }

    @Synchronized
    private fun record(type: String, taskId: String, detail: String) {
        events.appendText(JSONObject().put("at", System.currentTimeMillis())
            .put("type", type).put("taskId", taskId).put("detail", detail).toString() + "\n")
    }

    fun eventLog(): File = events
}
