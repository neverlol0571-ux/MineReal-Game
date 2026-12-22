package studio.minereal.game.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ChatMessage(val id: String, val role: String, val text: String, val createdAt: Long)
data class ChatSession(val id: String, val title: String, val updatedAt: Long)

/** Durable local chat history. No network calls and no external storage access. */
class ConversationStore(context: Context) {
    private val root = File(context.filesDir, "minereal_workspace/chats").apply { mkdirs() }

    @Synchronized fun sessions(): List<ChatSession> = root.listFiles()
        ?.filter { it.isDirectory }
        ?.mapNotNull { dir ->
            runCatching {
                val meta = JSONObject(File(dir, "session.json").readText())
                ChatSession(meta.getString("id"), meta.optString("title", "Новый чат"), meta.optLong("updatedAt"))
            }.getOrNull()
        }?.sortedByDescending { it.updatedAt } ?: emptyList()

    @Synchronized fun createSession(title: String = "Новый чат"): ChatSession {
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val session = ChatSession(id, title.take(80), System.currentTimeMillis())
        atomicWrite(File(dir, "session.json"), JSONObject().put("id", id).put("title", session.title).put("updatedAt", session.updatedAt).toString(2))
        atomicWrite(File(dir, "messages.json"), "[]")
        return session
    }

    @Synchronized fun messages(sessionId: String): List<ChatMessage> {
        if (!isValidSessionId(sessionId)) return emptyList()
        val file = File(File(root, sessionId), "messages.json")
        if (!file.canonicalPath.startsWith(root.canonicalPath + File.separator) || !file.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let {
                ChatMessage(it.optString("id"), it.optString("role"), it.optString("text"), it.optLong("createdAt"))
            } }
        }.getOrDefault(emptyList())
    }

    @Synchronized fun append(sessionId: String, role: String, text: String) {
        require(role == "user" || role == "assistant" || role == "system")
        require(isValidSessionId(sessionId)) { "Некорректный ID диалога" }
        val dir = File(root, sessionId)
        require(dir.canonicalPath.startsWith(root.canonicalPath + File.separator) && dir.isDirectory)
        val file = File(dir, "messages.json")
        val array = if (file.exists()) JSONArray(file.readText()) else JSONArray()
        array.put(JSONObject().put("id", UUID.randomUUID().toString()).put("role", role).put("text", text.take(50000)).put("createdAt", System.currentTimeMillis()))
        atomicWrite(file, array.toString())
        val metaFile = File(dir, "session.json")
        val meta = JSONObject(metaFile.readText())
        meta.put("updatedAt", System.currentTimeMillis())
        if (role == "user" && meta.optString("title") == "Новый чат") meta.put("title", text.take(60))
        atomicWrite(metaFile, meta.toString(2))
    }

    private fun isValidSessionId(value: String): Boolean =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    /** Flushes the temporary file before replacing the visible state. */
    private fun atomicWrite(target: File, content: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        try {
            java.io.FileOutputStream(temp).use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
}
