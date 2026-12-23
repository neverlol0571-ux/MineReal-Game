package studio.minereal.game.core

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Safe layout evolution through a tiny allow-listed design vocabulary.
 * The model chooses presets; it never emits Compose/Kotlin/XML or executable content.
 */
data class UiLayoutProfile(
    val name: String,
    val density: Density,
    val header: Header,
    val cardShape: CardShape
) {
    enum class Density { COMPACT, COMFORTABLE, SPACIOUS }
    enum class Header { HERO, COMPACT }
    enum class CardShape { ROUNDED, SOFT, SQUARE }

    companion object {
        val DEFAULT = UiLayoutProfile("Studio Balanced", Density.COMFORTABLE, Header.HERO, CardShape.ROUNDED)
    }

    val contentPaddingDp: Int get() = when (density) {
        Density.COMPACT -> 12
        Density.COMFORTABLE -> 18
        Density.SPACIOUS -> 22
    }
    val sectionGapDp: Int get() = when (density) {
        Density.COMPACT -> 9
        Density.COMFORTABLE -> 14
        Density.SPACIOUS -> 18
    }
    val cardRadiusDp: Int get() = when (cardShape) {
        CardShape.ROUNDED -> 16
        CardShape.SOFT -> 22
        CardShape.SQUARE -> 8
    }
}

class UiLayoutEvolutionEngine(private val root: File) {
    constructor(context: Context) : this(File(context.filesDir, "minereal_workspace/ui_evolution"))
    private val currentFile = File(root, "layout-profile.json")
    private val historyFile = File(root, "layout-history.json")

    @Synchronized fun current(): UiLayoutProfile = read(currentFile) ?: UiLayoutProfile.DEFAULT
    @Synchronized fun history(): List<UiLayoutProfile> {
        if (!historyFile.isFile) return emptyList()
        return try {
            val array = org.json.JSONArray(historyFile.readText())
            (0 until array.length()).map { decode(array.getJSONObject(it)) }
        } catch (error: Exception) {
            throw IOException("История компоновки повреждена; исходный файл сохранён: ${historyFile.absolutePath}", error)
        }
    }

    fun modelPrompt(): String = """
        Ты UX-дизайнер Android-студии MineReal-Game. Выбери безопасный пресет компоновки,
        который улучшает читаемость и удобство на телефоне. Не создавай код и не меняй смысл экранов.
        Верни только JSON с точными строковыми полями: name, density, header, cardShape.
        density: COMPACT, COMFORTABLE или SPACIOUS.
        header: HERO или COMPACT.
        cardShape: ROUNDED, SOFT или SQUARE.
        Текущий профиль: ${encode(current())}
        Предложи отличающийся, но практичный вариант.
    """.trimIndent()

    @Synchronized fun applyModelProposal(raw: String): UiLayoutProfile {
        require(raw.length in 2..1000) { "Предложение компоновки пустое или слишком длинное" }
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        require(start >= 0 && end > start) { "Модель не вернула JSON компоновки" }
        val json = JSONObject(raw.substring(start, end + 1))
        val expected = setOf("name", "density", "header", "cardShape")
        require(json.keys().asSequence().toSet() == expected) { "Недопустимые поля профиля компоновки" }
        val profile = UiLayoutProfile(
            json.getString("name").trim().take(40).also { require(it.isNotBlank()) },
            UiLayoutProfile.Density.valueOf(json.getString("density")),
            UiLayoutProfile.Header.valueOf(json.getString("header")),
            UiLayoutProfile.CardShape.valueOf(json.getString("cardShape"))
        )
        require(profile != current()) { "Компоновка не отличается от текущей" }
        val previous = (listOf(current()) + history()).distinct().take(8)
        write(historyFile, org.json.JSONArray().apply { previous.forEach { put(encode(it)) } }.toString(2))
        write(currentFile, encode(profile).toString(2))
        return profile
    }

    @Synchronized fun restorePrevious(): UiLayoutProfile? {
        val previous = history().firstOrNull() ?: return null
        val current = current()
        write(historyFile, org.json.JSONArray().apply {
            (listOf(current) + history().drop(1)).take(8).forEach { put(encode(it)) }
        }.toString(2))
        write(currentFile, encode(previous).toString(2))
        return previous
    }

    private fun read(file: File): UiLayoutProfile? {
        if (!file.isFile) return null
        return try {
            decode(JSONObject(file.readText()))
        } catch (error: Exception) {
            throw IOException("Профиль компоновки повреждён; исходный файл сохранён: ${file.absolutePath}", error)
        }
    }
    private fun decode(json: JSONObject) = UiLayoutProfile(
        json.getString("name"),
        UiLayoutProfile.Density.valueOf(json.getString("density")),
        UiLayoutProfile.Header.valueOf(json.getString("header")),
        UiLayoutProfile.CardShape.valueOf(json.getString("cardShape"))
    )
    private fun encode(profile: UiLayoutProfile) = JSONObject()
        .put("name", profile.name).put("density", profile.density.name)
        .put("header", profile.header.name).put("cardShape", profile.cardShape.name)
    private fun write(file: File, value: String) {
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
}
