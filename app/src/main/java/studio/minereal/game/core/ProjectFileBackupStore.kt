package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Stores bounded pre-change snapshots outside project folders for explicit rollback. */
class ProjectFileBackupStore(context: Context, private val workspace: ProjectWorkspaceTools) {
    private val root = File(context.filesDir, "minereal_workspace/rollback").apply { mkdirs() }
    data class Backup(val id: String, val projectId: String, val fileCount: Int, val createdAt: Long)

    private data class SnapshotEntry(val path: String, val existed: Boolean, val content: String)

    companion object {
        private const val MAX_BACKUPS_PER_PROJECT = 40
        private const val MAX_RESTORABLE_FILE_BYTES = 256 * 1024
        // 12 entries at 256 KiB can expand when JSON escapes control characters.
        private const val MAX_BACKUP_FILE_BYTES = 20L * 1024L * 1024L
    }

    private fun projectFolder(projectId: String): File {
        require(projectId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "Некорректный ID проекта" }
        val folder = File(root, projectId).canonicalFile
        require(folder.toPath().startsWith(root.canonicalFile.toPath())) { "Папка резервных копий вне хранилища" }
        return folder
    }

    private fun atomicWrite(target: File, content: String) {
        val parent = target.parentFile ?: error("Не найдена папка резервной копии")
        check(parent.exists() || parent.mkdirs()) { "Не удалось создать папку резервной копии" }
        val bytes = content.toByteArray(Charsets.UTF_8)
        require(bytes.size.toLong() <= MAX_BACKUP_FILE_BYTES) { "Резервная копия превышает безопасный лимит 20 МБ" }
        val temp = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(bytes)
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

    @Synchronized fun create(projectId: String, paths: List<String>): Backup {
        require(paths.size in 1..12) { "Некорректное количество файлов для резервирования" }
        val unique = paths.distinct()
        require(unique.size == paths.size) { "Повторяющиеся пути в резервной копии" }
        val entries = JSONArray()
        unique.forEach { path ->
            val existed = workspace.exists(projectId, path)
            val content = if (existed) workspace.read(projectId, path) else ""
            require(content.toByteArray(Charsets.UTF_8).size <= MAX_RESTORABLE_FILE_BYTES) {
                "Файл $path превышает лимит безопасного восстановления 256 КБ"
            }
            entries.put(JSONObject().put("path", path).put("existed", existed).put("content", content))
        }
        val id = UUID.randomUUID().toString()
        val backup = Backup(id, projectId, unique.size, System.currentTimeMillis())
        val folder = projectFolder(projectId)
        atomicWrite(File(folder, "$id.json"), JSONObject()
            .put("id", id).put("projectId", projectId).put("createdAt", backup.createdAt)
            .put("entries", entries).toString())
        list(projectId).drop(MAX_BACKUPS_PER_PROJECT).forEach { old ->
            runCatching { File(folder, "${old.id}.json").delete() }
        }
        return backup
    }

    private fun readBackupJson(file: File): JSONObject {
        require(file.isFile && file.length() in 1L..MAX_BACKUP_FILE_BYTES) {
            "Некорректный размер файла резервной копии"
        }
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    @Synchronized fun list(projectId: String): List<Backup> {
        val folder = projectFolder(projectId)
        return (folder.listFiles() ?: emptyArray()).filter { it.isFile && it.extension == "json" }
            .mapNotNull { file -> runCatching {
                val json = readBackupJson(file)
                Backup(json.getString("id"), json.getString("projectId"), json.getJSONArray("entries").length(), json.getLong("createdAt"))
            }.getOrNull() }.filter { it.projectId == projectId }
            .sortedByDescending { it.createdAt }
    }

    /** Detects edits made after the snapshot was taken but before the agent batch begins. */
    @Synchronized fun matchesCurrentState(projectId: String, backupId: String): Boolean {
        require(backupId.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Некорректный ID резервной копии" }
        val file = File(projectFolder(projectId), "$backupId.json")
        if (!file.isFile) return false
        return runCatching {
            val json = JSONObject(file.readText())
            if (json.getString("projectId") != projectId || json.getString("id") != backupId) return@runCatching false
            val entries = json.getJSONArray("entries")
            if (entries.length() !in 1..12) return@runCatching false
            val seen = mutableSetOf<String>()
            (0 until entries.length()).all { index ->
                val entry = entries.getJSONObject(index)
                val path = entry.getString("path")
                if (!seen.add(path)) return@all false
                val existedBefore = entry.getBoolean("existed")
                val existsNow = workspace.exists(projectId, path)
                existsNow == existedBefore && (!existsNow || workspace.read(projectId, path) == entry.getString("content"))
            }
        }.getOrDefault(false)
    }

    /**
     * Preflights every path and captures the current state before changing anything.
     * If an individual restore fails, all attempted paths are put back to that captured
     * state, so a failed restore does not knowingly leave a partially restored project.
     */
    @Synchronized fun restore(projectId: String, backupId: String): String {
        require(backupId.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Некорректный ID резервной копии" }
        val file = File(projectFolder(projectId), "$backupId.json")
        require(file.isFile) { "Резервная копия не найдена" }
        val json = JSONObject(file.readText())
        require(json.getString("projectId") == projectId && json.getString("id") == backupId) { "Резервная копия не соответствует проекту" }
        val entries = json.getJSONArray("entries")
        require(entries.length() in 1..12) { "Некорректная резервная копия" }

        val requested = mutableListOf<SnapshotEntry>()
        val seen = mutableSetOf<String>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val path = entry.getString("path")
            require(seen.add(path)) { "Повторяющийся путь в резервной копии" }
            val existed = entry.getBoolean("existed")
            val content = entry.getString("content")
            require(!existed || content.toByteArray(Charsets.UTF_8).size <= MAX_RESTORABLE_FILE_BYTES) {
                "Файл $path в резервной копии превышает лимит восстановления 256 КБ"
            }
            requested += SnapshotEntry(path, existed, content)
        }

        // Complete preflight before the first write.
        val current = requested.map { entry ->
            val existed = workspace.exists(projectId, entry.path)
            val content = if (existed) workspace.read(projectId, entry.path) else ""
            require(content.toByteArray(Charsets.UTF_8).size <= MAX_RESTORABLE_FILE_BYTES) {
                "Текущий файл ${entry.path} превышает лимит безопасного отката 256 КБ"
            }
            SnapshotEntry(entry.path, existed, content)
        }
        val attempted = mutableListOf<Int>()
        try {
            requested.forEachIndexed { index, entry ->
                attempted += index
                val result = if (entry.existed) workspace.write(projectId, entry.path, entry.content)
                    else if (workspace.exists(projectId, entry.path)) workspace.delete(projectId, entry.path)
                    else WorkspaceOperationResult(true, "Файл и так отсутствует")
                if (!result.success) error("${entry.path}: ${result.message}")
            }
        } catch (failure: Exception) {
            val rollbackFailures = mutableListOf<String>()
            attempted.asReversed().forEach { index ->
                val before = current[index]
                val result = runCatching {
                    if (before.existed) workspace.write(projectId, before.path, before.content)
                    else if (workspace.exists(projectId, before.path)) workspace.delete(projectId, before.path)
                    else WorkspaceOperationResult(true, "Файл и так отсутствует")
                }.getOrElse { WorkspaceOperationResult(false, it.message ?: "Ошибка обратного отката") }
                if (!result.success) rollbackFailures += "${before.path}: ${result.message}"
            }
            val detail = if (rollbackFailures.isEmpty()) "Исходное состояние восстановлено."
                else "ОШИБКА обратного отката: ${rollbackFailures.joinToString()}"
            throw IllegalStateException("Не удалось восстановить резервную копию (${failure.message}). $detail", failure)
        }
        return "Восстановлено файлов: ${entries.length()}"
    }
}
