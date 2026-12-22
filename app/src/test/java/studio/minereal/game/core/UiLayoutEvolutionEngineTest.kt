package studio.minereal.game.core

import java.nio.file.Files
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
        assertEquals(18, UiLayoutProfile.DEFAULT.copy(density = UiLayoutProfile.Density.COMFORTABLE).sectionGapDp)
        assertEquals(8, UiLayoutProfile.DEFAULT.copy(cardShape = UiLayoutProfile.CardShape.SQUARE).cardRadiusDp)
    }
}
