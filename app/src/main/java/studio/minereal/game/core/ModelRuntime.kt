package studio.minereal.game.core

/**
 * Stable boundary for a future on-device inference backend (e.g. llama.cpp JNI).
 * This repository does not yet ship a model or native inference implementation.
 */
interface ModelRuntime {
    val isLoaded: Boolean
    suspend fun load(modelPath: String): Result<Unit>
    suspend fun generate(messages: List<ChatMessage>, maxTokens: Int = 512): Result<String>
    fun unload()
}

class UnavailableModelRuntime : ModelRuntime {
    override val isLoaded: Boolean = false
    override suspend fun load(modelPath: String) = Result.failure<Unit>(IllegalStateException("Локальный inference backend ещё не подключён"))
    override suspend fun generate(messages: List<ChatMessage>, maxTokens: Int) = Result.failure<String>(IllegalStateException("Модель не загружена"))
    override fun unload() = Unit
}
