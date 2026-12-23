package studio.minereal.game.core

/** Seven specialized logical roles sharing one on-device model runtime. */
data class AgentRole(val id: String, val title: String, val responsibility: String)

object DefaultAgentPlan {
    val resident = listOf(
        AgentRole("programmer_core", "Программист · ядро", "Бизнес-логика, алгоритмы, модели данных и API модулей."),
        AgentRole("programmer_ui", "Программист · интерфейс", "Compose UI, состояния экранов, доступность и UX."),
        AgentRole("programmer_integration", "Программист · интеграция", "Связи модулей, хранилища, API, совместимость и миграции."),
        AgentRole("universal", "Универсальный помощник", "Анализ всей задачи, координация ролей и синтез согласованного решения."),
        AgentRole("tester_functional", "Тестировщик · функции", "Позитивные, негативные и граничные функциональные проверки."),
        AgentRole("tester_regression", "Тестировщик · регрессия и безопасность", "Регрессия, надёжность, приватность и границы доверия."),
        AgentRole("researcher", "Исследователь", "Сравнение технических вариантов по доступным материалам и фиксация компромиссов.")
    )
    val temporaryCapacity = 0
}
