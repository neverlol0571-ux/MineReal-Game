package studio.minereal.game.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class ModelDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
}

/**
 * Downloads one catalog artifact into app-private storage.
 * It requires exact manifest size + SHA-256, accepts HTTPS redirects only, validates GGUF,
 * and publishes the file only after the complete artifact has passed verification.
 */
class ModelArtifactDownloader(
    private val modelDirectory: File,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000
) {
    suspend fun download(
        entry: ModelLibraryEntry,
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        require(entry.validate() == null) { entry.validate() ?: "Некорректная запись каталога" }
        require(entry.format.equals("GGUF", ignoreCase = true)) { "Пока поддерживается только формат GGUF" }
        val expectedBytes = requireNotNull(expectedBytes) { "Неизвестен точный размер модели" }
        require(expectedBytes > 0L) { "Неизвестен точный размер модели" }

        if (!modelDirectory.exists()) require(modelDirectory.mkdirs() || modelDirectory.isDirectory) {
            "Не удалось создать приватную папку моделей"
        }
        val root = modelDirectory.canonicalFile
        val target = File(root, "${entry.id}.gguf")
        require(target.canonicalFile.parentFile == root) { "Некорректный путь установки модели" }
        require(!target.exists()) { "Модель с таким ID уже установлена" }
        require(root.usableSpace >= expectedBytes) { "Недостаточно свободного места для модели" }

        val staging = File(root, ".${entry.id}.${System.nanoTime()}.part")
        var connection: HttpURLConnection? = null
        try {
            var currentUrl = URL(entry.downloadUrl)
            var redirects = 0
            while (true) {
                require(currentUrl.protocol.equals("https", true)) { "Загрузка разрешена только по HTTPS" }
                connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("User-Agent", "MineReal-Game/0.4")
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error("Сервер вернул перенаправление без адреса")
                    require(redirects++ < 5) { "Слишком много перенаправлений" }
                    val redirected = URL(currentUrl, location)
                    require(redirected.protocol.equals("https", true)) { "Запрещено перенаправление с HTTPS на другой протокол" }
                    connection.disconnect()
                    connection = null
                    currentUrl = redirected
                    continue
                }
                require(code == HttpURLConnection.HTTP_OK) { "Сервер вернул HTTP $code" }
                break
            }

            val response = connection!!
            val advertisedLength = response.contentLengthLong
            require(advertisedLength <= 0L || advertisedLength == expectedBytes) {
                "Размер ответа сервера не совпадает с каталогом"
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            response.inputStream.use { input ->
                FileOutputStream(staging).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        var count = input.read(buffer)
                        if (count < 0) break
                        // Defensive fallback for unusual streams that return zero for a non-empty buffer.
                        if (count == 0) {
                            val singleByte = input.read()
                            if (singleByte < 0) break
                            buffer[0] = singleByte.toByte()
                            count = 1
                        }
                        require(count.toLong() <= expectedBytes - downloaded) {
                            "Загрузка остановлена: файл больше заявленного размера"
                        }
                        require(count.toLong() <= root.usableSpace) {
                            "Недостаточно свободного места во время загрузки"
                        }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        onProgress(ModelDownloadProgress(downloaded, expectedBytes))
                    }
                    output.fd.sync()
                }
            }
            require(downloaded == expectedBytes) {
                "Загрузка неполная: получено $downloaded из ${expectedBytes} байт"
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            require(actualHash.equals(entry.sha256, ignoreCase = true)) {
                "SHA-256 не совпадает с доверенными метаданными каталога"
            }
            val inspection = GgufModelInspector.inspectHeader(staging)
            require(inspection.valid) { inspection.reason }

            try {
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(staging.toPath(), target.toPath())
            }
            onProgress(ModelDownloadProgress(downloaded, expectedBytes))
            target
        } finally {
            connection?.disconnect()
            staging.delete()
        }
    }
}
