package studio.minereal.game.core

data class BuildReadiness(
    val title: String,
    val target: String,
    val blockers: List<String>,
    val warnings: List<String>,
    val checks: List<String>
) {
    fun render(): String = buildString {
        appendLine(title)
        appendLine("Цель: $target")
        checks.forEach { appendLine("✓ $it") }
        blockers.forEach { appendLine("✕ $it") }
        warnings.forEach { appendLine("! $it") }
        appendLine("Команды сборки не запускались. Проектные скрипты могут выполнять произвольный код; запускать их можно только после отдельного явного подтверждения и в подходящей изоляции.")
    }.trim()
    internal fun analyzeEntries(
        files: List<WorkspaceEntry>,
        readText: (WorkspaceEntry) -> String?
    ): BuildReadiness {
        val paths = files.map { it.path }.toSet()
        val checks = mutableListOf<String>()
        val blockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val settings = paths.any { it == "settings.gradle" || it == "settings.gradle.kts" }
        val rootBuild = paths.any { it == "build.gradle" || it == "build.gradle.kts" }
        val wrapper = "gradlew" in paths || "gradlew.bat" in paths
        val androidManifest = files.any { it.path.endsWith("/src/main/AndroidManifest.xml") || it.path == "src/main/AndroidManifest.xml" }
        val gradleFiles = files.filter { it.path.endsWith(".gradle") || it.path.endsWith(".gradle.kts") }.take(30)
        val gradleText = gradleFiles.mapNotNull { entry -> readText(entry) }
        val androidPlugin = gradleText.any { it.contains("com.android.application") || it.contains("com.android.library") }
        val compileSdk = gradleText.any { Regex("compileSdk\\s*(=\\s*)?\\d+").containsMatchIn(it) }
        val javaOrKotlin = files.any { it.path.endsWith(".kt", true) || it.path.endsWith(".java", true) }
        val tests = files.any { it.path.contains("/src/test/") || it.path.contains("/src/androidTest/") }
        if (settings) checks += "Найдены настройки Gradle" else blockers += "Нет settings.gradle(.kts): структура многомодульной сборки не определена."
        if (rootBuild || gradleFiles.isNotEmpty()) checks += "Найдены Gradle build-файлы" else blockers += "Не найден build.gradle(.kts)."
        if (wrapper) checks += "Найден Gradle Wrapper" else warnings += "Gradle Wrapper отсутствует; версия Gradle на машине сборки может отличаться."
        if (androidPlugin) checks += "Обнаружен Android Gradle Plugin" else warnings += "Android Gradle Plugin не обнаружен; возможно, это не Android-проект."
        if (compileSdk) checks += "Обнаружена настройка compileSdk" else warnings += "Не удалось статически определить compileSdk."
        if (androidManifest) checks += "Найден AndroidManifest.xml" else warnings += "AndroidManifest.xml не найден; возможно, проект не Android-приложение."
        if (javaOrKotlin) checks += "Найдены исходники Kotlin/Java" else warnings += "Не найдены исходники Kotlin/Java."
        if (tests) checks += "Найдены каталоги тестов" else warnings += "Тестовые исходники не найдены."
        if (truncated) warnings += "Обход ограничен: просмотрено не более 500 файлов и 64 ожидающих каталогов."
        if (blockers.isEmpty() && androidPlugin && androidManifest) {
            checks += "Статические признаки Android-проекта достаточны для подготовки debug APK."
        } else {
            warnings += "Пока нельзя подтвердить готовность к сборке Android APK."
        }
        return BuildReadiness("Предварительная проверка сборки: ${files.size} файлов", "Android debug APK", blockers, warnings, checks)
    }

}

/**
 * Static build preflight only. It never invokes Gradle, shell commands or project scripts.
 * File reads are routed through the project's bounded workspace API.
 */
class BuildReadinessAnalyzer(private val workspace: ProjectWorkspaceTools) {
    fun inspect(projectId: String): BuildReadiness {
        val files = mutableListOf<WorkspaceEntry>()
        val pending = ArrayDeque<String>()
        pending.add("")
        var truncated = false
        var visitedDirectories = 0
        while (pending.isNotEmpty() && visitedDirectories < 64) {
            val dir = pending.removeFirst()
            visitedDirectories++
            val entries = runCatching { workspace.list(projectId, dir) }.getOrElse {
                return BuildReadiness("Предварительная проверка не завершена", "Android debug APK", listOf(it.message ?: "Не удалось прочитать проект"), emptyList(), emptyList())
            }
            for (entry in entries) {
                if (entry.directory) {
                    if (pending.size < 64 && entry.path.count { it == '/' } < 8) pending.add(entry.path)
                    else truncated = true
                } else {
                    if (files.size < 500) files += entry else truncated = true
                }
            }
        }
        if (pending.isNotEmpty()) truncated = true
        return analyzeEntries(files) { entry ->
            runCatching { workspace.read(projectId, entry.path) }.getOrNull()
        }
    }
}
