package studio.minereal.game.core

import kotlinx.coroutines.flow.Flow

/** Shared output budget for the local coordinator and native llama.cpp runtime. */
object GenerationLimits {
    const val MAX_LOCAL_OUTPUT_TOKENS = 4096
}

/** Text generation boundary shared by local GGUF and trusted remote development providers. */
interface TaskGenerationProvider {
    fun stream(sessionId: String, prompt: String, maxTokens: Int = 512, projectId: String? = null): Flow<String>
}
