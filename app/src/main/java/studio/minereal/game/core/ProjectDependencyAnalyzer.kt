package studio.minereal.game.core

data class ProjectDependencyEdge(val from: String, val to: String, val kind: String)

data class ProjectDependencyReport(
    val filesScanned: Int,
    val edges: List<ProjectDependencyEdge>,
    val unresolvedProjectImports: List<String>,
    val modules: List<String>,
    val truncated: Boolean
) {
    fun render(maxEdges: Int = 60): String = buildString {
        appendLine("Анализ зависимостей проекта")
        appendLine("Файлов проанализировано: $filesScanned")
        appendLine("Модулей Gradle: ${modules.size}")
        if (modules.isNotEmpty()) appendLine("Модули: ${modules.joinToString()}")
        appendLine("Связей между файлами: ${edges.size}")
        edges.take(maxEdges).forEach { appendLine("- ${it.from} -> ${it.to} (${it.kind})") }
        if (edges.size > maxEdges) appendLine("… ещё ${edges.size - maxEdges} связей не показано")
        if (unresolvedProjectImports.isNotEmpty()) {
            appendLine("Импорты, которые не удалось сопоставить с исходниками:")
            unresolvedProjectImports.take(30).forEach { appendLine("- $it") }
        }
        if (truncated) appendLine("Внимание: анализ ограничен лимитами обхода/контекста.")
        appendLine("Это статический анализ по тексту файлов; он не доказывает корректность компиляции.")
    }.trim()
}


/** Pure analysis entry point used by JVM tests and bounded workspace scans. */
internal fun analyzeProjectDependencies(
    sources: Map<String, String>,
    truncated: Boolean = false
): ProjectDependencyReport {
    val packages = sources.mapNotNull { (path, text) ->
        val packageName = Regex("(?m)^\\\\s*package\\\\s+([A-Za-z_][A-Za-z0-9_.]*)").find(text)?.groupValues?.get(1)
        val declaration = Regex("(?m)^\\\\s*(?:(?:public|internal|private|protected|open|abstract|data|sealed|enum|annotation|object|companion)\\\\s+)*(?:class|interface|object|enum\\\\s+class|annotation\\\\s+class)\\\\s+([A-Za-z_][A-Za-z0-9_]*)").find(text)?.groupValues?.get(1)
        if (packageName != null && declaration != null) "$packageName.$declaration" to path else null
    }.toMap()
    val edges = linkedSetOf<ProjectDependencyEdge>()
    val unresolved = linkedSetOf<String>()
    sources.forEach { (path, text) ->
        Regex("(?m)^\\\\s*import\\\\s+([A-Za-z_][A-Za-z0-9_.]*)(?:\\\\s+as\\\\s+\\\\w+)?\\\\s*$").findAll(text).forEach { match ->
            val imported = match.groupValues[1].removeSuffix(".*")
            val target = packages[imported]
            if (target != null && target != path) edges += ProjectDependencyEdge(path, target, "Kotlin/Java import")
            else if (target == null && packages.keys.any { it.startsWith(imported.substringBeforeLast('.', "")) }) unresolved += "$path -> $imported"
        }
        if (path.endsWith(".gradle.kts") || path.endsWith(".gradle")) {
            Regex("project\\\\s*\\\\(\\\\s*[\"']:(?:[A-Za-z0-9_-]+:)*([A-Za-z0-9_-]+)[\"']\\\\s*\\\\)").findAll(text).forEach {
                edges += ProjectDependencyEdge(path, "Gradle module :${it.groupValues[1]}", "Gradle project dependency")
            }
        }
    }
    val modules = sources.filterKeys { it == "settings.gradle" || it == "settings.gradle.kts" }
        .values.flatMap { Regex("include\\\\s*\\\\(\\\\s*[\"'](:[A-Za-z0-9_:-]+)[\"']\\\\s*\\\\)").findAll(it).map { m -> m.groupValues[1] }.toList() }
        .distinct().sorted()
    return ProjectDependencyReport(sources.size, edges.toList().sortedWith(compareBy({ it.from }, { it.to })),
        unresolved.toList().sorted(), modules, truncated)
}

/** Bounded, read-only dependency discovery. It never evaluates build scripts or source code. */
class ProjectDependencyAnalyzer(private val workspace: ProjectWorkspaceTools) {
    fun inspect(projectId: String): ProjectDependencyReport {
        val entries = mutableListOf<WorkspaceEntry>()
        val pending = ArrayDeque<String>()
        pending.add("")
        var truncated = false
        var visitedDirectories = 0
        while (pending.isNotEmpty() && visitedDirectories < 64 && entries.size < 500) {
            val directory = pending.removeFirst()
            visitedDirectories++
            val children = runCatching { workspace.list(projectId, directory) }.getOrElse { emptyList() }
            for (entry in children) {
                if (entry.directory) {
                    if (pending.size < 64 && entry.path.count { it == '/' } < 10) pending.add(entry.path)
                    else truncated = true
                } else {
                    entries += entry
                    if (entries.size >= 500) { truncated = true; break }
                }
            }
        }
        if (pending.isNotEmpty()) truncated = true
        val supported = entries.filter { entry ->
            val path = entry.path.lowercase()
            entry.sizeBytes in 1..(128 * 1024) &&
                (path.endsWith(".kt") || path.endsWith(".java") ||
                 path.endsWith(".gradle") || path.endsWith(".gradle.kts"))
        }
        val content = linkedMapOf<String, String>()
        var budget = 512 * 1024
        supported.forEach { entry ->
            if (budget > 0) {
                val text = runCatching { workspace.read(projectId, entry.path) }.getOrNull()
                if (text != null) {
                    val bounded = text.take(minOf(16 * 1024, budget))
                    content[entry.path] = bounded
                    budget -= bounded.length
                    if (bounded.length < text.length) truncated = true
                }
            }
        }
        return analyzeProjectDependencies(content, truncated)

    }

    companion object {
        private val PACKAGE = Regex("(?m)^\\s*package\\s+([A-Za-z_][A-Za-z0-9_.]*)")
        private val DECLARATION = Regex("(?m)^\\s*(?:public\\s+|internal\\s+|private\\s+|protected\\s+|open\\s+|abstract\\s+|data\\s+|sealed\\s+|enum\\s+|annotation\\s+|object\\s+|companion\\s+)*(?:class|interface|object|enum\\s+class|annotation\\s+class)\\s+([A-Za-z_][A-Za-z0-9_]*)")
        private val IMPORT = Regex("(?m)^\\s*import\\s+([A-Za-z_][A-Za-z0-9_.]*)(?:\\s+as\\s+\\w+)?\\s*$")
        private val PROJECT_DEPENDENCY = Regex("project\\s*\\(\\s*[\"']:(?:[A-Za-z0-9_-]+:)*([A-Za-z0-9_-]+)[\"']\\s*\\)")
        private val INCLUDE = Regex("include\\s*\\(\\s*[\"'](:[A-Za-z0-9_:-]+)[\"']\\s*\\)")
    }
}
