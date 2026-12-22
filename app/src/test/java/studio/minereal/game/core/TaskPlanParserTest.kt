package studio.minereal.game.core

import org.junit.Assert.*
import org.junit.Test

class TaskPlanParserTest {
    @Test fun parsesOrderedDependencyPlan() {
        val raw = """[
          {"role":"architect","task":"Определи архитектуру приложения и интерфейсы компонентов.","dependsOn":[]},
          {"role":"engineer","task":"Реализуй компоненты согласно утверждённой архитектуре.","dependsOn":[0]},
          {"role":"qa","task":"Подготовь проверки и проверь критерии приёмки реализации.","dependsOn":[1]}
        ]"""
        val plan = TaskPlanParser.parse(raw)
        assertEquals(3, plan.size)
        assertEquals(listOf(0), plan[1].dependencies)
        assertEquals("qa", plan[2].roleId)
    }

    @Test fun rejectsForwardDependenciesAndMissingQa() {
        val forward = """[
          {"role":"architect","task":"Определи архитектуру и интерфейсы всех компонентов.","dependsOn":[1]},
          {"role":"qa","task":"Проверь критерии качества и подготовь тесты.","dependsOn":[]}
        ]"""
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse(forward) }
        val noQa = """[
          {"role":"architect","task":"Определи архитектуру и интерфейсы всех компонентов.","dependsOn":[]},
          {"role":"engineer","task":"Реализуй основные компоненты приложения.","dependsOn":[0]}
        ]"""
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse(noQa) }
    }

    @Test fun rejectsInvalidRolesAndOversizedPlan() {
        val invalid = """[
          {"role":"root","task":"Выполни недопустимую задачу с неизвестной ролью.","dependsOn":[]},
          {"role":"qa","task":"Проверь результат и критерии приёмки.","dependsOn":[]}
        ]"""
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse(invalid) }
        assertThrows(IllegalArgumentException::class.java) { TaskPlanParser.parse("x".repeat(24001)) }
    }
}
