package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class LocalProject(val id: String, val name: String, val createdAt: Long, val path: String)
data class LocalTask(val id: String, val projectId: String, val prompt: String, val status: String, val createdAt: Long)

/**
 * App-private workspace index. All imported or generated project content stays under filesDir.
 * This is storage isolation, not a hostile-code execution sandbox.
 */
class WorkspaceRepository(context: Context) {
    private val root = File(context.filesDir, "minereal_workspace").apply { mkdirs() }
    private val projectsDir = File(root, "projects").apply { mkdirs() }
    private val indexFile = File(root, "workspace.json")

    @Synchronized private fun readIndex(): JSONObject =
        if (indexFile.exists()) runCatching { JSONObject(indexFile.readText()) }.getOrElse { JSONObject() }
        else JSONObject()

    @Synchronized private fun writeIndex(value: JSONObject) {
        val temp = File(root, "workspace.json.tmp")
        temp.writeText(value.toString(2))
        if (!temp.renameTo(indexFile)) {
            indexFile.writeText(temp.readText())
            temp.delete()
        }
    }

    @Synchronized fun projects(): List<LocalProject> {
        val array = readIndex().optJSONArray("projects") ?: JSONArray()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                LocalProject(it.optString("id"), it.optString("name"), it.optLong("createdAt"), it.optString("path"))
            }
        }.sortedByDescending { it.createdAt }
    }

    @Synchronized fun tasks(): List<LocalTask> {
        val array = readIndex().optJSONArray("tasks") ?: JSONArray()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                LocalTask(it.optString("id"), it.optString("projectId"), it.optString("prompt"), it.optString("status"), it.optLong("createdAt"))
            }
        }.sortedByDescending { it.createdAt }
    }

    @Synchronized fun createProject(rawName: String): LocalProject {
        val name = rawName.trim().take(64).ifBlank { "Новый проект" }
        val id = UUID.randomUUID().toString()
        val dir = File(projectsDir, id).apply { mkdirs() }
        File(dir, "project.json").writeText(JSONObject()
            .put("id", id).put("name", name).put("createdAt", System.currentTimeMillis())
            .put("status", "created").toString(2))
        File(dir, "README.md").writeText("# $name\n\nПроект MineReal-Game.\n")
        val project = LocalProject(id, name, System.currentTimeMillis(), dir.absolutePath)
        val index = readIndex()
        val array = index.optJSONArray("projects") ?: JSONArray()
        array.put(JSONObject().put("id", id).put("name", name).put("createdAt", project.createdAt).put("path", dir.absolutePath))
        index.put("projects", array)
        if (!index.has("tasks")) index.put("tasks", JSONArray())
        writeIndex(index)
        return project
    }

    @Synchronized fun enqueueTask(projectId: String, rawPrompt: String): LocalTask {
        val prompt = rawPrompt.trim().take(12000)
        require(prompt.isNotBlank()) { "Описание задачи пустое" }
        require(projects().any { it.id == projectId }) { "Проект не найден" }
        val task = LocalTask(UUID.randomUUID().toString(), projectId, prompt, "queued_local_only", System.currentTimeMillis())
        val index = readIndex()
        val array = index.optJSONArray("tasks") ?: JSONArray()
        array.put(JSONObject().put("id", task.id).put("projectId", task.projectId)
            .put("prompt", task.prompt).put("status", task.status).put("createdAt", task.createdAt))
        index.put("tasks", array)
        writeIndex(index)
        return task
    }

    fun workspacePath(): String = root.absolutePath
}
