package studio.minereal.game.core

import android.content.ContextWrapper
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ModelCatalogTest {
    @Test fun listsAndSelectsModelsWithHeaderOnlyValidation() {
        val root = Files.createTempDirectory("model-catalog").toFile()
        val catalog = ModelCatalog(TestContext(root))
        val modelFile = File(root, "minereal_workspace/models/model.gguf").apply {
            parentFile?.mkdirs()
            writeBytes(ggufHeader() + ByteArray(1024))
        }

        val listed = catalog.models().single()
        assertEquals(modelFile.absolutePath, listed.path)
        assertTrue(listed.validation.valid)
        assertEquals("", listed.sha256)
        assertTrue(catalog.contains(modelFile.absolutePath))
    }

    @Test fun rejectsInvalidGgufDuringListingAndSelection() {
        val root = Files.createTempDirectory("model-catalog-invalid").toFile()
        val catalog = ModelCatalog(TestContext(root))
        val invalid = File(root, "minereal_workspace/models/bad.gguf").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(64))
        }

        val listed = catalog.models().single()
        assertFalse(listed.validation.valid)
        assertFalse(catalog.contains(invalid.absolutePath))
    }

    @Test fun refusesFilesOutsidePrivateCatalog() {
        val root = Files.createTempDirectory("model-catalog-boundary").toFile()
        val catalog = ModelCatalog(TestContext(root))
        val outside = File(root, "outside.gguf").apply { writeBytes(ggufHeader() + ByteArray(8)) }

        assertFalse(catalog.contains(outside.absolutePath))
        assertFalse(catalog.delete(outside.absolutePath))
        assertTrue(outside.exists())
    }

    @Test fun deletesCatalogModelAndDoesNotReturnItAgain() {
        val root = Files.createTempDirectory("model-catalog-delete").toFile()
        val catalog = ModelCatalog(TestContext(root))
        val model = File(root, "minereal_workspace/models/remove.gguf").apply {
            parentFile?.mkdirs()
            writeBytes(ggufHeader() + ByteArray(8))
        }

        assertTrue(catalog.delete(model.absolutePath))
        assertFalse(model.exists())
        assertTrue(catalog.models().isEmpty())
    }

    @Test fun boundedCopyAcceptsStreamWithinBothLimits() {
        val payload = ByteArray(32) { it.toByte() }
        val output = java.io.ByteArrayOutputStream()
        val copied = copyModelStreamBounded(
            java.io.ByteArrayInputStream(payload), output,
            maxBytes = 32L, availableBytes = 64L, bufferSize = 8
        )

        assertEquals(32L, copied)
        assertArrayEquals(payload, output.toByteArray())
    }

    @Test fun boundedCopyStopsBeforeExceedingCatalogQuota() {
        val output = java.io.ByteArrayOutputStream()
        try {
            copyModelStreamBounded(
                java.io.ByteArrayInputStream(ByteArray(40)),
                output,
                maxBytes = 24L,
                availableBytes = 100L,
                bufferSize = 8
            )
            fail("Expected catalog quota rejection")
        } catch (_: IllegalArgumentException) {
            assertTrue(output.size() <= 24)
        }
    }

    @Test fun boundedCopyStopsBeforeExceedingAvailableDiskSpace() {
        val output = java.io.ByteArrayOutputStream()
        try {
            copyModelStreamBounded(
                java.io.ByteArrayInputStream(ByteArray(40)),
                output,
                maxBytes = 100L,
                availableBytes = 16L,
                bufferSize = 8
            )
            fail("Expected free-space rejection")
        } catch (_: IllegalArgumentException) {
            assertTrue(output.size() <= 16)
        }
    }

    private fun ggufHeader(): ByteArray = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        .put(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
        .putInt(3).putLong(2).putLong(1).array()

    private class TestContext(root: File) : ContextWrapper(null) {
        private val filesRoot = root
        override fun getFilesDir(): File = filesRoot
    }
}
