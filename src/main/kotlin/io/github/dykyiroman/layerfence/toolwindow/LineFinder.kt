package io.github.dykyiroman.layerfence.toolwindow

/** Where to put the caret for a violation in a file that may have been edited since the run. */
internal object LineFinder {
    /**
     * [line] starts at 1, the result at 0. When the reported line reads differently now and [lineText] is in
     * the file exactly once, that place is taken; otherwise the reported line, or the last one of a shorter
     * file.
     */
    fun find(lines: List<CharSequence>, line: Int?, lineText: String?): Int {
        val reported = ((line ?: 1) - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        if (line == null || lineText == null) return reported
        if (lines.getOrNull(line - 1)?.toString() == lineText) return line - 1
        val same = lines.indices.filter { lines[it].toString() == lineText }.take(2)
        return same.singleOrNull() ?: reported
    }
}
