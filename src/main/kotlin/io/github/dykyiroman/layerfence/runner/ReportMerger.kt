package io.github.dykyiroman.layerfence.runner

import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.Summary

/** One report out of one per config: numbers are added up, word-for-word repeats are dropped from the lists. */
internal object ReportMerger {
    fun merge(reports: List<DeptracReport>): DeptracReport = DeptracReport(
        summary = reports.map { it.summary }.reduce(::add),
        violations = reports.flatMap { it.violations }.distinct(),
        notices = reports.flatMap { it.notices }.distinct(),
    )

    private fun add(first: Summary, second: Summary) = Summary(
        violations = first.violations + second.violations,
        skippedViolations = first.skippedViolations + second.skippedViolations,
        uncovered = first.uncovered + second.uncovered,
        allowed = first.allowed + second.allowed,
        warnings = first.warnings + second.warnings,
        errors = first.errors + second.errors,
    )
}
