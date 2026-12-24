package io.github.dykyiroman.layerfence.report

data class DeptracReport(
    val summary: Summary,
    val violations: List<Violation>,
    val notices: List<Notice>,
) {
    /**
     * False when Deptrac could not read some file or counted errors: then an empty list does not mean that there
     * are no violations. Other notices, such as deprecation messages of PHP, do not change the result.
     */
    val isComplete: Boolean get() = summary.errors == 0 && notices.none { it.file != null }
}

/** The numbers of the `Report` object, exactly as Deptrac printed them. */
data class Summary(
    val violations: Int,
    val skippedViolations: Int,
    val uncovered: Int,
    val allowed: Int,
    val warnings: Int,
    val errors: Int,
)
