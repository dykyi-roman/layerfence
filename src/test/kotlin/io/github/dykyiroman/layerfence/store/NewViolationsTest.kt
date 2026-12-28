package io.github.dykyiroman.layerfence.store

import com.intellij.openapi.components.service
import io.github.dykyiroman.layerfence.analysis.RunReason
import io.github.dykyiroman.layerfence.analysis.RunnerTestCase
import io.github.dykyiroman.layerfence.settings.PathMapping
import java.time.Instant

/** The starting point of new violations, through real runs. */
class NewViolationsTest : RunnerTestCase() {
    private val store get() = project.service<ReportStore>()

    /** A Deptrac that reports one violation for each name, all in one file. A config named `bad*` fails. */
    private fun reports(vararg names: String, prefix: String = "", unread: Boolean = false) {
        val messages = names.joinToString(",") { """{"message":"$it","line":3,"type":"error"}""" }
        val summary = """"Violations":${names.size},"Skipped violations":0,"Uncovered":0,"Allowed":0,"Warnings":0,"Errors":0"""
        val files = if (names.isEmpty()) "[]" else """{"src/Order.php":{"messages":[$messages]}}"""
        val notice = if (unread) "Syntax Error on File src/Order.php\n" else ""
        write("report.json", """$notice{"Report":{$summary},"files":$files}""")
        fakeDeptrac("for a in \"\$@\"; do case \"\$a\" in *bad*) exit 1;; esac; done\n$prefix\ncat report.json")
    }

    private fun check(vararg names: String) {
        reports(*names)
        runManually()
    }

    private fun new() = snapshot.violations.filter { it.isNew }.map { it.violation.message }

    fun testTheFirstCheckMarksNothingAndLaterOnesDo() {
        assertNull(snapshot.newSince)
        val before = Instant.now()

        check("A")
        assertEmpty(new())
        val since = snapshot.newSince!!
        assertTrue(since >= before && since == snapshot.analysedAt)

        check("A", "B")
        assertEquals(listOf("B"), new())
        assertEquals(since, snapshot.newSince)
    }

    fun testACheckWithAFailedConfigIsNotTheStartingPoint() {
        settings.configFiles = listOf("good.yaml", "bad.yaml")
        check("A")
        assertNull(snapshot.newSince)
        store.markAllAsSeen()
        assertNull(snapshot.newSince)

        // The command stays, only what the script does changes.
        check("A", "B")
        assertNull(snapshot.newSince)
        assertEmpty(new())
    }

    fun testAnotherSetupStartsAgainAndOtherSettingsDoNot() {
        write("sub/keep", "")
        write("a.yaml", "")
        check("A")

        var number = 0
        fun another(change: () -> Unit) {
            val since = snapshot.newSince
            change()
            number++
            // The report is in the project folder, also when the script runs elsewhere.
            reports("A", "N$number", prefix = "cd \"$root\"")
            runManually()
            assertEmpty("change $number", new())
            assertTrue("change $number", snapshot.newSince!! > since)
        }
        check("A")
        another { settings.workingDirectory = "sub" }
        another { settings.configFiles = listOf("a.yaml") }
        another { settings.pathMappings = listOf(PathMapping("/nowhere", "/app")) }

        val since = snapshot.newSince
        settings.timeoutSeconds += 1
        settings.reportSkipped = !settings.reportSkipped
        reports("A", "N$number", "Z", prefix = "cd \"$root\"")
        runManually()
        assertEquals(listOf("Z"), new())
        assertEquals(since, snapshot.newSince)

        val command = settings.command
        settings.command = "$command more"
        runManually()
        assertEmpty(new())
        assertTrue(snapshot.newSince!! > since)
    }

    fun testAFailedCheckKeepsTheMarks() {
        check("A")
        check("A", "B")

        fakeDeptrac("exit 2")
        runManually()

        assertEquals(ReportStatus.FAILED, snapshot.status)
        assertEquals(listOf("B"), new())
        assertNotNull(snapshot.newSince)
    }

    fun testMarkAllAsSeenStartsFromWhatIsListed() {
        check("A")
        check("A", "B")
        val since = snapshot.newSince!!

        store.markAllAsSeen()

        assertEmpty(new())
        assertTrue(snapshot.newSince!! > since)
        check("A", "B", "C")
        assertEquals(listOf("C"), new())
    }

    /** Otherwise the old violations of one branch would be new after a mark on another. */
    fun testMarkAllAsSeenForgetsNothing() {
        check("A", "B")
        check("A", "C")
        assertEquals(listOf("C"), new())

        store.markAllAsSeen()
        check("A", "B")

        assertEmpty(new())
    }

    /** What a failed config would have listed is not forgotten. */
    fun testMarkAllAsSeenWithAFailedConfigAddsToWhatIsKnown() {
        settings.configFiles = listOf("good.yaml", "other.yaml")
        check("A", "B")
        reports("A", "C")
        fakeDeptrac("case \"\$*\" in *other*) exit 1;; esac; cat report.json")
        // A new command starts again, so the script is changed and not the command.
        runManually()
        assertEquals(listOf("C"), new())

        store.markAllAsSeen()
        check("A", "B", "C")

        assertEmpty(new())
    }

    fun testACancelledCheckDoesNotBringBackTheMarksRemovedMeanwhile() {
        check("A")
        check("A", "B")
        fakeDeptrac(hanging())
        service.requestRun(RunReason.MANUAL)
        waitFor("Deptrac to start") { pid() != null }

        store.markAllAsSeen()
        val since = snapshot.newSince
        service.cancel()
        waitUntilIdle()

        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
        assertEmpty(new())
        assertEquals(since, snapshot.newSince)
    }

    fun testWhatIsInAFileReadForTheFirstTimeIsNotNew() {
        reports(unread = true)
        runManually()

        check("A")
        assertEmpty(new())
        check("A", "B")
        assertEquals(listOf("B"), new())
    }
}
