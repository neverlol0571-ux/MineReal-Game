package studio.minereal.game.core

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWorkspaceExecutorTest {
    private data class Fixture(
        val root: File,
        val workspace: ProjectWorkspaceTools,
        val backups: ProjectFileBackupStore,
        val executor: AgentWorkspaceExecutor,
        val project: LocalProject
    )

    private fun fixture(): Fixture {
        val root = Files.createTempDirectory("agent-workspace-executor").toFile()
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }
        val repository = WorkspaceRepository(context)
        val project = repository.createProject("Executor test")
        val workspace = ProjectWorkspaceTools(context, repository)
        val backups = ProjectFileBackupStore(context, workspace)
        return Fixture(root, workspace, backups, AgentWorkspaceExecutor(workspace, backups), project)
    }

    @Test fun appliesAllFilesAndKeepsPreChangeBackup() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "src/Main.kt", "old").success)
        val output = "<<<FILE: src/Main.kt>>>\nnew\n<<<END_FILE>>>\n<<<FILE: README.md>>>\n# Updated\n<<<END_FILE>>>"
        val result = f.executor.apply(f.project.id, output)
        assertEquals(listOf("src/Main.kt", "README.md"), result.written)
        assertTrue(result.rejected.isEmpty())
        assertEquals("new", f.workspace.read(f.project.id, "src/Main.kt"))
        assertTrue(result.backupId != null)
        assertTrue(f.backups.restore(f.project.id, result.backupId!!).contains("2"))
        assertEquals("old", f.workspace.read(f.project.id, "src/Main.kt"))
    }

    @Test fun rejectsWholeBatchWhenOneBlockIsUnsafe() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "safe.txt", "original").success)
        val output = "<<<FILE: safe.txt>>>\nchanged\n<<<END_FILE>>>\n<<<FILE: ../escape.txt>>>\nunsafe\n<<<END_FILE>>>"
        val result = f.executor.apply(f.project.id, output)
        assertTrue(result.written.isEmpty())
        assertTrue(result.rejected.isNotEmpty())
        assertEquals("original", f.workspace.read(f.project.id, "safe.txt"))
        assertTrue(result.backupId == null)
    }

    @Test fun rollsBackEarlierWritesWhenLaterWriteFails() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "a.txt", "original").success)
        assertTrue(f.workspace.write(f.project.id, "blocker.txt", "not a directory").success)
        val output = "<<<FILE: a.txt>>>\nchanged\n<<<END_FILE>>>\n<<<FILE: blocker.txt/child.txt>>>\nnew\n<<<END_FILE>>>"
        val result = f.executor.apply(f.project.id, output)
        assertTrue(result.written.isEmpty())
        assertTrue(result.rejected.any { it.contains("отменён") })
        assertEquals("original", f.workspace.read(f.project.id, "a.txt"))
        assertFalse(f.workspace.exists(f.project.id, "blocker.txt/child.txt"))
    }

    @Test fun backupFailurePreventsEveryWrite() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "safe.txt", "original").success)
        val oversized = File(f.project.path, "large.txt")
        oversized.writeText("x".repeat(300 * 1024), Charsets.UTF_8)
        val output = "<<<FILE: safe.txt>>>\nchanged\n<<<END_FILE>>>\n<<<FILE: large.txt>>>\nreplacement\n<<<END_FILE>>>"
        val result = f.executor.apply(f.project.id, output)
        assertTrue(result.written.isEmpty())
        assertTrue(result.rejected.any { it.contains("резервную копию") })
        assertEquals("original", f.workspace.read(f.project.id, "safe.txt"))
        assertEquals(300 * 1024L, oversized.length())
    }
}
