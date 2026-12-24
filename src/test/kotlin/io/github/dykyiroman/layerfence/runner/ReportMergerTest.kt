package io.github.dykyiroman.layerfence.runner

import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Summary
import io.github.dykyiroman.layerfence.report.Violation
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportMergerTest {
    private val shared = Violation("/a.php", 1, Severity.ERROR, "A must not depend on B (X on Y)")
    private val other = shared.copy(line = 2)
    private val notice = Notice("Syntax Error on File /b.php", "/b.php")

    @Test
    fun `numbers are added and repeats dropped`() {
        val merged = ReportMerger.merge(
            listOf(
                DeptracReport(Summary(1, 2, 3, 4, 5, 6), listOf(shared), listOf(notice)),
                DeptracReport(Summary(2, 1, 1, 1, 1, 1), listOf(shared, other), listOf(notice)),
            ),
        )

        assertEquals(Summary(3, 3, 4, 5, 6, 7), merged.summary)
        assertEquals(listOf(shared, other), merged.violations)
        assertEquals(listOf(notice), merged.notices)
    }
}
