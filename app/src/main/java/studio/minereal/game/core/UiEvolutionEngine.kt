package studio.minereal.game.core

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

data class UiTheme(
    val name: String,
    val background: String,
    val surface: String,
    val primary: String,
    val accent: String,
    val text: String,
    val muted: String,
    val gradientStart: String,
    val gradientEnd: String,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        val DEFAULT = UiTheme("Violet Neon", "#090811", "#171522", "#B69CFF", "#FF9A55",
            "#FFFFFF", "#C7BED5", "#342052", "#171522", 0L)
    }
}

/**
 * Local, declarative UI evolution. The model may propose design tokens only:
 * it cannot generate or execute Kotlin, XML, scripts, URLs, or arbitrary UI code.
 * Every proposal is validated before an atomic local save; history is bounded.
 */
class UiEvolutionEngine(private val root: File) {
    constructor(context: android.content.Context) :
        this(File(context.filesDir, "minereal_workspace/ui_evolution"))

    private val currentFile = File(root, "current-theme.json")
    private val historyFile = File(root, "history.json")
    private val settingsFile = File(root, "settings.json")

    init { root.mkdirs() }

    @Synchronized fun current(): UiTheme = readTheme(currentFile) ?: UiTheme.DEFAULT

    @Synchronized fun isAutomaticEnabled(): Boolean =
        readSettings().optBoolean("automatic", true)

    @Synchronized fun setAutomaticEnabled(enabled: Boolean) {
        val settings = readSettings()
        settings.put("automatic", enabled)
        writeAtomically(settingsFile, settings.toString())
    }

    /** Automatic redesign runs at most once per 12 hours and only after a normal model turn. */
    @Synchronized fun shouldRunAutomatic(now: Long = System.currentTimeMillis()): Boolean {
        if (!isAutomaticEnabled()) return false
        val last = readSettings().optLong("lastAttemptAt", 0L)
        return now - last >= 12L * 60L * 60L * 1000L
    }

    @Synchronized fun markAutomaticAttempt(now: Long = System.currentTimeMillis()) {
        val settings = readSettings()
        settings.put("automatic", settings.optBoolean("automatic", true))
        settings.put("lastAttemptAt", now)
        writeAtomically(settingsFile, settings.toString())
    }

    @Synchronized fun history(): List<UiTheme> {
        if (!historyFile.isFile) return emptyList()
        return try {
            val array = org.json.JSONArray(historyFile.readText())
            (0 until array.length()).map { index -> decode(array.getJSONObject(index)) }
                .sortedByDescending { it.createdAt }
        } catch (error: Exception) {
            throw IOException("История тем повреждена; исходный файл сохранён: ${historyFile.absolutePath}", error)
        }
    }

    fun modelPrompt(): String {
        val theme = current()
        return """
            Ты — дизайнер интерфейсов Android-приложения MineReal-Game.
            Предложи следующий визуально цельный вариант темы, улучшив читаемость,
            контраст, гармонию и выразительность. Не меняй смысл интерфейса и не жертвуй
            доступностью ради эффектов. Чередуй направления: glassmorphism, neon,
            cyberpunk, clean minimal, aurora и premium dark.
            Верни ТОЛЬКО JSON-объект со строковыми полями:
            name, background, surface, primary, accent, text, muted, gradientStart, gradientEnd.
            Все цвета — строго #RRGGBB. Никакого кода, Markdown, дополнительных ключей или текста.
            Текущая тема: ${encode(theme)}
            Сделай новый вариант отличающимся от текущего, но подходящим для долгой работы.
        """.trimIndent()
    }

    /** Rejects the entire proposal unless every token and contrast check passes. */
    @Synchronized fun applyModelProposal(raw: String): UiTheme {
        require(raw.length in 2..4000) { "Предложение темы пустое или превышает лимит" }
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        require(start >= 0 && end > start) { "Модель не вернула JSON темы" }
        val json = JSONObject(raw.substring(start, end + 1))
        val allowed = setOf("name", "background", "surface", "primary", "accent", "text", "muted", "gradientStart", "gradientEnd")
        val keys = json.keys().asSequence().toSet()
        require(keys == allowed) { "JSON темы содержит отсутствующие или лишние поля" }
        val proposal = UiTheme(
            name = json.getString("name").trim().take(40).also { require(it.isNotBlank()) },
            background = color(json, "background"), surface = color(json, "surface"),
            primary = color(json, "primary"), accent = color(json, "accent"),
            text = color(json, "text"), muted = color(json, "muted"),
            gradientStart = color(json, "gradientStart"), gradientEnd = color(json, "gradientEnd")
        )
        require(contrast(proposal.text, proposal.background) >= 4.5) { "Недостаточный контраст основного текста с фоном" }
        require(contrast(proposal.text, proposal.surface) >= 4.5) { "Недостаточный контраст текста с карточками" }
        require(contrast(proposal.muted, proposal.background) >= 3.0) { "Недостаточный контраст вторичного текста" }
        require(signature(proposal) != signature(current())) { "Новая тема совпадает с текущей" }
        val nextHistory = (listOf(current()) + history()).distinctBy { signature(it) }.take(12)
        writeAtomically(historyFile, org.json.JSONArray().apply { nextHistory.forEach { put(encode(it)) } }.toString(2))
        writeAtomically(currentFile, encode(proposal).toString(2))
        return proposal
    }

    @Synchronized fun restorePrevious(): UiTheme? {
        val previous = history().firstOrNull() ?: return null
        val current = current()
        val remaining = history().drop(1)
        writeAtomically(historyFile, org.json.JSONArray().apply {
            (listOf(current) + remaining).take(12).forEach { put(encode(it)) }
        }.toString(2))
        writeAtomically(currentFile, encode(previous).toString(2))
        return previous
    }

    private fun color(json: JSONObject, key: String): String =
        json.getString(key).uppercase().also {
            require(Regex("^#[0-9A-F]{6}$").matches(it)) { "Некорректный цвет: $key" }
        }

    private fun readTheme(file: File): UiTheme? {
        if (!file.isFile) return null
        return try {
            decode(JSONObject(file.readText()))
        } catch (error: Exception) {
            throw IOException("Файл темы повреждён; исходные данные сохранены: ${file.absolutePath}", error)
        }
    }

    private fun readSettings(): JSONObject {
        if (!settingsFile.isFile) return JSONObject()
        return try {
            JSONObject(settingsFile.readText())
        } catch (error: Exception) {
            throw IOException("Настройки автообновления темы повреждены; исходный файл сохранён: ${settingsFile.absolutePath}", error)
        }
    }

    private fun decode(json: JSONObject) = UiTheme(
        name = json.getString("name"), background = json.getString("background"),
        surface = json.getString("surface"), primary = json.getString("primary"),
        accent = json.getString("accent"), text = json.getString("text"),
        muted = json.getString("muted"), gradientStart = json.getString("gradientStart"),
        gradientEnd = json.getString("gradientEnd"), createdAt = json.optLong("createdAt")
    )

    private fun encode(theme: UiTheme) = JSONObject()
        .put("name", theme.name).put("background", theme.background).put("surface", theme.surface)
        .put("primary", theme.primary).put("accent", theme.accent).put("text", theme.text)
        .put("muted", theme.muted).put("gradientStart", theme.gradientStart)
        .put("gradientEnd", theme.gradientEnd).put("createdAt", theme.createdAt)

    private fun signature(theme: UiTheme) = listOf(theme.background, theme.surface, theme.primary,
        theme.accent, theme.text, theme.muted, theme.gradientStart, theme.gradientEnd).joinToString("|")

    private fun writeAtomically(file: File, value: String) {
        root.mkdirs()
        val temp = File(root, ".${file.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(value.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (unsupported: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun contrast(first: String, second: String): Double {
        fun luminance(hex: String): Double {
            val channels = (1..5 step 2).map { offset -> hex.substring(offset, offset + 2).toInt(16) / 255.0 }
                .map { value -> if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4) }
            return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
        }
        val a = luminance(first); val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }
}
