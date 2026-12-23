package studio.minereal.game.core

import org.json.JSONArray

data class PlannedAgentTask(
    val roleId: String,
    val prompt: String,
    val dependencies: List<Int>
)

object TaskPlanParser {
    private val allowedRoles = setOf(
        "programmer_core", "programmer_ui", "programmer_integration",
        "universal", "tester_functional", "tester_regression", "researcher"
    )

    fun parse(raw: String): List<PlannedAgentTask> {
        require(raw.length <= 24000) { "План слишком большой" }
        val trimmed = raw.trim()
        val start = if (trimmed.startsWith("[")) 0 else trimmed.indexOf('[')
        val end = trimmed.lastIndexOf(']')
        require(start >= 0 && end > start) { "Модель не вернула JSON-массив плана" }
        val array = JSONArray(trimmed.substring(start, end + 1))
        require(array.length() in 2..8) { "План должен содержать от 2 до 8 этапов" }
        val result = ArrayList<PlannedAgentTask>(array.length())
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val role = item.optString("role").trim()
            require(role in allowedRoles) { "Недопустимая роль на этапе " + (index + 1) }
            val prompt = item.optString("task").trim()
            require(prompt.length in 12..3000) { "Некорректное описание этапа " + (index + 1) }
            val depsJson = item.optJSONArray("dependsOn") ?: org.json.JSONArray()
            require(depsJson.length() <= 4) { "Слишком много зависимостей на этапе " + (index + 1) }
            val deps = (0 until depsJson.length()).map { depIndex ->
                val dep = depsJson.getInt(depIndex)
                require(dep in 0 until index) { "Этап может зависеть только от предыдущих этапов" }
                dep
            }
            require(deps.distinct().size == deps.size) { "Повтор зависимости на этапе " + (index + 1) }
            result += PlannedAgentTask(role, prompt, deps)
        }
        require(result.any { it.roleId == "tester_functional" || it.roleId == "tester_regression" }) {
            "В плане отсутствует этап проверки качества"
        }
        return result
    }
}
