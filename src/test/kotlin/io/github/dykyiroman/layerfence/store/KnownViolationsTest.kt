package io.github.dykyiroman.layerfence.store

import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Violation
import org.junit.Assert.assertEquals
import org.junit.Test

class KnownViolationsTest {
    private fun row(
        message: String = "A",
        line: Int = 1,
        text: String? = "use Db;",
        path: String = "/p/Order.php",
        severity: Severity = Severity.ERROR,
    ) = LocatedViolation(Violation(path, line, severity, message), path, true, text)

    private fun known(vararg rows: LocatedViolation, unread: List<String> = emptyList()) =
        KnownViolations(rows.toList(), unread)

    private fun KnownViolations.check(
        vararg rows: LocatedViolation,
        unread: Set<String> = emptySet(),
        complete: Boolean = true,
    ) = mark(rows.toList(), unread, complete).map { it.isNew }

    @Test
    fun `a moved line or file is not new, another message is`() {
        val known = known(row(line = 3))

        assertEquals(listOf(false), known.check(row(line = 9, text = "changed", path = "/p/Moved.php")))
        assertEquals(listOf(false, true), known.check(row(), row("B")))
    }

    @Test
    fun `of a repeated message the one on an unknown line is new`() {
        val known = known(row(text = "first"))

        assertEquals(listOf(true, false), known.check(row(text = "second"), row(line = 2, text = "first")))
        // A known line covers one row only, and a line that is not known covers none.
        assertEquals(listOf(false, true), known.check(row(text = "first"), row(line = 2, text = "first")))
        assertEquals(listOf(true, false), known.check(row(text = null), row(line = 2, text = "first")))
        // With no line known at all the first in the list is taken.
        assertEquals(listOf(true, false), known(row(text = null)).check(row(text = null), row(text = null)))
        assertEquals(listOf(false, false), known(row(), row()).check(row(text = "x"), row(text = "y")))
    }

    @Test
    fun `what went and came back is not new`() {
        val known = known(row(), row("B"))

        assertEquals(listOf(false), known.check(row()))
        assertEquals(listOf(false, false), known.check(row(), row("B")))
    }

    @Test
    fun `skipped and uncovered dependencies are never new and do not count`() {
        val known = known(row(severity = Severity.WARNING))

        assertEquals(listOf(false, false), known.check(row("B", severity = Severity.WARNING), row("C", severity = Severity.WARNING)))
        assertEquals(listOf(true), known.check(row()))
    }

    @Test
    fun `what is in a file read for the first time was there before`() {
        val path = "/p/Order.php"
        val known = known(unread = listOf(path))

        assertEquals(listOf(false, false), known.check(row(), row("B")))
        assertEquals(listOf(false, false, true), known.check(row(), row("B"), row("C")))
    }

    @Test
    fun `a file stays unread until a complete check has read it`() {
        val path = "/p/Order.php"
        val known = known(unread = listOf(path))

        assertEquals(emptyList<Boolean>(), known.check(unread = setOf(path)))
        // A config failed, so this is not all there is in the file.
        assertEquals(listOf(false), known.check(row(), complete = false))
        assertEquals(listOf(false, false), known.check(row(), row("B")))
        assertEquals(listOf(false, false, true), known.check(row(), row("B"), row("C")))
    }

    /** Only the first complete check says what was in the file all along. */
    @Test
    fun `what a partial check saw in an unread file is not remembered`() {
        val known = known(unread = listOf("/p/Order.php"))

        assertEquals(listOf(false), known.check(row(), complete = false))
        known.check()
        assertEquals(listOf(true), known.check(row()))
    }

    @Test
    fun `adding does not count the same violation twice`() {
        val known = known(row(text = "old"), row("B"))
        known.add(listOf(row(text = "new")), emptyList())

        assertEquals(listOf(false, false), known.check(row(), row("B")))
        assertEquals(listOf(false, true), known.check(row(text = "new"), row(line = 2)))
    }
}
