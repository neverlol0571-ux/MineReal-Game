package studio.minereal.game.core

data class ProjectInspection(val title: String, val details: List<String>, val warnings: List<String>) {
    fun render(): String = buildString {
        appendLine(title)
        details.forEach { appendLine("✓ $it") }
        warnings.forEach { appendLine("! $it") }
    }.trim()
}

/** Bounded, read-only project structure and build-configuration inspection. */
class WorkspaceProjectInspector(private val workspace: ProjectWorkspaceTools) {
    fun inspect(projectId: String): ProjectInspection {
        val files = mutableListOf<WorkspaceEntry>()
        val pending = ArrayDeque<String>()
        pending.add("")
        while (pending.isNotEmpty() && files.size < 300) {
            val directory = pending.removeFirst()
            val entries = runCatching { workspace.list(projectId, directory) }.getOrElse {
                return ProjectInspection("Проверка проекта не завершена", emptyList(), listOf(it.message ?: "Не удалось прочитать структуру"))
            }
            entries.forEach { entry ->
                if (entry.directory) {
                    if (pending.size < 64 && entry.path.split("/").size <= 8) pending.add(entry.path)
                } else files += entry
            }
        }
        val paths = files.map { it.path }.toSet()
        val details = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val gradle = paths.any { it == "build.gradle" || it == "build.gradle.kts" || it.endsWith("/build.gradle") || it.endsWith("/build.gradle.kts") }
        val manifest = paths.any { it.endsWith("src/main/AndroidManifest.xml") }
        val kotlinSources = files.count { it.path.endsWith(".kt", true) }
        val javaSources = files.count { it.path.endsWith(".java", true) }
        if (gradle) details += "Обнаружена конфигурация Gradle" else warnings += "Не найден build.gradle или build.gradle.kts"
        if ("settings.gradle.kts" in paths || "settings.gradle" in paths) details += "Найден файл настроек Gradle" else if (gradle) warnings += "Не найден settings.gradle(.kts)"
        if (manifest) details += "Найден AndroidManifest.xml" else if (gradle) warnings += "AndroidManifest.xml не найден; возможно, проект не Android"
        details += "Исходники: Kotlin $kotlinSources, Java $javaSources"
        if ("gradlew" !in paths && "gradlew.bat" !in paths) warnings += "Gradle Wrapper не найден; воспроизводимая сборка может потребовать установленный Gradle"
        val buildFiles = files.filter { it.path.endsWith("build.gradle.kts") || it.path.endsWith("build.gradle") }.take(12)
        var compileSdkFound = false
        var repositoriesFound = false
        buildFiles.forEach { entry ->
            val source = runCatching { workspace.read(projectId, entry.path) }.getOrNull() ?: return@forEach
            if (Regex("compileSdk\\s*(=\\s*)?\\d+").containsMatchIn(source)) compileSdkFound = true
            if ("repositories" in source || "google()" in source || "mavenCentral()" in source) repositoriesFound = true
        }
        if (compileSdkFound) details += "В Gradle-конфигурации найден compileSdk" else if (gradle) warnings += "Не удалось обнаружить compileSdk в доступных Gradle-файлах"
        if (repositoriesFound) details += "Найдены объявления репозиториев зависимостей" else if (gradle) warnings += "Не удалось обнаружить репозитории зависимостей"
        if (files.size >= 300) warnings += "Проверка ограничена первыми 300 файлами"
        warnings += "Это статическая проверка структуры. Код не запускался, Gradle-сборка не выполнялась."
        return ProjectInspection("Результат проверки проекта: ${files.size} файлов", details, warnings)
    }
}
