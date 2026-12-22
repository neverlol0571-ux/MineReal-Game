package studio.minereal.game.core

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class UiEvolutionEngineTest {
    private fun proposal(name: String = "Aurora Glass") = """
        {
          "name":"$name",
          "background":"#10131F",
          "surface":"#20283A",
          "primary":"#A9B8FF",
          "accent":"#FFB36B",
          "text":"#FFFFFF",
          "muted":"#B8C4DA",
          "gradientStart":"#493A78",
          "gradientEnd":"#17263A"
        }
    """.trimIndent()

    @Test fun acceptsAndPersistsAValidModelTheme() {
        val engine = UiEvolutionEngine(Files.createTempDirectory("ui-evolution").toFile())
        val applied = engine.applyModelProposal(proposal())
        assertEquals("Aurora Glass", applied.name)
        assertEquals(applied, engine.current())
        assertEquals(UiTheme.DEFAULT, engine.history().first())
    }

    @Test fun rejectsLowContrastAndUnsafeExtraFieldsWithoutChangingCurrentTheme() {
        val engine = UiEvolutionEngine(Files.createTempDirectory("ui-evolution-invalid").toFile())
        val before = engine.current()
        val lowContrast = proposal().replace("#FFFFFF", "#111111")
        assertThrows(IllegalArgumentException::class.java) { engine.applyModelProposal(lowContrast) }
        val extra = proposal().replace("\"name\":", "\"execute\":\"no\",\"name\":")
        assertThrows(IllegalArgumentException::class.java) { engine.applyModelProposal(extra) }
        assertEquals(before, engine.current())
    }

    @Test fun rejectsMalformedColorTokens() {
        val engine = UiEvolutionEngine(Files.createTempDirectory("ui-evolution-color").toFile())
        val malformed = proposal().replace("#A9B8FF", "red")
        assertThrows(IllegalArgumentException::class.java) { engine.applyModelProposal(malformed) }
        assertEquals(UiTheme.DEFAULT, engine.current())
    }

    @Test fun restoresPreviousThemeAndPersistsAutomaticSetting() {
        val engine = UiEvolutionEngine(Files.createTempDirectory("ui-evolution-restore").toFile())
        engine.setAutomaticEnabled(false)
        assertFalse(engine.isAutomaticEnabled())
        assertFalse(engine.shouldRunAutomatic(1000L))
        engine.setAutomaticEnabled(true)
        val firstWindow = 12L * 60L * 60L * 1000L
        assertTrue(engine.shouldRunAutomatic(firstWindow))
        engine.markAutomaticAttempt(firstWindow)
        assertFalse(engine.shouldRunAutomatic(firstWindow + 2000L))
        assertTrue(engine.shouldRunAutomatic(firstWindow * 2L))
        engine.applyModelProposal(proposal())
        assertEquals(UiTheme.DEFAULT, engine.restorePrevious())
        assertEquals(UiTheme.DEFAULT, engine.current())
        assertEquals("Aurora Glass", engine.history().first().name)
    }
}
