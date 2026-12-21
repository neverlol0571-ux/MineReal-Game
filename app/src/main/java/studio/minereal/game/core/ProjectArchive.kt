package studio.minereal.game.core

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** ZIP project transfer with path traversal protection and bounded extraction. */
object ProjectArchive {
    fun export(context: Context, projectId: String, destination: Uri): String = runCatching {
        val root = File(context.filesDir, "minereal_workspace/projects").canonicalFile
        val project = File(root, projectId).canonicalFile
        require(project.parentFile == root && project.isDirectory) { "Проект не найден" }
        context.contentResolver.openOutputStream(destination)?.use { raw ->
            ZipOutputStream(BufferedOutputStream(raw)).use { zip ->
                project.walkTopDown().filter { it.isFile }.forEach { file ->
                    val relative = file.relativeTo(project).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry(relative))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } ?: error("Не удалось открыть файл назначения")
        "Архив проекта экспортирован"
    }.getOrElse { "Ошибка экспорта: ${it.message}" }

    fun import(context: Context, source: Uri): String = runCatching {
        val root = File(context.filesDir, "minereal_workspace/projects").canonicalFile.apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val target = File(root, id).canonicalFile
        require(target.parentFile == root)
        target.mkdirs()
        var total = 0L
        context.contentResolver.openInputStream(source)?.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val out = File(target, entry.name).canonicalFile
                    require(out.path.startsWith(target.path + File.separator) || out == target) { "Архив содержит небезопасный путь" }
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= 512L * 1024 * 1024) { "Архив превышает лимит 512 МБ" }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Не удалось открыть архив")
        val metadata = File(target, "project.json")
        val name = if (metadata.isFile) runCatching { JSONObject(metadata.readText()).optString("name", "Импортированный проект") }.getOrDefault("Импортированный проект") else "Импортированный проект"
        val indexFile = File(context.filesDir, "minereal_workspace/workspace.json")
        val index = if (indexFile.isFile) runCatching { JSONObject(indexFile.readText()) }.getOrDefault(JSONObject()) else JSONObject()
        val array = index.optJSONArray("projects") ?: org.json.JSONArray()
        val created = System.currentTimeMillis()
        array.put(JSONObject().put("id", id).put("name", name.take(64)).put("createdAt", created).put("path", target.absolutePath))
        index.put("projects", array)
        if (!index.has("tasks")) index.put("tasks", org.json.JSONArray())
        val temp = File(indexFile.parentFile, "workspace.json.tmp")
        temp.writeText(index.toString(2))
        if (!temp.renameTo(indexFile)) { indexFile.writeText(temp.readText()); temp.delete() }
        "Проект импортирован: ${name.take(64)}"
    }.getOrElse { "Ошибка импорта: ${it.message}" }
}
