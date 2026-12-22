package studio.minereal.game.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class GenerationPhase { IDLE, LOADING, GENERATING, COMPLETED, CANCELLED, FAILED }

data class GenerationStatus(
    val phase: GenerationPhase = GenerationPhase.IDLE,
    val message: String = "",
    val error: String? = null
)

/**
 * Coordinates one model context and one active generation. The same mutex protects
 * model load/unload and generation, so native state cannot be replaced while tokens
 * are being produced and two collectors cannot enter the native context together.
 */
class GenerationCoordinator(
    private val catalog: ModelCatalog,
    private val conversations: ConversationStore,
    private val runtime: ModelRuntime
) {
    private val mutex = Mutex()
    private val mutableStatus = MutableStateFlow(GenerationStatus())
    val status: StateFlow<GenerationStatus> = mutableStatus.asStateFlow()
    @Volatile private var activeJob: Job? = null
    @Volatile private var loadedPath: String? = null

    fun isLoaded(path: String): Boolean = runtime.isLoaded && loadedPath == path

    suspend fun loadSelected(path: String): Result<Unit> = mutex.withLock {
        if (!catalog.contains(path)) {
            val error = IllegalArgumentException("Файл модели отсутствует в приватном каталоге")
            mutableStatus.value = GenerationStatus(GenerationPhase.FAILED, error = error.message)
            return@withLock Result.failure(error)
        }

        mutableStatus.value = GenerationStatus(GenerationPhase.LOADING, "Проверка и загрузка модели")
        // Invalidate the coordinator's path before touching native state. If either
        // unload or load fails, the old path must never be reported as usable.
        loadedPath = null
        try {
            runtime.unload()
            runtime.load(path).getOrThrow()
            loadedPath = path
            mutableStatus.value = GenerationStatus(GenerationPhase.IDLE, "Модель загружена")
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            runCatching { runtime.unload() }
            mutableStatus.value = GenerationStatus(GenerationPhase.CANCELLED, "Загрузка модели отменена")
            throw cancelled
        } catch (error: Throwable) {
            // A runtime may have allocated native resources before returning failure.
            // Best-effort cleanup makes a subsequent load a clean retry.
            loadedPath = null
            runCatching { runtime.unload() }
            mutableStatus.value = GenerationStatus(
                GenerationPhase.FAILED,
                message = "Не удалось загрузить модель",
                error = error.message ?: error::class.java.simpleName
            )
            Result.failure(error)
        }
    }

    fun stream(sessionId: String, prompt: String, maxTokens: Int = 512, projectId: String? = null): Flow<String> = flow {
        mutex.withLock {
            // A queued collector cannot replace the cancellation handle of the
            // generation currently in flight. Clear it even if validation or disk
            // persistence fails before native generation starts.
            activeJob = coroutineContext[Job]
            var nativeGenerationStarted = false
            try {
                require(prompt.isNotBlank()) { "Пустой запрос" }
                require(maxTokens in 1..1024) { "Лимит токенов должен быть от 1 до 1024" }
                require(runtime.isLoaded && loadedPath != null) { "Сначала загрузите локальную модель" }
                conversations.append(sessionId, "user", prompt)
                mutableStatus.value = GenerationStatus(GenerationPhase.GENERATING, "Модель генерирует ответ")
                val history = conversations.messages(sessionId).takeLast(48)
                val answer = StringBuilder()
                nativeGenerationStarted = true
                runtime.generate(history, maxTokens, projectId).collect { delta ->
                    if (delta.isNotEmpty()) {
                        answer.append(delta)
                        emit(delta)
                    }
                }
                if (answer.isNotEmpty()) conversations.append(sessionId, "assistant", answer.toString())
                mutableStatus.value = GenerationStatus(GenerationPhase.COMPLETED, "Ответ сохранён")
            } catch (cancelled: CancellationException) {
                if (nativeGenerationStarted) runtime.cancel()
                mutableStatus.value = GenerationStatus(GenerationPhase.CANCELLED, "Генерация остановлена")
                throw cancelled
            } catch (error: Throwable) {
                // Invalidate the native transcript after a partial/failed response.
                // The runtime can then rebuild its context before the next request.
                if (nativeGenerationStarted) runtime.cancel()
                if (!runtime.isLoaded) loadedPath = null
                mutableStatus.value = GenerationStatus(GenerationPhase.FAILED, error.message ?: "Ошибка генерации")
                throw error
            } finally {
                activeJob = null
            }
        }
    }.catch { error ->
        if (error !is CancellationException) mutableStatus.value =
            GenerationStatus(GenerationPhase.FAILED, error.message ?: "Ошибка генерации")
        throw error
    }

    fun cancel() {
        runtime.cancel()
        activeJob?.cancel()
        mutableStatus.value = GenerationStatus(GenerationPhase.CANCELLED, "Запрошена остановка")
    }

    suspend fun unload() {
        // Cancellation must happen before waiting for the mutex; otherwise unload
        // would wait forever for a long generation that it was supposed to stop.
        cancel()
        mutex.withLock {
            try {
                runtime.unload()
            } finally {
                loadedPath = null
                mutableStatus.value = GenerationStatus(GenerationPhase.IDLE, "Модель выгружена")
            }
        }
    }
}
