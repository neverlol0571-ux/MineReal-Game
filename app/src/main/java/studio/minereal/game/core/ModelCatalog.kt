package studio.minereal.game.core

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class LocalModelFile(val name: String, val path: String, val sizeBytes: Long, val sha256: String)

/** Private model-file catalog. Import and integrity metadata only; no inference is implied. */
class ModelCatalog(private val context: Context) {
    private val dir = File(context.filesDir, "minereal_workspace/models").apply { mkdirs() }

    @Synchronized fun models(): List<LocalModelFile> = dir.listFiles()
        ?.filter { it.isFile && it.extension.equals("gguf", true) }
        ?.mapNotNull { file ->
            runCatching { LocalModelFile(file.name, file.absolutePath, file.length(), sha256(file)) }.getOrNull()
        }?.sortedBy { it.name } ?: emptyList()

    @Synchronized fun contains(path: String): Boolean {
        val file = File(path)
        return runCatching {
            file.canonicalFile.parentFile == dir.canonicalFile && file.isFile &&
                file.extension.equals("gguf", true) && file.length() > 0
        }.getOrDefault(false)
    }

    @Synchronized fun delete(path: String): Boolean {
        if (!contains(path)) return false
        return File(path).delete()
    }

    fun importModel(uri: Uri): String = runCatching {
        val display = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "model.gguf"
        require(display.endsWith(".gguf", true)) { "Поддерживается импорт файлов GGUF" }
        val target = File(dir, "${UUID.randomUUID()}.gguf")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().buffered().use { output -> input.copyTo(output) }
            } ?: error("Не удалось прочитать файл")
            require(target.length() > 0) { "Файл пуст" }
            "Модель импортирована: ${display.take(80)} · ${target.length() / (1024 * 1024)} МБ · SHA-256 ${sha256(target).take(16)}…"
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }.getOrElse { "Ошибка импорта модели: ${it.message}" }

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
