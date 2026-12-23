package studio.minereal.game.core

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWorkspaceAtomicWriteTest {
    private data class Fixture(val root: File, val workspace: ProjectWorkspaceTools, val project: LocalProject)

    private fun fixture(): Fixture {
        val root = Files.createTempDirectory("workspace-atomic-write").toFile()
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }
        val repository = WorkspaceRepository(context)
        val project = repository.createProject("Atomic writes")
        return Fixture(root, ProjectWorkspaceTools(context, repository), project)
    }

    @Test fun replacesExistingFileAndCreatesNestedDirectories() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "src/deep/Main.kt", "old").success)
        val result = f.workspace.write(f.project.id, "src/deep/Main.kt", "new content")
        assertTrue(result.success)
        assertEquals("new content", f.workspace.read(f.project.id, "src/deep/Main.kt"))
    }

    @Test fun failedPathValidationLeavesExistingFileUntouched() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "safe.txt", "original").success)
        val result = f.workspace.write(f.project.id, "../safe.txt", "replacement")
        assertFalse(result.success)
        assertEquals("original", f.workspace.read(f.project.id, "safe.txt"))
    }

    @Test fun writeDoesNotLeaveTemporaryFilesBehind() {
        val f = fixture()
        assertTrue(f.workspace.write(f.project.id, "nested/file.txt", "content").success)
        val files = File(f.project.path, "nested").listFiles()?.toList().orEmpty()
        assertEquals(listOf("file.txt"), files.map { it.name })
    }

    @Test fun projectListingAndReadsExposeStorageFailures() {
        val f = fixture()
        val broken = File(f.project.path, "broken.txt")
        assertTrue(f.workspace.write(f.project.id, "broken.txt", "data").success)
        // Turn the expected file into a directory to force a read error rather than
        // silently omitting unavailable project context.
        assertTrue(broken.delete())
        assertTrue(broken.mkdir())
        val result = runCatching { f.workspace.read(f.project.id, "broken.txt") }
        assertTrue(result.isFailure)
    }
}
