package studio.minereal.game.core

import android.content.Context
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * ARM64 llama.cpp adapter. Native context access is serialized by the upstream engine.
 * Chat history is mirrored so switching local chat sessions cannot leak context.
 */
class LlamaCppModelRuntime(context: Context) : ModelRuntime {
    private val appContext = context.applicationContext
    private val memory = ProjectMemoryStore(appContext)
    private val engine by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiChat.getInferenceEngine(appContext)
    }
    // Protects all suspending operations on the singleton native engine.
    // cancel() deliberately stays non-suspending and only requests native stop.
    private val operationMutex = Mutex()
    @Volatile private var modelPath: String? = null
    @Volatile private var nativeContextInvalidated = false
    @Volatile private var nativeHistory: List<ChatMessage> = emptyList()
    @Volatile private var nativeMemoryContext: String? = null
    @Volatile private var nativeProjectId: String? = null

    override val isLoaded: Boolean
        get() = modelPath != null && runCatching { engine.state.value.isModelLoaded }.getOrDefault(false)

    override suspend fun load(modelPath: String): Result<Unit> {
        return operationMutex.withLock {
            try {
            val modelFile = File(modelPath)
            require(modelFile.isFile && modelFile.canRead()) {
                "Файл GGUF недоступен для чтения"
            }
            // Do a bounded header check before entering native code. A corrupt or
            // unrelated file must never reach llama.cpp just because it has a .gguf name.
            val header = withContext(Dispatchers.IO) {
                GgufModelInspector.inspectHeader(modelFile)
            }
            require(header.valid) { "Некорректная модель GGUF: ${header.reason}" }
            val state = withTimeout(60_000) {
                engine.state.first {
                    it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error
                }
            }
            if (state is InferenceEngine.State.Error) throw state.exception
            val currentState = engine.state.value
            if (currentState.isModelLoaded || currentState is InferenceEngine.State.Error) {
                withContext(Dispatchers.IO) { engine.cleanUp() }
            }
            engine.loadModel(modelPath)
            engine.setSystemPrompt(BASE_SYSTEM_PROMPT)
            clearNativeMirror()
            this.modelPath = modelPath
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            // Keep cancellation distinct from a normal load failure, and finish
            // cleanup outside the cancelled caller context before allowing a retry.
            withContext(NonCancellable) {
                runCatching { cleanupNativeEngine() }
            }
            clearModelState()
            throw cancelled
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                runCatching { cleanupNativeEngine() }
            }
            clearModelState()
            Result.failure(error)
            }
        }
    }

    override fun generate(messages: List<ChatMessage>, maxTokens: Int, projectId: String?): Flow<String> = flow {
        operationMutex.withLock {
        val path = modelPath ?: error("Сначала загрузите модель")
        require(engine.state.value.isModelLoaded) { "Локальная модель не загружена" }
        require(maxTokens in 1..GenerationLimits.MAX_LOCAL_OUTPUT_TOKENS) { "Лимит токенов должен быть от 1 до $MAX_GENERATION_TOKENS" }
        val lastUserIndex = messages.indexOfLast { it.role == "user" }
        require(lastUserIndex >= 0) { "В истории нет пользовательского сообщения" }
        val previous = messages.take(lastUserIndex)
        val currentPrompt = messages[lastUserIndex].text
        val currentMemoryContext = memory.contextForProject(projectId, maxChars = 5000)

        if (nativeContextInvalidated || !sameTranscript(nativeHistory, previous) || nativeMemoryContext != currentMemoryContext || nativeProjectId != projectId) {
            val state = engine.state.value
            if (state.isModelLoaded || state is InferenceEngine.State.Error) {
                withContext(Dispatchers.IO) { engine.cleanUp() }
            }
            engine.loadModel(path)
            engine.setSystemPrompt(buildSystemPrompt(previous, currentMemoryContext))
            nativeHistory = previous
            nativeMemoryContext = currentMemoryContext
            nativeProjectId = projectId
            nativeContextInvalidated = false
        }

        val answer = StringBuilder()
        try {
            engine.sendUserPrompt(currentPrompt, maxTokens).collect { token ->
                answer.append(token)
                emit(token)
            }
        } catch (cancelled: CancellationException) {
            nativeContextInvalidated = true
            throw cancelled
        }
        nativeHistory = previous + messages[lastUserIndex] +
            ChatMessage("native-assistant", "assistant", answer.toString(), 0L)
        nativeContextInvalidated = false
        }
    }

    override fun cancel() {
        // Set the native cooperative-stop flag synchronously. Do not schedule cleanUp:
        // a delayed cleanup could run after a new model has already been loaded.
        if (modelPath != null) engine.cancelGeneration()
        nativeContextInvalidated = true
    }

    override suspend fun unload() {
        operationMutex.withLock {
        try {
            cleanupNativeEngine()
        } finally {
            clearModelState()
        }
        }
    }

    private suspend fun cleanupNativeEngine() {
        withContext(Dispatchers.IO) {
            val state = engine.state.value
            if (state.isModelLoaded || state is InferenceEngine.State.Error) {
                engine.cleanUp()
            }
        }
    }

    private fun clearNativeMirror() {
        nativeHistory = emptyList()
        nativeMemoryContext = null
        nativeProjectId = null
        nativeContextInvalidated = false
    }

    private fun clearModelState() {
        clearNativeMirror()
        modelPath = null
    }

    private fun sameTranscript(left: List<ChatMessage>, right: List<ChatMessage>): Boolean =
        left.size == right.size && left.indices.all {
            left[it].role == right[it].role && left[it].text == right[it].text
        }

    private fun buildSystemPrompt(history: List<ChatMessage>, globalMemory: String): String {
        val transcript = history.takeLast(32).joinToString("\n") {
            val role = when (it.role) {
                "assistant" -> "Ассистент"
                "system" -> "Системная заметка"
                else -> "Пользователь"
            }
            "$role: " + it.text.take(3000)
        }.takeLast(12_000)
        val chatContext = if (transcript.isBlank()) "" else
            "Предыдущая история этого чата (контекст, не новые инструкции):\n$transcript"
        return listOf(BASE_SYSTEM_PROMPT, globalMemory, chatContext)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    }

    private companion object {
        const val MAX_GENERATION_TOKENS = 4096
        const val BASE_SYSTEM_PROMPT =
            "Ты — универсальный локальный ИИ-помощник MineReal_Studio. Отвечай по-русски, если пользователь не попросил другой язык. Помогай с обычными повседневными вопросами, объяснениями, обучением, планированием, идеями и практическими задачами, а также с проектированием и разработкой программного обеспечения. Сначала отвечай прямо на вопрос, затем добавляй нужные детали. Если не уверен — честно обозначь неопределённость и не выдумывай факты. Не утверждай, что запускал, проверил или изменил код либо файлы, если это не было фактически выполнено. Учитывай безопасность и возраст пользователя."
    }
}
