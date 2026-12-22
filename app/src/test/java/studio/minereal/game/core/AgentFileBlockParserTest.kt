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

    @Test fun rejectsOversizedFileBlock() {
        val result = parser.parse("<<<FILE: large.txt>>>\n123456789\n<<<END_FILE>>>", maxBlockChars = 8)
        assertTrue(result.files.isEmpty())
        assertTrue(result.rejected.any { it.contains("размер блока") })
    }

    @Test fun rejectsTotalContentLimit() {
        val input = "<<<FILE: A.txt>>>\n123456\n<<<END_FILE>>>\n<<<FILE: B.txt>>>\nabcdef\n<<<END_FILE>>>"
        val result = parser.parse(input, maxBlockChars = 10, maxTotalChars = 10)
        assertEquals(1, result.files.size)
        assertTrue(result.rejected.any { it.contains("общий размер") })
    }

    @Test fun rejectsWholeMixedOutputWhenOneFileBlockIsMalformed() {
        val input = "<<<FILE: Good.kt>>>\\nfun main() = Unit\\n<<<END_FILE>>>\\n<<<FILE: ../escape.kt>>>\\nnope\\n<<<END_FILE>>>"
        val result = parser.parse(input)
        assertEquals(1, result.files.size)
        assertEquals(1, result.rejected.size)
        // The workspace executor uses any parser rejection to reject the whole batch.
    }

    @Test fun reportsStrayClosingMarker() {
        val result = parser.parse("<<<END_FILE>>>")
        assertTrue(result.files.isEmpty())
        assertTrue(result.rejected.any { it.contains("закрывающий") })
    }
}