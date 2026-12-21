package studio.minereal.game.core

/** Explicit planning model. These are roles, not running language-model instances yet. */
data class AgentRole(val id: String, val title: String, val responsibility: String)

object DefaultAgentPlan {
    val lead = AgentRole("lead", "Главный разработчик", "Разбирает запрос, проектирует систему, распределяет задачи и принимает результаты.")
    val resident = listOf(
        AgentRole("architect", "Архитектор", "Архитектура, декомпозиция, совместимость модулей."),
        AgentRole("engineer", "Инженер", "Реализация кода, интеграция библиотек и инструментов."),
        AgentRole("qa", "Тестировщик", "Тест-планы, регрессия, воспроизведение и анализ ошибок."),
        AgentRole("security", "Специалист безопасности", "Проверка зависимостей, файлов, разрешений и границ песочницы.")
    )
    val temporaryCapacity = 2
}
