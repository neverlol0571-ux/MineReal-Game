package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class ConversationStoreTest {
    private fun tempRoot(): File = Files.createTempDirectory("minereal-chats-test").toFile()

    @Test fun damagedMessageHistoryIsReportedAndPreserved() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/messages.json")
        val damaged = """[{"id":"ok","role":"user","text":"hello","createdAt":1}, {"broken":"""
        file.writeText(damaged)

        val error = assertThrows(IOException::class.java) { store.messages(session.id) }

        assertEquals(damaged, file.readText())
        assert(error.message!!.contains("исходный файл сохранён"))
    }

    @Test fun damagedSessionMetadataIsReportedInsteadOfSkipped() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val valid = store.createSession("Рабочий чат")
        val damaged = store.createSession("Повреждённый")
        val metadata = File(root, "${damaged.id}/session.json")
        val original = """{"id":"""
        metadata.writeText(original)

        assertThrows(IOException::class.java) { store.sessions() }
        assertEquals(original, metadata.readText())
        assertEquals("Рабочий чат", File(root, "${valid.id}/session.json").let {
            org.json.JSONObject(it.readText()).getString("title")
        })
    }

    @Test fun malformedMessageEntryIsNotSilentlyDropped() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/messages.json")
        val damaged = """[{"id":"1","role":"user","text":"ok","createdAt":1}, null]"""
        file.writeText(damaged)

        assertThrows(IOException::class.java) { store.messages(session.id) }
        assertEquals(damaged, file.readText())
    }
    @Test fun appendRefusesToModifyDamagedHistory() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/messages.json")
        val damaged = """[null]"""
        file.writeText(damaged)

        assertThrows(IOException::class.java) { store.append(session.id, "user", "new message") }
        assertEquals(damaged, file.readText())
    }

    @Test fun oversizedMessageHistoryIsRejectedAndPreserved() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/messages.json")
        val damaged = "x".repeat(8 * 1024 * 1024 + 1)
        file.writeText(damaged)

        val error = assertThrows(IOException::class.java) { store.messages(session.id) }

        assert(error.message!!.contains("безопасный размер"))
        assertEquals(damaged, file.readText())
    }

    @Test fun appendRefusesMessageThatWouldExceedFileSizeWithoutChangingHistory() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/messages.json")
        val existingText = "a".repeat(8 * 1024 * 1024 - 1000)
        val original = org.json.JSONArray().put(org.json.JSONObject()
            .put("id", "large-message")
            .put("role", "user")
            .put("text", existingText)
            .put("createdAt", 1L)).toString()
        file.writeText(original)
        assert(file.length() < 8 * 1024 * 1024L)

        val error = assertThrows(IOException::class.java) {
            store.append(session.id, "assistant", "b".repeat(50000))
        }

        assert(error.message!!.contains("превысит безопасный размер"))
        assertEquals(original, file.readText())
    }

    @Test fun appendRejectsOversizedMetadataWithoutChangingHistory() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/session.json")
        val original = org.json.JSONObject()
            .put("id", session.id)
            .put("title", "Новый чат")
            .put("updatedAt", session.updatedAt)
            .put("padding", "x".repeat(17 * 1024))
            .toString()
        file.writeText(original)
        val messages = File(root, "${session.id}/messages.json")
        val messagesBefore = messages.readText()

        val error = assertThrows(IOException::class.java) {
            store.append(session.id, "user", "new message")
        }

        assert(error.message!!.contains("Метаданные чата"))
        assertEquals(original, file.readText())
        assertEquals(messagesBefore, messages.readText())
    }

    @Test fun appendRefusesToExceedMessageCountWithoutDroppingHistory() {
        val root = tempRoot()
        val store = ConversationStore(root)
        val session = store.createSession()
        val file = File(root, "${session.id}/messages.json")
        val entries = org.json.JSONArray()
        repeat(5000) { index ->
            entries.put(org.json.JSONObject()
                .put("id", "message-$index")
                .put("role", "user")
                .put("text", "message")
                .put("createdAt", index.toLong()))
        }
        val original = entries.toString()
        file.writeText(original)

        val error = assertThrows(IOException::class.java) {
            store.append(session.id, "user", "must not be appended")
        }

        assert(error.message!!.contains("лимит 5000"))
        assertEquals(original, file.readText())
    }

}
