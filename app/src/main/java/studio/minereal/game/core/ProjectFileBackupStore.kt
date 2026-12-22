package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Stores bounded pre-change snapshots outside project folders for explicit rollback. */
class ProjectFileBackupStore(context: Context, private val workspace: ProjectWorkspaceTools) {
    private val root = File(context.filesDir, "minereal_workspace/rollback").apply { mkdirs() }
    data class Backup(val id: String, val projectId: String, val fileCount: Int, val createdAt: Long)

    companion object {
        private const val MAX_BACKUPS_PER_PROJECT = 40
    }

    @Synchronized fun create(projectId: String, paths: List<String>): Backup {
        require(paths.size in 1..12) { "Некорректное количество файлов для резервирования" }
        val unique = paths.distinct()
        require(unique.size == paths.size) { "Повторяющиеся пути в резервной копии" }
        val entries = JSONArray()
        unique.forEach { path ->
            val existed = workspace.exists(projectId, path)
            val content = if (existed) workspace.read(projectId, path) else ""
            entries.put(JSONObject().put("path", path).put("existed", existed).put("content", content))
        }
        val id = UUID.randomUUID().toString()
        val backup = Backup(id, projectId, unique.size, System.currentTimeMillis())
        val folder = File(root, projectId).apply { mkdirs() }
        val target = File(folder, "$id.json")
        val temp = File(folder, "$id.tmp")
        temp.writeText(JSONObject().put("id", id).put("projectId", projectId).put("createdAt", backup.createdAt).put("entries", entries).toString(), Charsets.UTF_8)
        check(temp.renameTo(target)) { "Не удалось сохранить резервную копию" }

        // Retain the newest snapshots only after the new snapshot is safely committed.
        // A failed prune never invalidates the just-created backup.
        list(projectId).drop(MAX_BACKUPS_PER_PROJECT).forEach { old ->
            runCatching { File(folder, "${old.id}.json").delete() }
        }
        return backup
    }

    @Synchronized fun list(projectId: String): List<Backup> {
        val folder = File(root, projectId)
        return (folder.listFiles() ?: emptyArray()).filter { it.isFile && it.extension == "json" }
            .mapNotNull { file -> runCatching {
                val json = JSONObject(file.readText())
                Backup(json.getString("id"), json.getString("projectId"), json.getJSONArray("entries").length(), json.getLong("createdAt"))
            }.getOrNull() }.sortedByDescending { it.createdAt }
    }

    /**
     * Detects edits made after the snapshot was taken but before the agent batch
     * begins writing. This is a conservative conflict guard, not a filesystem lock.
     */
    @Synchronized fun matchesCurrentState(projectId: String, backupId: String): Boolean {
        require(backupId.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Некорректный ID резервной копии" }
        val file = File(File(root, projectId), "$backupId.json")
        if (!file.isFile) return false
        return runCatching {
            val json = JSONObject(file.readText())
            if (json.getString("projectId") != projectId) return@runCatching false
            val entries = json.getJSONArray("entries")
            if (entries.length() !in 1..12) return@runCatching false
            (0 until entries.length()).all { index ->
                val entry = entries.getJSONObject(index)
                val path = entry.getString("path")
                val existedBefore = entry.getBoolean("existed")
                val existsNow = workspace.exists(projectId, path)
                existsNow == existedBefore && (!existsNow || workspace.read(projectId, path) == entry.getString("content"))
            }
        }.getOrDefault(false)
    }

    @Synchronized fun restore(projectId: String, backupId: String): String {
        require(backupId.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Некорректный ID резервной копии" }
        val file = File(File(root, projectId), "$backupId.json")
        require(file.isFile) { "Резервная копия не найдена" }
        val json = JSONObject(file.readText())
        require(json.getString("projectId") == projectId) { "Резервная копия другого проекта" }
        val entries = json.getJSONArray("entries")
        require(entries.length() in 1..12) { "Некорректная резервная копия" }
        val failures = mutableListOf<String>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val path = entry.getString("path")
            val existed = entry.getBoolean("existed")
            val result = if (existed) workspace.write(projectId, path, entry.getString("content")) else workspace.delete(projectId, path)
            if (!result.success && (existed || runCatching { workspace.exists(projectId, path) }.getOrDefault(false))) failures += path + ": " + result.message
        }
        check(failures.isEmpty()) { "Откат выполнен не полностью: " + failures.joinToString() }
        return "Восстановлено файлов: " + entries.length()
    }
}