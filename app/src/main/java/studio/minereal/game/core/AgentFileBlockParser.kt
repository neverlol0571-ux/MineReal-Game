package studio.minereal.game.core

/** Parses explicit model file blocks without touching the filesystem. */
class AgentFileBlockParser {
    data class FileBlock(val path: String, val content: String)
    data class ParseResult(val files: List<FileBlock>, val rejected: List<String>)

    fun parse(text: String, maxFiles: Int = 6): ParseResult {
        require(maxFiles in 1..12)
        val marker = Regex("(?s)<<<FILE:\\s*([^>\\r\\n]+)>>>\\s*\\n(.*?)\\n<<<END_FILE>>>")
        val matches = marker.findAll(text).toList()
        val files = mutableListOf<FileBlock>()
        val rejected = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        matches.forEach { match ->
            val path = match.groupValues[1].trim()
            val normalized = path.replace(92.toChar(), '/')
            val segments = normalized.split("/")
            val invalid = normalized.isBlank() || normalized.length > 512 ||
                normalized.startsWith("/") || normalized.contains(":") ||
                segments.any { it.isBlank() || it == "." || it == ".." }
            when {
                invalid -> rejected += "${path.ifBlank { "(пустой путь)" }} (недопустимый путь)"
                normalized in seen -> rejected += "$normalized (повторный путь)"
                files.size >= maxFiles -> rejected += "$normalized (превышен лимит файлов $maxFiles)"
                else -> { seen += normalized; files += FileBlock(normalized, match.groupValues[2]) }
            }
        }
        val openCount = Regex("<<<FILE:").findAll(text).count()
        if (openCount > matches.size) rejected += "Обнаружен незакрытый или повреждённый файловый блок"
        return ParseResult(files, rejected)
    }
}