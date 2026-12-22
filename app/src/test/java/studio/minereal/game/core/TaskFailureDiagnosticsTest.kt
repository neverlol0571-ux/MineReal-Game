package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskFailureDiagnosticsTest {
    @Test fun classifiesMemoryPressure() {
        val result = TaskFailureClassifier.classify(IllegalStateException("Out of memory during allocation"))
        assertEquals(TaskFailureKind.MEMORY_OR_THERMAL, result.kind)
        assertTrue(result.retryAsEngineer)
    }

    @Test fun classifiesNativeModelFailure() {
        val result = TaskFailureClassifier.classify(IllegalStateException("llama inference failed"))
        assertEquals(TaskFailureKind.MODEL_RUNTIME, result.kind)
    }

    @Test fun classifiesMalformedAgentFileOutputBeforeGenericFileIo() {
        val result = TaskFailureClassifier.classify(IllegalStateException("Invalid FILE block marker"))
        assertEquals(TaskFailureKind.OUTPUT_PROTOCOL, result.kind)
    }

    @Test fun boundsDiagnosticMessage() {
        val result = TaskFailureClassifier.classify(IllegalStateException("x".repeat(5000)))
        assertEquals(3000, result.message.length)
    }
}
