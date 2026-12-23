package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelLoadAdvisorTest {
    @Test fun reportsUnknownWhenMeasurementsAreUnavailable() {
        assertEquals(
            ModelLoadRisk.UNKNOWN,
            ModelLoadAdvisor.assess(1024, 0, false, -1).risk
        )
    }

    @Test fun mmapDoesNotTreatFileLargerThanRamAsImmediateLoadFailure() {
        val result = ModelLoadAdvisor.assess(
            7L * 1024 * 1024 * 1024,
            4096,
            false,
            0,
            usesMemoryMapping = true
        )
        assertEquals(ModelLoadRisk.ELEVATED, result.risk)
        assertTrue(result.message.contains("mmap"))
        assertTrue(result.message.contains("KV-cache"))
    }

    @Test fun nonMappedLoadWarnsWhenFileIsLargerThanCurrentlyAvailableRam() {
        val result = ModelLoadAdvisor.assess(
            5L * 1024 * 1024 * 1024,
            4096,
            false,
            0,
            usesMemoryMapping = false
        )
        assertEquals(ModelLoadRisk.HIGH, result.risk)
    }

    @Test fun warnsWhenMemoryHeadroomIsSmall() {
        val result = ModelLoadAdvisor.assess(3L * 1024 * 1024 * 1024, 4096, false, 0)
        assertEquals(ModelLoadRisk.ELEVATED, result.risk)
    }

    @Test fun reportsNormalOnlyAsAnAdvisoryNotCompatibilityGuarantee() {
        val result = ModelLoadAdvisor.assess(1024, 4096, false, 0)
        assertEquals(ModelLoadRisk.NORMAL, result.risk)
        assertTrue(result.message.contains("не гарантирует"))
    }

    @Test fun extremeRamMeasurementDoesNotOverflowIntoFalseHighRisk() {
        val result = ModelLoadAdvisor.assess(1024, Long.MAX_VALUE, false, 0)
        assertEquals(ModelLoadRisk.NORMAL, result.risk)
    }

    @Test fun recommendsDeferringDuringLowMemoryOrCriticalThermalState() {
        assertEquals(
            ModelLoadRisk.DEFER,
            ModelLoadAdvisor.assess(1024, 4096, true, 0).risk
        )
        assertEquals(
            ModelLoadRisk.DEFER,
            ModelLoadAdvisor.assess(1024, 4096, false, 4).risk
        )
    }
}
