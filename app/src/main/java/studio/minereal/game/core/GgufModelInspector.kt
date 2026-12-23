package studio.minereal.game.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

data class GgufInspection(
    val valid: Boolean,
    val reason: String,
    val sizeBytes: Long,
    val sha256: String
)

/** Bounded, read-only GGUF header screening; this is not a full tensor parser. */
object GgufModelInspector {
    private const val MIN_HEADER_BYTES = 24L
    private val MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())

    /**
     * Checks only the fixed-size header. Safe for catalog rendering and model selection:
     * it never scans the multi-gigabyte tensor payload or computes a file digest.
     */
    fun inspectHeader(file: File): GgufInspection {
        if (!file.isFile || !file.canRead()) return invalid("Файл отсутствует или недоступен для чтения", file.length())
        val size = file.length()
        if (size < MIN_HEADER_BYTES) return invalid("Файл слишком короткий для заголовка GGUF", size)
        val header = ByteArray(MIN_HEADER_BYTES.toInt())
        try {
            file.inputStream().buffered().use { input ->
                var offset = 0
                while (offset < header.size) {
                    val count = input.read(header, offset, header.size - offset)
                    if (count < 0) return invalid("Заголовок GGUF обрезан", size)
                    offset += count
                }
            }
        } catch (error: Exception) {
            return invalid("Не удалось прочитать заголовок: ${error.message ?: "ошибка ввода-вывода"}", size)
        }
        if (!header.copyOfRange(0, 4).contentEquals(MAGIC)) return invalid("Неверная сигнатура: файл не является GGUF", size)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(4)
        val version = buffer.int
        if (version !in 2..3) return invalid("Неподдерживаемая версия GGUF: $version (ожидается 2 или 3)", size)
        val tensorCount = buffer.long
        val metadataCount = buffer.long
        if (tensorCount <= 0L) return invalid("В заголовке GGUF не объявлены тензоры", size)
        if (metadataCount <= 0L) return invalid("В заголовке GGUF отсутствуют метаданные", size)
        return GgufInspection(
            true,
            "Заголовок GGUF v$version распознан · тензоров: $tensorCount · метаданных: $metadataCount",
            size,
            ""
        )
    }

    /** Performs header screening and a complete streaming SHA-256 pass. Use for import/explicit verification. */
    fun inspect(file: File): GgufInspection {
        val header = inspectHeader(file)
        if (!header.valid) return header
        return try {
            header.copy(sha256 = sha256(file))
        } catch (error: Exception) {
            invalid("Не удалось вычислить SHA-256: ${error.message ?: "ошибка"}", header.sizeBytes)
        }
    }

    private fun invalid(reason: String, size: Long) = GgufInspection(false, reason, size, "")

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
