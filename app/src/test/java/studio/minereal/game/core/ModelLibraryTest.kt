package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelLibraryTest {
    private fun entry(
        id: String = "helper-7b",
        category: ModelCategory = ModelCategory.AGENT
    ) = ModelLibraryEntry(
        id = id,
        displayName = "Helper 7B",
        publisher = "Example publisher",
        category = category,
        parametersBillions = 7.0,
        quantization = ModelQuantization.Q4_K_M,
        downloadBytes = 4_500_000_000L,
        estimatedRamMb = 5_500,
        contextLength = 8192,
        architecture = "llama",
        languageTags = setOf("ru", "en"),
        capabilities = setOf("coding", "chat"),
        license = "See publisher license",
        sourceName = "Official model repository",
        downloadUrl = "https://models.example.org/helper-7b.gguf",
        sha256 = "a".repeat(64)
    )

    @Test fun categoriesAndSearchAreFiltered() {
        val snapshot = ModelLibrarySnapshot(
            listOf(entry(), entry("game-3b", ModelCategory.GAME)),
            "v1",
            1L
        )
        assertEquals(1, snapshot.byCategory(ModelCategory.AGENT).size)
        assertEquals("helper-7b", snapshot.search("coding").single().id)
    }

    @Test fun manifestRejectsMissingIntegrityAndInsecureUrls() {
        val invalid = entry().copy(downloadUrl = "http://models.example.org/model.gguf", sha256 = "")
        assertTrue(invalid.validate() != null)
    }

    @Test fun helperSelectionAllowsAtMostSevenInstalledModels() {
        val installed = (0..7).map { "helper-$it" }.toSet() + "f16-7b"
        assertNull(DeveloperAgentSelection(
            mainModelId = "f16-7b",
            enabledHelperModelIds = (0..6).map { "helper-$it" }.toSet()
        ).validate(installed))
        assertTrue(DeveloperAgentSelection(
            mainModelId = "f16-7b",
            enabledHelperModelIds = (0..7).map { "helper-$it" }.toSet()
        ).validate(installed) != null)
    }

    @Test fun unavailableModelsCannotBeEnabledAndDisableDoesNotChangeInstallState() {
        val unavailable = ModelRuntimeToggle("helper-7b", ModelInstallState.NOT_INSTALLED, true)
        assertFalse(unavailable.validate() == null)
        val disabled = ModelRuntimeToggle("helper-7b", ModelInstallState.INSTALLED, false)
        assertNull(disabled.validate())
        assertEquals(ModelInstallState.INSTALLED, disabled.installState)
    }
}
