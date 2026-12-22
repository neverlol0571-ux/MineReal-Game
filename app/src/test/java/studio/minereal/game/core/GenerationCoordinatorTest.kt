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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private class RecoverableRuntime : ModelRuntime {
        @Volatile private var loaded = false
        var failNextLoad = false
        var failNextGeneration = false
        var cancelCalls = 0

        override val isLoaded: Boolean get() = loaded

        override suspend fun load(modelPath: String): Result<Unit> {
            // Simulate a native runtime that partially initializes before failing.
            loaded = true
            if (failNextLoad) {
                failNextLoad = false
                return Result.failure(IllegalStateException("simulated load failure"))
            }
            return Result.success(Unit)
        }

        override fun generate(
            messages: List<ChatMessage>,
            maxTokens: Int,
            projectId: String?
        ): Flow<String> = flow {
            if (failNextGeneration) {
                failNextGeneration = false
                throw IllegalStateException("simulated generation failure")
            }
            emit("recovered")
        }

        override fun cancel() {
            cancelCalls += 1
        }

        override suspend fun unload() {
            loaded = false
        }
    }

    private data class Fixture(
        val model: File,
        val sessionId: String,
        val coordinator: GenerationCoordinator
    )

    private fun fixture(runtime: ModelRuntime): Fixture {
        val root = Files.createTempDirectory("generation-coordinator").toFile()
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = root
        }
        val catalog = ModelCatalog(context)
        val model = File(root, "minereal_workspace/models/test.gguf").apply {
            parentFile?.mkdirs()
            // ModelCatalog validates the GGUF header; a fake runtime needs no tensors.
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
        val session = conversations.createSession("test")
        return Fixture(model, session.id, GenerationCoordinator(catalog, conversations, runtime))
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

        kotlinx.coroutines.delay(100)
        assertEquals(1, runtime.active.get())
        runtime.release.complete(Unit)
        withTimeout(2_000) { first.await(); second.await() }
        assertEquals(1, runtime.maximumActive.get())
        assertTrue(runtime.observedProjectIds.contains("project-one"))
        assertTrue(runtime.observedProjectIds.contains("project-two"))
    }

    @Test fun cancellationReleasesRuntimeAndNextGenerationCanRun() = runBlocking {
        val runtime = BlockingRuntime()
        val fixture = fixture(runtime)
        assertTrue(fixture.coordinator.loadSelected(fixture.model.absolutePath).isSuccess)

        val active = async(Dispatchers.Default) {
            fixture.coordinator.stream(fixture.sessionId, "cancel me").collect { }
        }
        withTimeout(2_000) { runtime.firstStarted.await() }
        fixture.coordinator.cancel()
        withTimeout(2_000) { active.join() }
        assertEquals(0, runtime.active.get())
        assertEquals(GenerationPhase.CANCELLED, fixture.coordinator.status.value.phase)

        val answer = StringBuilder()
        fixture.coordinator.stream(fixture.sessionId, "run again").collect { answer.append(it) }
        assertEquals("ok", answer.toString())
        assertEquals(GenerationPhase.COMPLETED, fixture.coordinator.status.value.phase)
        assertEquals(1, runtime.maximumActive.get())
    }

    @Test fun failedPartialLoadIsCleanedAndCanBeRetried() = runBlocking {
        val runtime = RecoverableRuntime().apply { failNextLoad = true }
        val fixture = fixture(runtime)

        val failed = fixture.coordinator.loadSelected(fixture.model.absolutePath)
        assertTrue(failed.isFailure)
        assertFalse(runtime.isLoaded)
        assertFalse(fixture.coordinator.isLoaded(fixture.model.absolutePath))
        assertEquals(GenerationPhase.FAILED, fixture.coordinator.status.value.phase)

        val retried = fixture.coordinator.loadSelected(fixture.model.absolutePath)
        assertTrue(retried.isSuccess)
        assertTrue(fixture.coordinator.isLoaded(fixture.model.absolutePath))
    }

    @Test fun generationFailureInvalidatesNativeStateAndNextRequestSucceeds() = runBlocking {
        val runtime = RecoverableRuntime().apply { failNextGeneration = true }
        val fixture = fixture(runtime)
        assertTrue(fixture.coordinator.loadSelected(fixture.model.absolutePath).isSuccess)

        val failed = runCatching {
            fixture.coordinator.stream(fixture.sessionId, "first attempt").collect { }
        }
        assertTrue(failed.exceptionOrNull() is IllegalStateException)
        assertEquals(1, runtime.cancelCalls)
        assertEquals(GenerationPhase.FAILED, fixture.coordinator.status.value.phase)

        val answer = StringBuilder()
        fixture.coordinator.stream(fixture.sessionId, "retry").collect { answer.append(it) }
        assertEquals("recovered", answer.toString())
        assertEquals(GenerationPhase.COMPLETED, fixture.coordinator.status.value.phase)
        assertTrue(runtime.isLoaded)
    }
}
