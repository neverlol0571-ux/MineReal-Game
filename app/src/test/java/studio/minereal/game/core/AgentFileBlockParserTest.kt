package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFileBlockParserTest {
    private val parser = AgentFileBlockParser()

    @Test fun parsesMultipleFilesAndPreservesContent() {
        val result = parser.parse("Готово\n<<<FILE: src/Main.kt>>>\nfun main() = Unit\n<<<END_FILE>>>\n<<<FILE: README.md>>>\n# Проект\nОписание\n<<<END_FILE>>>")
        assertEquals(2, result.files.size)
        assertEquals("src/Main.kt", result.files[0].path)
        assertEquals("fun main() = Unit", result.files[0].content)
        assertTrue(result.rejected.isEmpty())
    }

    @Test fun rejectsTraversalAndAbsolutePaths() {
        val result = parser.parse("<<<FILE: ../escape.kt>>>\nx\n<<<END_FILE>>>\n<<<FILE: /absolute.kt>>>\ny\n<<<END_FILE>>>")
        assertTrue(result.files.isEmpty())
        assertEquals(2, result.rejected.size)
    }

    @Test fun rejectsDuplicatePathsAndExcessFiles() {
        val result = parser.parse("<<<FILE: A.kt>>>\na\n<<<END_FILE>>>\n<<<FILE: A.kt>>>\nb\n<<<END_FILE>>>\n<<<FILE: B.kt>>>\nc\n<<<END_FILE>>>", maxFiles = 1)
        assertEquals(1, result.files.size)
        assertEquals("a", result.files.single().content)
        assertEquals(2, result.rejected.size)
    }

    @Test fun reportsUnclosedBlocks() {
        val result = parser.parse("<<<FILE: Broken.kt>>>\nnot closed")
        assertTrue(result.files.isEmpty())
        assertTrue(result.rejected.any { it.contains("незакрытый") })
    }
}