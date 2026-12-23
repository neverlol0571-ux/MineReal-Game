package studio.minereal.game.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class StudioTaskOrchestratorTest {
    private fun root(): File = Files.createTempDirectory("minereal-orchestrator").toFile()

    @Test fun queuedTasksCanBeCreatedAndReadBack() {
        val store = StudioTaskOrchestrator(root())
        val created = store.enqueue("project_a", "Сделать экран", "programmer_core")
        val loaded = store.tasks("project_a")
        assertEquals(1, loaded.size)
        assertEquals(created.id, loaded.single().id)
        assertEquals(StudioTaskState.QUEUED, loaded.single().state)
    }

    @Test fun malformedLedgerIsReportedAndNeverReplacedByEnqueue() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[{"id":"unfinished"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.tasks() }
        assertThrows(IOException::class.java) { store.enqueue("project_a", "Новая задача") }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun malformedEntryIsNotSilentlySkipped() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[{"id":"valid","projectId":"project_a","prompt":"task","roleId":"universal","state":"QUEUED","dependencies":[],"attempts":0,"createdAt":1,"updatedAt":1},{"id":"broken"}]"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.tasks("project_a") }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun interruptedTaskRecoveryDoesNotRewriteDamagedLedger() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[null]"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.recoverInterruptedTasks() }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun invalidStateIsReportedInsteadOfConvertedToFailed() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[{"id":"t1","projectId":"p","prompt":"task","roleId":"universal","state":"UNKNOWN","dependencies":[],"attempts":0,"createdAt":1,"updatedAt":1}]"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.tasks() }
        assertEquals(damaged, ledger.readText())
    }
    @Test fun stateTransitionRefusesToRewriteLedgerWithAnyDamagedRecord() {
        val root = root()
        val store = StudioTaskOrchestrator(root)
        val task = store.enqueue("project_a", "Очередь")
        val ledger = File(root, "tasks.json")
        val validRecord = ledger.readText().trim().removeSuffix("]")
        val damaged = "$validRecord, null]"
        ledger.writeText(damaged)

        assertThrows(IOException::class.java) { store.cancel(task.id) }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun danglingDependencyIsRejectedWithoutDiscardingQueue() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[{"id":"task-a","projectId":"p","prompt":"task","roleId":"universal","state":"BLOCKED","dependencies":["missing"],"attempts":0,"createdAt":1,"updatedAt":1}]"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.tasks() }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun cyclicDependencyGraphIsRejected() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[{"id":"a","projectId":"p","prompt":"A","roleId":"universal","state":"BLOCKED","dependencies":["b"],"attempts":0,"createdAt":1,"updatedAt":1},{"id":"b","projectId":"p","prompt":"B","roleId":"tester_functional","state":"BLOCKED","dependencies":["a"],"attempts":0,"createdAt":1,"updatedAt":1}]"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.tasks() }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun dependencyCannotCrossProjectBoundary() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damaged = """[{"id":"a","projectId":"p1","prompt":"A","roleId":"universal","state":"QUEUED","dependencies":[],"attempts":0,"createdAt":1,"updatedAt":1},{"id":"b","projectId":"p2","prompt":"B","roleId":"tester_functional","state":"BLOCKED","dependencies":["a"],"attempts":0,"createdAt":1,"updatedAt":1}]"""
        ledger.writeText(damaged)
        val store = StudioTaskOrchestrator(root)

        assertThrows(IOException::class.java) { store.tasks() }
        assertEquals(damaged, ledger.readText())
    }

    @Test fun failedPrerequisiteFailsDependentTasksInsteadOfLeavingThemBlocked() {
        val store = StudioTaskOrchestrator(root())
        val plan = store.enqueuePlan("project_a", listOf(
            PlannedAgentTask("universal", "Подготовить основу", emptyList()),
            PlannedAgentTask("tester_functional", "Проверить основу", listOf(0))
        ))
        val claimed = store.claimNext("project_a", "universal")!!
        assertEquals(plan[0].id, claimed.id)

        store.fail(claimed.id, "Ошибка реализации", retry = false)

        val dependent = store.tasks("project_a").first { it.id == plan[1].id }
        assertEquals(StudioTaskState.FAILED, dependent.state)
        assertTrue(dependent.error!!.contains("Зависимость"))
    }

    @Test fun cancelledPrerequisiteFailsDependentTasks() {
        val store = StudioTaskOrchestrator(root())
        val plan = store.enqueuePlan("project_a", listOf(
            PlannedAgentTask("universal", "Подготовить основу", emptyList()),
            PlannedAgentTask("tester_functional", "Проверить основу", listOf(0))
        ))

        store.cancel(plan[0].id)

        assertEquals(StudioTaskState.FAILED, store.tasks("project_a").first { it.id == plan[1].id }.state)
    }

    @Test fun startupRecoveryReconcilesDependentsAfterInterruptedCommit() {
        val root = root()
        val ledger = File(root, "tasks.json")
        val damagedState = """[{"id":"base","projectId":"p","prompt":"Base","roleId":"universal","state":"COMPLETED","dependencies":[],"attempts":0,"createdAt":1,"updatedAt":2,"result":"ok","error":""},{"id":"followup","projectId":"p","prompt":"Follow up","roleId":"tester_functional","state":"BLOCKED","dependencies":["base"],"attempts":0,"createdAt":2,"updatedAt":2,"result":"","error":""}]"""
        ledger.writeText(damagedState)
        val store = StudioTaskOrchestrator(root)

        assertEquals(0, store.recoverInterruptedTasks("p"))
        assertEquals(StudioTaskState.QUEUED, store.tasks("p").first { it.id == "followup" }.state)
    }

    @Test fun checkpointIsAllowedOnlyForRunningTasksAndSurvivesRecovery() {
        val root = root()
        val store = StudioTaskOrchestrator(root)
        val task = store.enqueue("project_a", "Продолжить генерацию")
        assertThrows(IllegalArgumentException::class.java) {
            store.checkpoint(task.id, "частичный ответ")
        }
        store.claimNext("project_a", "universal")
        store.checkpoint(task.id, "частичный ответ")
        val recovered = StudioTaskOrchestrator(root)
        assertEquals(1, recovered.recoverInterruptedTasks("project_a"))
        val resumed = recovered.tasks("project_a").single()
        assertEquals(StudioTaskState.QUEUED, resumed.state)
        assertEquals("частичный ответ", resumed.progress)
        assertFalse(resumed.outputReady)
    }

    @Test fun completeOutputIsDurableAndMarkedReadyBeforeWorkspaceApplication() {
        val root = root()
        val store = StudioTaskOrchestrator(root)
        val task = store.enqueue("project_a", "Создать файл")
        store.claimNext("project_a", "universal")
        val full = "<<<FILE: notes.txt>>>\\nready\\n<<<END_FILE>>>"
        store.checkpoint(task.id, full, outputReady = true)
        val recovered = StudioTaskOrchestrator(root)
        assertEquals(1, recovered.recoverInterruptedTasks("project_a"))
        val resumed = recovered.tasks("project_a").single()
        assertEquals(full, resumed.progress)
        assertTrue(resumed.outputReady)
        assertEquals(StudioTaskState.QUEUED, resumed.state)
    }

    @Test fun completedTaskClearsTransientCheckpoint() {
        val store = StudioTaskOrchestrator(root())
        val task = store.enqueue("project_a", "Создать файл")
        store.claimNext("project_a", "universal")
        store.checkpoint(task.id, "готовый ответ", outputReady = true)
        store.complete(task.id, "готовый ответ")
        val done = store.tasks("project_a").single()
        assertEquals(StudioTaskState.COMPLETED, done.state)
        assertEquals("", done.progress)
        assertFalse(done.outputReady)
    }

    @Test fun legacyRoleIdsAreMigratedWhenReadingQueuedTasks() {
        val root = root()
        val ledger = File(root, "tasks.json")
        ledger.writeText("""[{"id":"legacy","projectId":"p","prompt":"Legacy task","roleId":"engineer","state":"QUEUED","dependencies":[],"attempts":0,"createdAt":1,"updatedAt":1}]""")
        val store = StudioTaskOrchestrator(root)

        val migrated = store.tasks("p").single()
        assertEquals("programmer_core", migrated.roleId)
        assertEquals("legacy", store.claimNext("p", "programmer_core")!!.id)
    }

    @Test fun retryDefaultsToTheNewCoreProgrammerRole() {
        val store = StudioTaskOrchestrator(root())
        val task = store.enqueue("p", "Проверить повторную попытку", "programmer_ui")
        store.claimNext("p", "programmer_ui")

        val retried = store.fail(task.id, "Временная ошибка")

        assertEquals(StudioTaskState.QUEUED, retried.state)
        assertEquals("programmer_core", retried.roleId)
        assertEquals(1, retried.attempts)
    }

    @Test fun eventLogFailureDoesNotMisreportDurableTaskCreation() {
        val root = root()
        File(root, "events.jsonl").mkdir()
        val store = StudioTaskOrchestrator(root)

        val task = store.enqueue("project_a", "Проверить сохранение")

        assertEquals(task.id, store.tasks().single().id)
        assertNotNull(store.eventLogWarning)
    }

}
