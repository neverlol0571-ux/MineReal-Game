package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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

    @Synchronized private fun readIndex(): JSONObject {
        if (!indexFile.exists()) return JSONObject().put("projects", JSONArray()).put("tasks", JSONArray())
        return try {
            val parsed = JSONObject(indexFile.readText(Charsets.UTF_8))
            require(parsed.optJSONArray("projects") != null) {
                "Индекс рабочей области не содержит список проектов"
            }
            // Older app versions may not have written an empty task list yet.
            if (parsed.optJSONArray("tasks") == null) parsed.put("tasks", JSONArray())
            parsed
        } catch (error: Exception) {
            throw IOException(
                "Индекс рабочей области повреждён. Исходный файл сохранён: ${indexFile.absolutePath}",
                error
            )
        }
    }

    @Synchronized private fun writeIndex(value: JSONObject) {
        val temp = File(root, ".workspace.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(value.toString(2).toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(), indexFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (unsupported: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), indexFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Exception) {
            throw IOException("Не удалось безопасно сохранить индекс рабочей области", error)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    @Synchronized fun projects(): List<LocalProject> {
        val array = readIndex().getJSONArray("projects")
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                LocalProject(it.optString("id"), it.optString("name"), it.optLong("createdAt"), it.optString("path"))
            }
        }.sortedByDescending { it.createdAt }
    }

    @Synchronized fun tasks(): List<LocalTask> {
        val array = readIndex().getJSONArray("tasks")
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                LocalTask(it.optString("id"), it.optString("projectId"), it.optString("prompt"), it.optString("status"), it.optLong("createdAt"))
            }
        }.sortedByDescending { it.createdAt }
    }

    @Synchronized fun createProject(rawName: String): LocalProject {
        val name = rawName.trim().take(64).ifBlank { "Новый проект" }
        val index = readIndex()
        val id = UUID.randomUUID().toString()
        val dir = File(projectsDir, id)
        check(dir.mkdirs()) { "Не удалось создать папку проекта" }
        try {
            atomicWrite(File(dir, "project.json"), JSONObject()
                .put("id", id).put("name", name).put("createdAt", System.currentTimeMillis())
                .put("status", "created").toString(2))
            atomicWrite(File(dir, "README.md"), "# $name\n\nПроект MineReal-Game.\n")
            val project = LocalProject(id, name, System.currentTimeMillis(), dir.absolutePath)
            val array = index.getJSONArray("projects")
            array.put(JSONObject().put("id", id).put("name", name)
                .put("createdAt", project.createdAt).put("path", dir.absolutePath))
            writeIndex(index)
            return project
        } catch (error: Exception) {
            // The index was not committed; remove only this newly-created, unregistered folder.
            dir.deleteRecursively()
            throw error
        }
    }

    @Synchronized fun enqueueTask(projectId: String, rawPrompt: String): LocalTask {
        val prompt = rawPrompt.trim().take(12000)
        require(prompt.isNotBlank()) { "Описание задачи пустое" }
        val index = readIndex()
        require(projectsFrom(index).any { it.id == projectId }) { "Проект не найден" }
        val task = LocalTask(UUID.randomUUID().toString(), projectId, prompt, "queued_local_only", System.currentTimeMillis())
        val array = index.getJSONArray("tasks")
        array.put(JSONObject().put("id", task.id).put("projectId", task.projectId)
            .put("prompt", task.prompt).put("status", task.status).put("createdAt", task.createdAt))
        writeIndex(index)
        return task
    }

    private fun projectsFrom(index: JSONObject): List<LocalProject> {
        val array = index.getJSONArray("projects")
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                LocalProject(it.optString("id"), it.optString("name"), it.optLong("createdAt"), it.optString("path"))
            }
        }
    }

    private fun atomicWrite(target: File, content: String) {
        val parent = target.parentFile ?: throw IOException("Не найдена папка файла")
        val temp = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (unsupported: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun workspacePath(): String = root.absolutePath
}
