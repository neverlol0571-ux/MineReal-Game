package studio.minereal.game.core

import android.content.ContextWrapper
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationCoordinatorTest {
    private class BlockingRuntime : ModelRuntime {
        @Volatile private var loaded = false
        val firstStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val active = AtomicInteger()
        val maximumActive = AtomicInteger()
        val observedProjectIds = java.util.Collections.synchronizedList(mutableListOf<String?>())

        override val isLoaded: Boolean get() = loaded
        override suspend fun load(modelPath: String): Result<Unit> {
            loaded = true
            return Result.success(Unit)
        }
        override fun generate(messages: List<ChatMessage>, maxTokens: Int, projectId: String?): Flow<String> = flow {
            observedProjectIds.add(projectId)
            val count = active.incrementAndGet()
            maximumActive.updateAndGet { maxOf(it, count) }
            try {
                if (messages.last().text == "first") firstStarted.complete(Unit)
                release.await()
                emit("ok")
            } finally {
                active.decrementAndGet()
            }
        }
        override fun cancel() { release.complete(Unit) }
        override suspend fun unload() { loaded = false }
    }

    @Test fun concurrentCollectorsNeverEnterTheNativeRuntimeTogether() = runBlocking {
        val root = Files.createTempDirectory("generation-coordinator").toFile()
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }
        val catalog = ModelCatalog(context)
        val model = File(root, "minereal_workspace/models/test.gguf").apply {
            parentFile?.mkdirs()
            // ModelCatalog now rejects files without a recognizable GGUF header.
            // A minimal header is sufficient here because this test uses a fake runtime.
            writeBytes(
                ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                    .put(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
                    .putInt(3)
                    .putLong(1L)
                    .putLong(1L)
                    .array() + ByteArray(16)
            )
        }
        val conversations = ConversationStore(context)
        val firstSession = conversations.createSession("first")
        val secondSession = conversations.createSession("second")
        val runtime = BlockingRuntime()
        val coordinator = GenerationCoordinator(catalog, conversations, runtime)

        assertTrue(coordinator.loadSelected(model.absolutePath).isSuccess)
        val invalidLimit = runCatching {
            coordinator.stream(firstSession.id, "too many tokens", 1025).collect { }
        }
        assertTrue(invalidLimit.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, runtime.active.get())

        val first = async(Dispatchers.Default) {
            coordinator.stream(firstSession.id, "first", 16, "project-one").collect { }
        }
        withTimeout(2_000) { runtime.firstStarted.await() }
        val second = async(Dispatchers.Default) {
            coordinator.stream(secondSession.id, "second", 16, "project-two").collect { }
        }

        // Give the second collector time to reach the coordinator while the first
        // still owns the model context.
        kotlinx.coroutines.delay(100)
        assertEquals(1, runtime.active.get())
        runtime.release.complete(Unit)
        withTimeout(2_000) { first.await(); second.await() }
        assertEquals(1, runtime.maximumActive.get())
        assertTrue(runtime.observedProjectIds.contains("project-one"))
        assertTrue(runtime.observedProjectIds.contains("project-two"))
    }
}
