package io.github.dykyiroman.layerfence.store

import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.runner.PathMapper
import io.github.dykyiroman.layerfence.settings.PathMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.Instant

class ViolationLocatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val startedAt = Instant.parse("2026-01-01T12:00:00Z")

    private fun violation(file: String, line: Int?) = Violation(file, line, Severity.ERROR, "m")

    private fun locator(): ViolationLocator {
        val root = folder.root.toPath()
        return ViolationLocator(PathMapper(listOf(PathMapping(root.toString(), "/app"))), root, startedAt)
    }

    private fun locate(vararg violations: Violation) = locator().locate(violations.toList())

    private fun file(content: String, modifiedAt: Instant) {
        val path = folder.root.toPath().resolve("A.php")
        Files.writeString(path, content)
        Files.setLastModifiedTime(path, FileTime.from(modifiedAt))
    }

    @Test
    fun `reads the reported line of an unchanged file, mapped or relative`() {
        file("<?php\r\nsecond\r\n", startedAt.minusSeconds(1))

        val (mapped, relative, outside, noLine) = locate(
            violation("/app/A.php", 2),
            violation("A.php", 1),
            violation("/app/A.php", 9),
            violation("/app/A.php", null),
        )

        assertEquals("second", mapped.lineText)
        assertEquals("<?php", relative.lineText)
        assertNull(outside.lineText)
        assertNull(noLine.lineText)
        assertTrue(noLine.fileFound)
    }

    @Test
    fun `no line text for a file changed at or after the start`() {
        for (modifiedAt in listOf(startedAt, startedAt.plusSeconds(1))) {
            file("<?php\n", modifiedAt)

            val located = locate(violation("/app/A.php", 1)).single()

            assertTrue(located.fileFound)
            assertNull(located.lineText)
        }
    }

    @Test
    fun `a file that is not there keeps the violation`() {
        val located = locate(violation("/app/Gone.php", 1)).single()

        assertFalse(located.fileFound)
        assertEquals(folder.root.resolve("Gone.php").invariantSeparatorsPath, located.localPath)
    }

    @Test
    fun `a report without the drive of Windows still leads to the file`() {
        file("<?php\n", startedAt.minusSeconds(1))
        val path = folder.root.resolve("A.php").invariantSeparatorsPath

        // Inside WSL the reports have no drive either.
        val located = ViolationLocator(PathMapper(emptyList()), folder.root.toPath(), startedAt)
            .locate(listOf(violation(path.substringAfter(':'), 1))).single()

        assertTrue(located.fileFound)
        assertEquals(path, located.localPath)
    }

    @Test
    fun `local paths always have forward slashes`() {
        val located = locate(violation("C:\\work\\src\\A.php", 1)).single()

        assertEquals("C:/work/src/A.php", located.localPath)
    }

    @Test
    fun `files Deptrac could not read are found too, other messages are left out`() {
        file("<?php\n", startedAt)
        val unread = Notice("Syntax error, unexpected T_RETURN", "/app/A.php", 1)
        val gone = Notice("Syntax Error on File /app/Gone.php", "/app/Gone.php")

        val files = locator().unreadFiles(listOf(Notice("Deprecated: something of PHP"), unread, gone))

        assertEquals(
            listOf(
                UnreadFile(unread, folder.root.resolve("A.php").invariantSeparatorsPath, true),
                UnreadFile(gone, folder.root.resolve("Gone.php").invariantSeparatorsPath, false),
            ),
            files,
        )
    }
}
