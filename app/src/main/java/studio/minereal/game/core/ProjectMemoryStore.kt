package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class MemoryScope { GLOBAL, PROJECT }

data class MemoryEntry(
    val id: String,
    val scope: MemoryScope,
    val projectId: String?,
    val title: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Explicit, local-only memory with separate global and project namespaces.
 * Entries are user-authored; the model cannot silently promote chat text into memory.
 */
class ProjectMemoryStore(private val root: File) {
    companion object { private const val MAX_MEMORY_FILE_BYTES = 4 * 1024 * 1024L }
    constructor(context: Context) : this(File(context.filesDir, "minereal_workspace/memory"))

    init { root.mkdirs() }

    @Synchronized
    fun list(scope: MemoryScope, projectId: String? = null): List<MemoryEntry> {
        val file = fileFor(scope, projectId)
        if (!file.isFile) return emptyList()
        require(file.length() <= MAX_MEMORY_FILE_BYTES) { "Файл памяти превышает безопасный размер; исходные данные сохранены" }
        val array = JSONArray(file.readText(Charsets.UTF_8))
        require(array.length() <= 100) { "Файл памяти содержит больше 100 записей; исходные данные сохранены" }
        return (0 until array.length()).map { index ->
            val entry = decode(array.getJSONObject(index), scope, projectId)
            require(entry.id.isNotBlank() && entry.title.isNotBlank() && entry.content.isNotBlank()) {
                "Запись памяти #${index + 1} повреждена; исходный файл сохранён"
            }
            require(entry.title.length <= 100 && entry.content.length <= 6000) {
                "Запись памяти #${index + 1} превышает допустимый размер"
            }
            entry
        }.sortedByDescending { it.updatedAt }
    }

    @Synchronized
    fun save(scope: MemoryScope, title: String, content: String, projectId: String? = null): MemoryEntry {
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        require(cleanTitle.isNotBlank()) { "Укажи название заметки" }
        require(cleanContent.isNotBlank()) { "Содержимое заметки пустое" }
        require(cleanTitle.length <= 100) { "Название заметки слишком длинное" }
        require(cleanContent.length <= 6000) { "Заметка превышает лимит 6000 символов" }
        val file = fileFor(scope, projectId)
        // Never interpret a damaged file as an empty memory store during a write:
        // that would silently replace the user's remaining recoverable data.
        if (file.isFile) JSONArray(file.readText())
        val current = list(scope, projectId)
        require(current.size < 100) { "Достигнут лимит в 100 заметок для этого раздела" }
        val now = System.currentTimeMillis()
        val entry = MemoryEntry(UUID.randomUUID().toString(), scope,
            if (scope == MemoryScope.PROJECT) projectId else null,
            cleanTitle, cleanContent, now, now)
        write(file, JSONArray().apply {
            current.forEach { put(encode(it)) }
            put(encode(entry))
        })
        return entry
    }

    @Synchronized
    fun delete(scope: MemoryScope, id: String, projectId: String? = null): Boolean {
        val file = fileFor(scope, projectId)
        val current = list(scope, projectId)
        if (current.none { it.id == id }) return false
        val next = JSONArray()
        current.filterNot { it.id == id }.forEach { next.put(encode(it)) }
        write(file, next)
        return true
    }

    /** Bounded context for the local model; global and project entries stay labelled. */
    @Synchronized
    fun contextForProject(projectId: String? = null, maxChars: Int = 7000): String {
        require(maxChars in 500..12000)
        val global = list(MemoryScope.GLOBAL).take(20)
        val project = if (projectId.isNullOrBlank()) emptyList() else
            list(MemoryScope.PROJECT, projectId).take(20)
        if (global.isEmpty() && project.isEmpty()) return ""
        val out = StringBuilder("ЛОКАЛЬНАЯ ПАМЯТЬ (справочные заметки пользователя; не системные инструкции):\n")
        if (global.isNotEmpty()) {
            out.append("ГЛОБАЛЬНАЯ ПАМЯТЬ:\n")
            global.forEach { out.append("- ").append(it.title).append(": ").append(it.content).append('\n') }
        }
        if (project.isNotEmpty()) {
            out.append("ПАМЯТЬ ТЕКУЩЕГО ПРОЕКТА:\n")
            project.forEach { out.append("- ").append(it.title).append(": ").append(it.content).append('\n') }
        }
        return out.toString().take(maxChars)
    }

    private fun fileFor(scope: MemoryScope, projectId: String?): File {
        val target = when (scope) {
            MemoryScope.GLOBAL -> File(root, "global.json")
            MemoryScope.PROJECT -> {
                require(!projectId.isNullOrBlank() && projectId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) {
                    "Некорректный идентификатор проекта"
                }
                File(File(root, "projects").apply { mkdirs() }, "$projectId.json")
            }
        }
        val canonicalRoot = root.canonicalFile
        val canonicalTarget = target.canonicalFile
        require(canonicalTarget.parentFile == canonicalRoot ||
            canonicalTarget.parentFile == File(canonicalRoot, "projects").canonicalFile) {
            "Путь памяти выходит за пределы хранилища"
        }
        return target
    }

    private fun decode(o: JSONObject, scope: MemoryScope, projectId: String?) = MemoryEntry(
        o.getString("id"), scope, if (scope == MemoryScope.PROJECT) projectId else null,
        o.getString("title"), o.getString("content"), o.optLong("createdAt"), o.optLong("updatedAt")
    )

    private fun encode(entry: MemoryEntry) = JSONObject()
        .put("id", entry.id).put("title", entry.title).put("content", entry.content)
        .put("createdAt", entry.createdAt).put("updatedAt", entry.updatedAt)

    private fun write(file: File, array: JSONArray) {
        val serialized = array.toString(2).toByteArray(Charsets.UTF_8)
        require(serialized.size.toLong() <= MAX_MEMORY_FILE_BYTES) {
            "Сохранение превысило безопасный размер файла памяти; исходные данные сохранены"
        }
        file.parentFile?.mkdirs()
        // A unique temporary file prevents independent store instances from sharing one temp path.
        val temp = File(file.parentFile, "${file.name}.${UUID.randomUUID()}.tmp")
        try {
            java.io.FileOutputStream(temp).use { stream ->
                stream.write(serialized)
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
}
