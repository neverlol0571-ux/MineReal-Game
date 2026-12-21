package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveResourceGovernorTest {
    @Test fun normalResourcesAllowFourAgents() {
        val result = AdaptiveResourceGovernor.decide(
            DeviceSnapshot(12288, 8192, false, 0, 512),
            appInForeground = true
        )
        assertEquals(4, result.maxConcurrentAgents)
        assertTrue(result.allowBackgroundWork)
    }

    @Test fun lowMemoryPausesAgentWork() {
        val result = AdaptiveResourceGovernor.decide(
            DeviceSnapshot(12288, 700, true, 0, 9000),
            appInForeground = true
        )
        assertEquals(0, result.maxConcurrentAgents)
        assertEquals("Защита памяти", result.mode)
        assertFalse(result.allowBackgroundWork)
    }

    @Test fun criticalThermalStatusPausesAgentWork() {
        val result = AdaptiveResourceGovernor.decide(
            DeviceSnapshot(12288, 5000, false, 4, 1000),
            appInForeground = true
        )
        assertEquals(0, result.maxConcurrentAgents)
        assertEquals("Пауза вычислений", result.mode)
    }

    @Test fun moderatePressureReducesParallelism() {
        val result = AdaptiveResourceGovernor.decide(
            DeviceSnapshot(12288, 1500, false, 0, 1000),
            appInForeground = true
        )
        assertEquals(2, result.maxConcurrentAgents)
        assertEquals(512, result.generationTokenLimit)
    }
}
