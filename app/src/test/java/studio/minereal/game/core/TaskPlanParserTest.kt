package studio.minereal.game.core

import org.junit.Assert.*
import org.junit.Test

class TaskPlanParserTest {
    @Test fun parsesOrderedDependencyPlan() {
        val raw = """[
          {"role":"researcher","task":"Определи архитектуру приложения и интерфейсы компонентов.","dependsOn":[]},
          {"role":"programmer_core","task":"Реализуй компоненты согласно утверждённой архитектуре.","dependsOn":[0]},
          {"role":"tester_functional","task":"Подготовь проверки и проверь критерии приёмки реализации.","dependsOn":[1]}
        ]"""
        val plan = TaskPlanParser.parse(raw)
        assertEquals(3, plan.size)
        assertEquals(listOf(0), plan[1].dependencies)
        assertEquals("tester_functional", plan[2].roleId)
    }

    @Test fun rejectsForwardDependenciesAndMissingQa() {
        val forward = """[
          {"role":"researcher","task":"Определи архитектуру и интерфейсы всех компонентов.","dependsOn":[1]},
          {"role":"tester_functional","task":"Проверь критерии качества и подготовь тесты.","dependsOn":[]}
        ]"""
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse(forward) }
        val noQa = """[
          {"role":"researcher","task":"Определи архитектуру и интерфейсы всех компонентов.","dependsOn":[]},
          {"role":"programmer_core","task":"Реализуй основные компоненты приложения.","dependsOn":[0]}
        ]"""
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse(noQa) }
    }

    @Test fun acceptsAllSevenSpecializedRoles() {
        val roles = listOf("programmer_core", "programmer_ui", "programmer_integration", "universal", "tester_functional", "tester_regression", "researcher")
        val raw = roles.mapIndexed { index, role ->
            """{"role":"$role","task":"Выполни специализированный этап разработки номер $index.","dependsOn":[]}"""
        }.joinToString(prefix = "[", postfix = "]")
        val parsed = TaskPlanParser.parse(raw)
        assertEquals(7, parsed.size)
        assertEquals(roles.toSet(), parsed.map { it.roleId }.toSet())
    }

    @Test fun rejectsInvalidRolesAndOversizedPlan() {
        val invalid = """[
          {"role":"root","task":"Выполни недопустимую задачу с неизвестной ролью.","dependsOn":[]},
          {"role":"tester_functional","task":"Проверь результат и критерии приёмки.","dependsOn":[]}
        ]"""
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse(invalid) }
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse("x".repeat(24001)) }
    }
}
