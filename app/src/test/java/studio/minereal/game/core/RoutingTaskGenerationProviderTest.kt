package studio.minereal.game.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTaskGenerationProviderTest {
    @Test
    fun localOutputBudgetSupportsGameStudioPlanAndExecutionCalls() {
        assertTrue(GenerationLimits.MAX_LOCAL_OUTPUT_TOKENS >= 2048)
    }

    private class FakeSettings(var remoteEnabled: Boolean) : RemoteGatewaySettingsProvider {
        override fun current() = RemoteGatewaySettings(
            baseUrl = "https://gateway.example",
            modelId = "test-model",
            sessionToken = "x".repeat(40),
            enabled = remoteEnabled
        )
    }

    private class FakeProvider(private val value: String) : TaskGenerationProvider {
        override fun stream(sessionId: String, prompt: String, maxTokens: Int, projectId: String?): Flow<String> =
            flowOf(value)
    }

    @Test
    fun routesToLocalProviderWhenRemoteModeIsDisabled() = runBlocking {
        val settings = FakeSettings(remoteEnabled = false)
        val provider = RoutingTaskGenerationProvider(FakeProvider("local"), FakeProvider("remote"), settings)
        val result = StringBuilder()
        provider.stream("session", "build an app", 128, "project").collect { result.append(it) }
        assertEquals("local", result.toString())
    }

    @Test
    fun routesToRemoteProviderOnlyAfterExplicitEnablement() = runBlocking {
        val settings = FakeSettings(remoteEnabled = true)
        val provider = RoutingTaskGenerationProvider(FakeProvider("local"), FakeProvider("remote"), settings)
        val result = StringBuilder()
        provider.stream("session", "build a game", 128, "project").collect { result.append(it) }
        assertEquals("remote", result.toString())
    }
}
