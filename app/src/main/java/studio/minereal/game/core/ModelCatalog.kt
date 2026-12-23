package studio.minereal.game.core

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Copies a model stream without allowing the selected file to exceed either the configured
 * catalog budget or the free-space snapshot. The caller owns and closes both streams.
 */
internal fun copyModelStreamBounded(
    input: java.io.InputStream,
    output: java.io.OutputStream,
    maxBytes: Long,
    availableBytes: Long,
    bufferSize: Int = 1024 * 1024
): Long {
    require(maxBytes >= 0L && availableBytes >= 0L) { "Некорректный лимит копирования" }
    require(bufferSize > 0) { "Некорректный размер буфера" }
    val limit = minOf(maxBytes, availableBytes)
    val buffer = ByteArray(bufferSize)
    var copied = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(count.toLong() <= limit - copied) {
            if (maxBytes <= availableBytes) "Файл превышает лимит хранилища моделей"
            else "Недостаточно свободного места во внутреннем хранилище"
        }
        output.write(buffer, 0, count)
        copied += count
    }
    return copied
}

data class LocalModelFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    /** Empty in the listing: full-file hashes are computed during import, not on every refresh. */
    val sha256: String,
    val validation: GgufInspection
)

/** Private model-file catalog. Import and integrity metadata only; no inference is implied. */
class ModelCatalog(private val context: Context) {
    private val dir = File(context.filesDir, "minereal_workspace/models").apply { mkdirs() }
    @Volatile var storageBudgetGb: Int = 16
        set(value) { field = value.coerceIn(4, 128) }

    @Synchronized fun usedBytes(): Long = dir.listFiles()?.filter { it.isFile && it.extension.equals("gguf", true) }?.sumOf { it.length() } ?: 0L

    /** Lists models using a fixed-size header read; never hashes large model payloads here. */
    @Synchronized fun models(): List<LocalModelFile> = dir.listFiles()
        ?.filter { it.isFile && it.extension.equals("gguf", true) }
        ?.map { file ->
            val validation = GgufModelInspector.inspectHeader(file)
            LocalModelFile(file.name, file.absolutePath, file.length(), "", validation)
        }?.sortedBy { it.name } ?: emptyList()

    /** Fast structural check only. Full SHA-256 is calculated once while importing the file. */
    @Synchronized fun contains(path: String): Boolean {
        val file = File(path)
        return runCatching {
            isCatalogFile(file) && GgufModelInspector.inspectHeader(file).valid
        }.getOrDefault(false)
    }

    @Synchronized fun delete(path: String): Boolean {
        val file = File(path)
        if (!runCatching { isCatalogFile(file) }.getOrDefault(false)) return false
        return file.delete()
    }

    @Synchronized fun importModel(uri: Uri): String = runCatching {
        val display = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "model.gguf"
        require(display.endsWith(".gguf", true)) { "Поддерживается импорт файлов GGUF" }
        val id = UUID.randomUUID().toString()
        val target = File(dir, "$id.gguf")
        val staging = File(dir, ".$id.part")
        try {
            val quotaBytes = storageBudgetGb.toLong() * 1024L * 1024L * 1024L
            val alreadyUsed = usedBytes()
            require(alreadyUsed < quotaBytes) {
                "Лимит хранилища моделей ${storageBudgetGb} ГБ уже достигнут."
            }
            val remainingBudget = quotaBytes - alreadyUsed
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(staging).use { output ->
                    copyModelStreamBounded(
                        input = input,
                        output = output,
                        maxBytes = remainingBudget,
                        availableBytes = dir.usableSpace
                    )
                    output.fd.sync()
                }
            } ?: error("Не удалось прочитать файл")
            require(staging.length() > 0L) { "Выбран пустой файл модели" }
            // Import is the one automatic point where we scan the complete file and calculate its digest.
            val inspection = GgufModelInspector.inspect(staging)
            require(inspection.valid) { inspection.reason }
            try {
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(staging.toPath(), target.toPath())
            }
            "Модель импортирована и проверена: ${display.take(80)} · ${target.length() / (1024 * 1024)} МБ · SHA-256 ${inspection.sha256.take(16)}…"
        } catch (error: Throwable) {
            staging.delete()
            target.delete()
            throw error
        }
    }.getOrElse { "Ошибка импорта модели: ${it.message}" }

    private fun isCatalogFile(file: File): Boolean = file.canonicalFile.parentFile == dir.canonicalFile &&
        file.isFile && file.extension.equals("gguf", true)
}
