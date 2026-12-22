package studio.minereal.game.core

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceRepositoryTest {
    private fun repository(root: File): WorkspaceRepository {
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }
        return WorkspaceRepository(context)
    }

    @Test fun damagedIndexIsPreservedAndMutationsAreRejected() {
        val root = Files.createTempDirectory("workspace-index-test").toFile()
        val repo = repository(root)
        val index = File(repo.workspacePath(), "workspace.json")
        val damaged = "{\"projects\":["
        index.writeText(damaged, Charsets.UTF_8)

        assertThrows(IOException::class.java) { repo.projects() }
        assertThrows(IOException::class.java) { repo.createProject("Must not overwrite") }
        assertEquals(damaged, index.readText(Charsets.UTF_8))
    }

    @Test fun readsLegacyIndexWithoutTaskArrayAndUpgradesOnNextWrite() {
        val root = Files.createTempDirectory("workspace-index-legacy").toFile()
        val first = repository(root)
        val project = first.createProject("Legacy project")
        val index = File(first.workspacePath(), "workspace.json")
        val legacy = org.json.JSONObject(index.readText(Charsets.UTF_8)).apply { remove("tasks") }
        index.writeText(legacy.toString(), Charsets.UTF_8)

        val upgraded = repository(root)
        assertEquals(project.id, upgraded.projects().single().id)
        upgraded.enqueueTask(project.id, "Continue legacy project")
        assertTrue(org.json.JSONObject(index.readText(Charsets.UTF_8)).has("tasks"))
    }

    @Test fun projectsAndTasksSurviveRepositoryRecreation() {
        val root = Files.createTempDirectory("workspace-index-persist").toFile()
        val first = repository(root)
        val project = first.createProject("Persistent project")
        val task = first.enqueueTask(project.id, "Inspect project")

        val second = repository(root)
        assertEquals(project.id, second.projects().single().id)
        assertEquals(task.id, second.tasks().single().id)
        assertTrue(File(project.path, "README.md").isFile)
    }
}
