package studio.minereal.game.core

import kotlinx.coroutines.flow.Flow

/** Routes Game Studio tasks to the selected local or remote generation provider. */
class RoutingTaskGenerationProvider(
    private val local: TaskGenerationProvider,
    private val remote: TaskGenerationProvider,
    private val settings: RemoteGatewaySettingsProvider
) : TaskGenerationProvider {
    override fun stream(sessionId: String, prompt: String, maxTokens: Int, projectId: String?): Flow<String> =
        if (settings.current().enabled) remote.stream(sessionId, prompt, maxTokens, projectId)
        else local.stream(sessionId, prompt, maxTokens, projectId)
}
