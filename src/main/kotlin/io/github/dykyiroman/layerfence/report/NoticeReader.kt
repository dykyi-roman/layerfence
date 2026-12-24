package io.github.dykyiroman.layerfence.report

/** Reads the plain text printed around the report: one notice per unreadable PHP file or per other line. */
internal object NoticeReader {
    private const val SYNTAX_ERROR = "Syntax Error on File "
    private val reasonWithLine = Regex("""(.+) on line (\d+)""")
    private val phpDiagnostic = Regex("""(PHP )?(Warning|Deprecated|Notice|Fatal error|Parse error):.*""")

    fun read(text: String): List<Notice> {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val notices = mutableListOf<Notice>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index++]
            if (!line.startsWith(SYNTAX_ERROR)) {
                notices += Notice(line)
                continue
            }
            val file = line.removePrefix(SYNTAX_ERROR)
            val reason = lines.getOrNull(index)
                ?.takeUnless { phpDiagnostic.matches(it) }
                ?.let { reasonWithLine.matchEntire(it) }
            if (reason == null) {
                notices += Notice(line, file)
            } else {
                val (message, number) = reason.destructured
                notices += Notice(message, file, number.toIntOrNull())
                index++
            }
        }
        return notices
    }
}
