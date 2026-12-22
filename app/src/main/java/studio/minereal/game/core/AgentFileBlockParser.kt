package studio.minereal.game.core

/** Parses explicit model file blocks without touching the filesystem. */
class AgentFileBlockParser {
    data class FileBlock(val path: String, val content: String)
    data class ParseResult(val files: List<FileBlock>, val rejected: List<String>)

    companion object {
        const val DEFAULT_MAX_BLOCK_CHARS = 256 * 1024
        const val DEFAULT_MAX_TOTAL_CHARS = 512 * 1024
    }

    fun parse(
        text: String,
        maxFiles: Int = 6,
        maxBlockChars: Int = DEFAULT_MAX_BLOCK_CHARS,
        maxTotalChars: Int = DEFAULT_MAX_TOTAL_CHARS
    ): ParseResult {
        require(maxFiles in 1..12)
        require(maxBlockChars in 1..DEFAULT_MAX_TOTAL_CHARS)
        require(maxTotalChars in maxBlockChars..(2 * 1024 * 1024))
        val marker = Regex("(?s)<<<FILE:\\s*([^>\\r\\n]+)>>>\\s*\\n(.*?)\\n<<<END_FILE>>>")
        val matches = marker.findAll(text).toList()
        val files = mutableListOf<FileBlock>()
        val rejected = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var acceptedChars = 0
        matches.forEach { match ->
            val path = match.groupValues[1].trim()
            val normalized = path.replace(92.toChar(), '/')
            val content = match.groupValues[2]
            val segments = normalized.split("/")
            val invalid = normalized.isBlank() || normalized.length > 512 ||
                normalized.startsWith("/") || normalized.contains(":") ||
                segments.any { it.isBlank() || it == "." || it == ".." }
            when {
                invalid -> rejected += "${path.ifBlank { "(пустой путь)" }} (недопустимый путь)"
                normalized in seen -> rejected += "$normalized (повторный путь)"
                content.length > maxBlockChars -> rejected += "$normalized (размер блока превышает $maxBlockChars символов)"
                acceptedChars + content.length > maxTotalChars ->
                    rejected += "$normalized (общий размер файлов превышает $maxTotalChars символов)"
                files.size >= maxFiles -> rejected += "$normalized (превышен лимит файлов $maxFiles)"
                else -> {
                    seen += normalized
                    acceptedChars += content.length
                    files += FileBlock(normalized, content)
                }
            }
        }
        val openCount = Regex("<<<FILE:").findAll(text).count()
        val closeCount = Regex("<<<END_FILE>>>").findAll(text).count()
        if (openCount > matches.size) rejected += "Обнаружен незакрытый или повреждённый файловый блок"
        if (closeCount > matches.size) rejected += "Обнаружен лишний или повреждённый закрывающий маркер"
        return ParseResult(files, rejected)
    }
}