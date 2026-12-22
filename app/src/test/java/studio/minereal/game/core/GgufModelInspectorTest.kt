package studio.minereal.game.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class GgufModelInspectorTest {
    @Test fun recognizesSupportedHeaderAndComputesSha256() {
        val file = tempGguf(version = 3, tensors = 128, metadata = 12)
        val result = GgufModelInspector.inspect(file)
        assertTrue(result.reason, result.valid)
        assertEquals(file.length(), result.sizeBytes)
        assertEquals(64, result.sha256.length)
        assertTrue(result.reason.contains("v3"))
    }

    @Test fun rejectsWrongMagicEvenWhenExtensionCouldBeGguf() {
        val file = File.createTempFile("not-gguf", ".gguf")
        file.writeBytes(ByteArray(32))
        val result = GgufModelInspector.inspect(file)
        assertFalse(result.valid)
        assertTrue(result.reason.contains("сигнатура"))
    }

    @Test fun rejectsUnsupportedVersion() {
        val result = GgufModelInspector.inspect(tempGguf(version = 99, tensors = 1, metadata = 1))
        assertFalse(result.valid)
        assertTrue(result.reason.contains("версия"))
    }

    @Test fun rejectsTruncatedHeader() {
        val file = File.createTempFile("short-gguf", ".gguf")
        file.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
        val result = GgufModelInspector.inspect(file)
        assertFalse(result.valid)
        assertTrue(result.reason.contains("короткий"))
    }

    @Test fun rejectsHeaderWithoutTensorsOrMetadata() {
        val noTensors = GgufModelInspector.inspect(tempGguf(version = 3, tensors = 0, metadata = 1))
        val noMetadata = GgufModelInspector.inspect(tempGguf(version = 3, tensors = 1, metadata = 0))
        assertTrue(noTensors.reason.contains("тензоры"))
        assertTrue(noMetadata.reason.contains("метаданные"))
    }

    private fun tempGguf(version: Int, tensors: Long, metadata: Long): File {
        val file = File.createTempFile("model", ".gguf")
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
            .putInt(version).putLong(tensors).putLong(metadata).array()
        file.writeBytes(header + ByteArray(16))
        return file
    }
}
