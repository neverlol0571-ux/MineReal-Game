package studio.minereal.game.core

import java.nio.file.Files
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class UiLayoutEvolutionEngineTest {
    private fun proposal(name: String = "Compact Studio") = """
        {"name":"$name","density":"COMPACT","header":"COMPACT","cardShape":"SOFT"}
    """.trimIndent()

    @Test fun validatesPersistsAndRestoresAllowListedLayoutPresets() {
        val engine = UiLayoutEvolutionEngine(Files.createTempDirectory("ui-layout").toFile())
        val applied = engine.applyModelProposal(proposal())
        assertEquals("Compact Studio", applied.name)
        assertEquals(UiLayoutProfile.Density.COMPACT, engine.current().density)
        assertEquals(UiLayoutProfile.DEFAULT, engine.restorePrevious())
        assertEquals("Compact Studio", engine.history().first().name)
    }

    @Test fun rejectsCodeLikeExtraFieldsAndUnknownPresetsWithoutMutation() {
        val engine = UiLayoutEvolutionEngine(Files.createTempDirectory("ui-layout-invalid").toFile())
        assertThrows(IllegalArgumentException::class.java) {
            engine.applyModelProposal(proposal().replace("\"name\":", "\"execute\":\"true\",\"name\":"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            engine.applyModelProposal(proposal().replace("COMPACT", "INJECTED"))
        }
        assertEquals(UiLayoutProfile.DEFAULT, engine.current())
        assertTrue(engine.history().isEmpty())
    }

    @Test fun mapsPresetsToBoundedPhoneFriendlySpacing() {
        assertEquals(12, UiLayoutProfile.DEFAULT.copy(density = UiLayoutProfile.Density.COMPACT).contentPaddingDp)
        assertEquals(14, UiLayoutProfile.DEFAULT.copy(density = UiLayoutProfile.Density.COMFORTABLE).sectionGapDp)
        assertEquals(8, UiLayoutProfile.DEFAULT.copy(cardShape = UiLayoutProfile.CardShape.SQUARE).cardRadiusDp)
    }

    @Test fun damagedCurrentProfileAndHistoryAreNeverSilentlyReplaced() {
        val root = Files.createTempDirectory("ui-layout-damaged").toFile()
        val engine = UiLayoutEvolutionEngine(root)
        val currentFile = java.io.File(root, "layout-profile.json")
        currentFile.writeText("{broken")
        assertThrows(IOException::class.java) { engine.current() }
        assertEquals("{broken", currentFile.readText())

        currentFile.delete()
        val historyFile = java.io.File(root, "layout-history.json")
        historyFile.writeText("[{broken]")
        assertThrows(IOException::class.java) { engine.applyModelProposal(proposal()) }
        assertEquals("[{broken]", historyFile.readText())
        assertFalse(currentFile.exists())
    }
}
