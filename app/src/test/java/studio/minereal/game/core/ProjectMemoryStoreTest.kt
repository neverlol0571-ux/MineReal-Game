package studio.minereal.game.core

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ProjectMemoryStoreTest {
    @Test fun globalAndProjectMemoryRemainSeparated() {
        val root = Files.createTempDirectory("minereal-memory").toFile()
        val store = ProjectMemoryStore(root)
        store.save(MemoryScope.GLOBAL, "Язык", "Предпочитаю русский")
        store.save(MemoryScope.PROJECT, "Сборка", "Только ARM64", "project_a")

        val globalContext = store.contextForProject()
        val projectContext = store.contextForProject("project_a")

        assertTrue(globalContext.contains("Предпочитаю русский"))
        assertFalse(globalContext.contains("Только ARM64"))
        assertTrue(projectContext.contains("Предпочитаю русский"))
        assertTrue(projectContext.contains("Только ARM64"))
        assertFalse(store.contextForProject("project_b").contains("Только ARM64"))
    }

    @Test fun deletingMemoryRemovesItFromContext() {
        val root = Files.createTempDirectory("minereal-memory-delete").toFile()
        val store = ProjectMemoryStore(root)
        val entry = store.save(MemoryScope.GLOBAL, "Черновик", "Удалить меня")
        assertTrue(store.delete(MemoryScope.GLOBAL, entry.id))
        assertFalse(store.contextForProject().contains("Удалить меня"))
        assertFalse(store.delete(MemoryScope.GLOBAL, entry.id))
    }

    @Test fun savingDoesNotOverwriteCorruptedMemoryFile() {
        val root = Files.createTempDirectory("minereal-memory-corrupt").toFile()
        val store = ProjectMemoryStore(root)
        val memoryFile = java.io.File(root, "global.json")
        val damagedContent = "[{\"id\":\"recoverable-but-truncated"
        memoryFile.writeText(damagedContent)

        assertThrows(org.json.JSONException::class.java) {
            store.save(MemoryScope.GLOBAL, "Новая заметка", "Текст")
        }
        assertEquals(damagedContent, memoryFile.readText())
    }

    @Test fun partiallyCorruptedMemoryIsNotSilentlyDroppedOrOverwritten() {
        val root = Files.createTempDirectory("minereal-memory-partial-corrupt").toFile()
        val store = ProjectMemoryStore(root)
        val memoryFile = java.io.File(root, "global.json")
        val damagedContent = """[{"id":"ok","title":"Keep","content":"Recoverable","createdAt":1,"updatedAt":1},{"id":"broken"}]"""
        memoryFile.writeText(damagedContent)

        assertThrows(org.json.JSONException::class.java) {
            store.list(MemoryScope.GLOBAL)
        }
        assertThrows(org.json.JSONException::class.java) {
            store.save(MemoryScope.GLOBAL, "New", "Do not replace old data")
        }
        assertThrows(org.json.JSONException::class.java) {
            store.delete(MemoryScope.GLOBAL, "ok")
        }
        assertEquals(damagedContent, memoryFile.readText())
    }

    @Test fun oversizedMemoryFileIsRejectedWithoutChangingOriginalData() {
        val root = Files.createTempDirectory("minereal-memory-oversized").toFile()
        val store = ProjectMemoryStore(root)
        val memoryFile = java.io.File(root, "global.json")
        // JSON whitespace is valid, allowing the file-size guard to be tested before parsing data.
        val oversizedContent = "[" + " ".repeat(4 * 1024 * 1024) + "]"
        memoryFile.writeText(oversizedContent)

        assertThrows(IllegalArgumentException::class.java) {
            store.save(MemoryScope.GLOBAL, "New", "Do not replace existing data")
        }
        assertEquals(oversizedContent.length.toLong(), memoryFile.length())
        assertEquals(oversizedContent, memoryFile.readText())
    }

    @Test fun oversizedMalformedMemoryIsRejectedBySizeGuardBeforeParsing() {
        val root = Files.createTempDirectory("minereal-memory-oversized-malformed").toFile()
        val store = ProjectMemoryStore(root)
        val memoryFile = java.io.File(root, "global.json")
        val damagedContent = "x".repeat(4 * 1024 * 1024 + 1)
        memoryFile.writeText(damagedContent)

        assertThrows(IllegalArgumentException::class.java) {
            store.save(MemoryScope.GLOBAL, "New", "Do not replace existing data")
        }
        assertEquals(damagedContent.length.toLong(), memoryFile.length())
        assertEquals(damagedContent, memoryFile.readText())
    }

    @Test fun invalidProjectIdsAndOversizedEntriesAreRejected() {
        val store = ProjectMemoryStore(Files.createTempDirectory("minereal-memory-validation").toFile())
        assertThrows(IllegalArgumentException::class.java) {
            store.save(MemoryScope.PROJECT, "X", "Y", "../outside")
        }
        assertThrows(IllegalArgumentException::class.java) {
            store.save(MemoryScope.GLOBAL, "X", "z".repeat(6001))
        }
    }
}
