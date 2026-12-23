package studio.minereal.game.core

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectFileBackupStoreTest {
    private data class Fixture(
        val root: File,
        val repository: WorkspaceRepository,
        val workspace: ProjectWorkspaceTools,
        val backups: ProjectFileBackupStore,
        val project: LocalProject
    )

    private fun fixture(): Fixture {
        val root = Files.createTempDirectory("workspace-backup-test").toFile()
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }
        val repository = WorkspaceRepository(context)
        val project = repository.createProject("Backup test")
        val workspace = ProjectWorkspaceTools(context, repository)
        return Fixture(root, repository, workspace, ProjectFileBackupStore(context, workspace), project)
    }

    @Test fun restoreReturnsExistingFilesAndRemovesFilesCreatedAfterSnapshot() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "src/Main.kt", "before").success)
        val backup = f.backups.create(f.project.id, listOf("src/Main.kt", "README.md", "src/New.kt"))

        assertTrue(f.workspace.write(f.project.id, "src/Main.kt", "after").success)
        assertTrue(f.workspace.write(f.project.id, "src/New.kt", "new file").success)
        assertTrue(f.backups.restore(f.project.id, backup.id).contains("3"))

        assertEquals("before", f.workspace.read(f.project.id, "src/Main.kt"))
        assertFalse(f.workspace.exists(f.project.id, "src/New.kt"))
        assertTrue(f.workspace.read(f.project.id, "README.md").contains("Backup test"))
    }

    @Test fun oversizedFileIsRejectedBeforeCreatingBackup() {
        val f = fixture()
        val large = File(f.project.path, "large.txt")
        large.writeText("x".repeat(300 * 1024), Charsets.UTF_8)

        assertThrows(IllegalArgumentException::class.java) {
            f.backups.create(f.project.id, listOf("large.txt"))
        }
        assertTrue(large.isFile)
        assertEquals(300 * 1024L, large.length())
    }

    @Test fun corruptedBackupIsRejectedBeforeAnyWorkspaceChange() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "important.txt", "keep me").success)
        val backup = f.backups.create(f.project.id, listOf("important.txt"))
        val backupFile = File(
            f.root,
            "minereal_workspace/rollback/${f.project.id}/${backup.id}.json"
        )
        backupFile.writeText("{damaged", Charsets.UTF_8)

        assertThrows(Exception::class.java) {
            f.backups.restore(f.project.id, backup.id)
        }
        assertEquals("keep me", f.workspace.read(f.project.id, "important.txt"))
    }
    @Test fun oversizedBackupIsIgnoredAndCannotBeRestored() {
        val f = fixture()
        val folder = File(f.root, "minereal_workspace/rollback/${f.project.id}").apply { mkdirs() }
        val oversized = File(folder, "oversized.json")
        RandomAccessFile(oversized, "rw").use { it.setLength(20L * 1024L * 1024L + 1L) }

        assertTrue(f.backups.list(f.project.id).isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            f.backups.restore(f.project.id, "oversized")
        }
    }

}
