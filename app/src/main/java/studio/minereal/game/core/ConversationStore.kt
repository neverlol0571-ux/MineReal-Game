package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class ChatMessage(val id: String, val role: String, val text: String, val createdAt: Long)
data class ChatSession(val id: String, val title: String, val updatedAt: Long)

/** Durable local chat history. Corrupt records are reported, never silently discarded. */
class ConversationStore internal constructor(private val root: File) {
    companion object {
        private const val MAX_MESSAGES_FILE_BYTES = 8 * 1024 * 1024L
        private const val MAX_MESSAGES_PER_SESSION = 5000
        private const val MAX_SESSION_METADATA_BYTES = 16 * 1024L
    }
    constructor(context: Context) : this(File(context.filesDir, "minereal_workspace/chats"))

    init {
        if (!root.exists() && !root.mkdirs()) throw IOException("Не удалось создать каталог истории чатов")
        if (!root.isDirectory) throw IOException("Каталог истории чатов недоступен")
    }

    @Synchronized fun sessions(): List<ChatSession> {
        val directories = root.listFiles() ?: throw IOException("Не удалось прочитать каталог истории чатов")
        return directories.filter { it.isDirectory }.map { dir ->
            val file = File(dir, "session.json")
            if (!file.isFile) throw IOException("Отсутствует файл метаданных чата: ${dir.name}")
            try {
                if (file.length() > MAX_SESSION_METADATA_BYTES) throw IOException("Метаданные чата слишком велики: ${dir.name}")
                val meta = JSONObject(file.readText(Charsets.UTF_8))
                val id = meta.getString("id")
                if (!isValidSessionId(id) || id != dir.name) throw IOException("Некорректный ID чата: ${dir.name}")
                val title = meta.optString("title", "Новый чат")
                val updatedAt = meta.getLong("updatedAt")
                if (updatedAt < 0L) throw IOException("Некорректная дата чата: ${dir.name}")
                ChatSession(id, title, updatedAt)
            } catch (error: Exception) {
                if (error is IOException) throw error
                throw IOException("Не удалось прочитать метаданные чата ${dir.name}; исходный файл сохранён", error)
            }
        }.sortedByDescending { it.updatedAt }
    }

    @Synchronized fun createSession(title: String = "Новый чат"): ChatSession {
        val id = UUID.randomUUID().toString()
        val dir = File(root, id)
        if (!dir.mkdir()) throw IOException("Не удалось создать новый чат")
        val session = ChatSession(id, title.take(80), System.currentTimeMillis())
        try {
            atomicWrite(File(dir, "session.json"), JSONObject().put("id", id).put("title", session.title).put("updatedAt", session.updatedAt).toString(2))
            atomicWrite(File(dir, "messages.json"), "[]")
        } catch (error: Exception) {
            // This directory belongs only to the not-yet-created session.
            dir.deleteRecursively()
            throw IOException("Не удалось инициализировать новый чат; незавершённая сессия очищена", error)
        }
        return session
    }

    @Synchronized fun messages(sessionId: String): List<ChatMessage> {
        if (!isValidSessionId(sessionId)) return emptyList()
        val dir = File(root, sessionId)
        if (!dir.canonicalPath.startsWith(root.canonicalPath + File.separator)) throw IOException("Недопустимый путь истории чата")
        if (!dir.exists()) return emptyList()
        if (!dir.isDirectory) throw IOException("Каталог чата недоступен: $sessionId")
        val file = File(dir, "messages.json")
        if (!file.isFile) throw IOException("Отсутствует файл сообщений чата: $sessionId")
        try {
            if (file.length() > MAX_MESSAGES_FILE_BYTES) {
                throw IOException("История чата превышает безопасный размер; исходный файл сохранён")
            }
            val array = JSONArray(file.readText(Charsets.UTF_8))
            if (array.length() > MAX_MESSAGES_PER_SESSION) {
                throw IOException("История чата содержит больше $MAX_MESSAGES_PER_SESSION сообщений; исходный файл сохранён")
            }
            return (0 until array.length()).map { index ->
                val item = array.optJSONObject(index) ?: throw IOException("Повреждена запись сообщения №${index + 1}; исходная история сохранена")
                val id = item.getString("id")
                val role = item.getString("role")
                val text = item.getString("text")
                val createdAt = item.getLong("createdAt")
                if (id.isBlank() || role !in setOf("user", "assistant", "system") || createdAt < 0L) {
                    throw IOException("Некорректная запись сообщения №${index + 1}; исходная история сохранена")
                }
                ChatMessage(id, role, text, createdAt)
            }
        } catch (error: Exception) {
            if (error is IOException) throw error
            throw IOException("Не удалось прочитать историю чата $sessionId; исходный файл сохранён", error)
        }
    }

    @Synchronized fun append(sessionId: String, role: String, text: String) {
        require(role == "user" || role == "assistant" || role == "system")
        require(isValidSessionId(sessionId)) { "Некорректный ID диалога" }
        val dir = File(root, sessionId)
        require(dir.canonicalPath.startsWith(root.canonicalPath + File.separator) && dir.isDirectory)
        // Validate every existing record before changing either durable file.
        messages(sessionId)
        val file = File(dir, "messages.json")
        if (file.length() > MAX_MESSAGES_FILE_BYTES) throw IOException("История чата превышает безопасный размер; исходный файл сохранён")
        val array = JSONArray(file.readText(Charsets.UTF_8))
        if (array.length() >= MAX_MESSAGES_PER_SESSION) throw IOException("Достигнут лимит $MAX_MESSAGES_PER_SESSION сообщений; исходная история сохранена")
        val metaFile = File(dir, "session.json")
        if (!metaFile.isFile || metaFile.length() > MAX_SESSION_METADATA_BYTES) {
            throw IOException("Метаданные чата превышают безопасный размер или недоступны; исходный файл сохранён")
        }
        val meta = try { JSONObject(metaFile.readText(Charsets.UTF_8)) } catch (error: Exception) {
            throw IOException("Не удалось проверить метаданные чата $sessionId; исходный файл сохранён", error)
        }
        if (meta.optString("id") != sessionId || !meta.has("updatedAt")) {
            throw IOException("Некорректные метаданные чата $sessionId; исходный файл сохранён")
        }
        array.put(JSONObject().put("id", UUID.randomUUID().toString()).put("role", role).put("text", text.take(50000)).put("createdAt", System.currentTimeMillis()))
        val messagesContent = array.toString()
        if (messagesContent.toByteArray(Charsets.UTF_8).size > MAX_MESSAGES_FILE_BYTES) {
            throw IOException("Добавление сообщения превысит безопасный размер истории; исходный файл сохранён")
        }
        meta.put("updatedAt", System.currentTimeMillis())
        if (role == "user" && meta.optString("title") == "Новый чат") meta.put("title", text.take(60))
        val metadataContent = meta.toString(2)
        if (metadataContent.toByteArray(Charsets.UTF_8).size > MAX_SESSION_METADATA_BYTES) {
            throw IOException("Обновлённые метаданные чата превышают безопасный размер; исходный файл сохранён")
        }
        atomicWrite(file, messagesContent)
        atomicWrite(metaFile, metadataContent)
    }

    private fun isValidSessionId(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    /** Flushes a unique temporary file before replacing the visible state. */
    private fun atomicWrite(target: File, content: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + "." + UUID.randomUUID() + ".tmp")
        try {
            java.io.FileOutputStream(temp).use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
}
