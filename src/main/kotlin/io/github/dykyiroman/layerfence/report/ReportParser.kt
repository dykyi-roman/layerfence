package io.github.dykyiroman.layerfence.report

/** Reads the standard output of `deptrac analyse --formatter=json`. */
object ReportParser {
    /** Deptrac colours its messages when it writes to a terminal, for example under `docker exec -t`. */
    private val terminalColour = Regex("\u001B\\[[0-9;]*m")

    /** Null when there is no report in [output], or only a part of one. */
    fun parse(output: String): DeptracReport? {
        val text = output.removePrefix("\uFEFF").replace(terminalColour, "")
        val found = ReportLocator.locate(text) ?: return null
        val notices = NoticeReader.read(text.substring(0, found.start)) + NoticeReader.read(text.substring(found.end))
        return ReportReader.read(found.json, notices)
    }
}
