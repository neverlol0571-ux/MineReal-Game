package studio.minereal.game.core

import kotlinx.coroutines.flow.Flow

/** Text generation boundary shared by local GGUF and trusted remote development providers. */
interface TaskGenerationProvider {
    fun stream(sessionId: String, prompt: String, maxTokens: Int = 512, projectId: String? = null): Flow<String>
}
