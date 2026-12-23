package studio.minereal.game.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Streaming inference boundary. Implementations must serialize access to the native
 * context, emit UTF-8 text deltas, and release native resources from unload().
 */
interface ModelRuntime {
    val isLoaded: Boolean
    suspend fun load(modelPath: String): Result<Unit>
    fun generate(messages: List<ChatMessage>, maxTokens: Int = 512, projectId: String? = null): Flow<String>
    fun cancel()
    suspend fun unload()
}

/** Explicit fallback until a real ARM64 inference library is bundled. */
class UnavailableModelRuntime : ModelRuntime {
    override val isLoaded: Boolean = false
    override suspend fun load(modelPath: String): Result<Unit> =
        Result.failure(IllegalStateException("Локальный inference backend ещё не подключён"))
    override fun generate(messages: List<ChatMessage>, maxTokens: Int, projectId: String?): Flow<String> = flow {
        throw IllegalStateException("Модель не загружена: inference backend недоступен")
    }
    override fun cancel() = Unit
    override suspend fun unload() = Unit
}
