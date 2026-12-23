package studio.minereal.game.core

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

data class WorkspaceEntry(val path: String, val directory: Boolean, val sizeBytes: Long)

data class WorkspaceOperationResult(val success: Boolean, val message: String, val content: String? = null)

/**
 * Permission-bounded project file access.
 * Paths are always relative to a registered app-private project root.
 * This is a filesystem boundary, not an execution sandbox for untrusted code.
 */
class ProjectWorkspaceTools(context: Context, private val repository: WorkspaceRepository) {
    private val projectsRoot = File(context.filesDir, "minereal_workspace/projects").canonicalFile
    private val maxReadBytes = 512 * 1024L
    private val maxWriteBytes = 256 * 1024L
    private val maxEntries = 500

    private fun projectRoot(projectId: String): File {
        require(projectId.isNotBlank()) { "Не указан проект" }
        val project = repository.projects().firstOrNull { it.id == projectId }
            ?: throw IllegalArgumentException("Проект не найден")
        val root = File(project.path).canonicalFile
        require(root.toPath().startsWith(projectsRoot.toPath())) { "Путь проекта вне рабочей области" }
        require(root.isDirectory) { "Папка проекта недоступна" }
        return root
    }

    /** Returns the canonical private project root for an explicitly consented build process. */
    internal fun buildDirectory(projectId: String): File = projectRoot(projectId)

    private fun resolve(root: File, relativePath: String, allowMissingLeaf: Boolean): File {
        val raw = relativePath.trim()
        require(raw.isNotEmpty() && raw.length <= 512) { "Некорректный путь" }
        require(!raw.startsWith("/") && !raw.startsWith("\\") && !raw.contains(':')) { "Нужен относительный путь" }
        val segments = raw.replace('\\', '/').split('/')
        require(segments.none { it.isBlank() || it == "." || it == ".." }) { "Путь содержит запрещённый сегмент" }
        var current = root
        segments.forEachIndexed { index, segment ->
            current = File(current, segment)
            if (current.exists()) {
                require(!java.nio.file.Files.isSymbolicLink(current.toPath())) { "Символические ссылки запрещены" }
            } else if (!(allowMissingLeaf && index == segments.lastIndex)) {
                // Missing parent directories are allowed only for a write; create them later.
                require(allowMissingLeaf) { "Файл или папка не найдены" }
            }
        }
        val canonical = current.canonicalFile
        require(canonical.toPath().startsWith(root.canonicalFile.toPath())) { "Выход за границы проекта" }
        return canonical
    }

    @Synchronized
    fun list(projectId: String, relativeDirectory: String = ""): List<WorkspaceEntry> {
        val root = projectRoot(projectId)
        val dir = if (relativeDirectory.isBlank()) root else resolve(root, relativeDirectory, false)
        require(dir.isDirectory) { "Указанный путь не является папкой" }
        return (dir.listFiles() ?: emptyArray()).take(maxEntries).map { child ->
            require(!java.nio.file.Files.isSymbolicLink(child.toPath())) { "Обнаружена символическая ссылка" }
            WorkspaceEntry(child.relativeTo(root).invariantSeparatorsPath, child.isDirectory, if (child.isFile) child.length() else 0L)
        }.sortedWith(compareBy<WorkspaceEntry> { !it.directory }.thenBy { it.path })
    }

    @Synchronized
    fun read(projectId: String, relativePath: String): String {
        val file = resolve(projectRoot(projectId), relativePath, false)
        require(file.isFile) { "Это не файл" }
        require(file.length() <= maxReadBytes) { "Файл слишком большой для чтения" }
        val allowed = setOf("txt", "md", "json", "xml", "kt", "kts", "java", "py", "js", "ts", "html", "css", "gradle", "properties", "yml", "yaml", "toml", "sh", "c", "cpp", "h", "hpp")
        require(file.extension.lowercase() in allowed) { "Тип файла не разрешён для текстового чтения" }
        return file.readText(Charsets.UTF_8)
    }

    @Synchronized
    fun exists(projectId: String, relativePath: String): Boolean {
        val root = projectRoot(projectId)
        return resolve(root, relativePath, true).isFile
    }

    @Synchronized
    fun delete(projectId: String, relativePath: String): WorkspaceOperationResult {
        return try {
            val file = resolve(projectRoot(projectId), relativePath, false)
            require(file.isFile) { "Это не файл" }
            require(file.delete()) { "Не удалось удалить файл" }
            WorkspaceOperationResult(true, "Файл удалён: $relativePath")
        } catch (error: Exception) {
            WorkspaceOperationResult(false, error.message ?: "Ошибка удаления")
        }
    }

    @Synchronized
    fun write(projectId: String, relativePath: String, content: String): WorkspaceOperationResult {
        return try {
            require(content.toByteArray(Charsets.UTF_8).size <= maxWriteBytes) { "Содержимое превышает лимит 256 КБ" }
            val root = projectRoot(projectId)
            val file = resolve(root, relativePath, true)
            require(!file.exists() || file.isFile) { "Путь занят папкой" }
            val allowed = setOf("txt", "md", "json", "xml", "kt", "kts", "java", "py", "js", "ts", "html", "css", "gradle", "properties", "yml", "yaml", "toml", "sh", "c", "cpp", "h", "hpp")
            require(file.extension.lowercase() in allowed) { "Тип файла не разрешён для записи" }
            val requestedParent = file.parentFile ?: root
            require(requestedParent.mkdirs() || requestedParent.isDirectory) { "Не удалось создать папку назначения" }
            val parent = requestedParent.canonicalFile
            require(parent.toPath().startsWith(root.toPath())) { "Родительская папка вне проекта" }
            // Re-resolve after creating parent directories to catch symlinks or
            // path replacement that appeared between the initial validation and write.
            val checkedTarget = resolve(root, relativePath, true)
            require(checkedTarget == File(parent, file.name).canonicalFile) { "Путь назначения изменился во время записи" }
            require(!Files.isSymbolicLink(parent.toPath())) { "Символические ссылки запрещены" }
            val temp = File(parent, ".${file.name}.${UUID.randomUUID()}.tmp")
            try {
                FileOutputStream(temp).use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                    stream.fd.sync()
                }
                try {
                    Files.move(temp.toPath(), file.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
            WorkspaceOperationResult(true, "Файл безопасно сохранён: ${relativePath}")
        } catch (error: Exception) {
            WorkspaceOperationResult(false, error.message ?: "Ошибка записи")
        }
    }
}
