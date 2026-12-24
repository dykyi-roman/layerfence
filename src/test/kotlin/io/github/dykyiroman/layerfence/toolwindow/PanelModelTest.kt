package io.github.dykyiroman.layerfence.toolwindow

import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.runner.FailedConfig
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class PanelModelTest {
    private val model = PanelModel(ROOT) { "12:00" }

    private fun state(snapshot: ReportSnapshot, blocked: FailureKind? = null) = model.state(snapshot, blocked)

    private fun failed(kind: FailureKind, before: ReportSnapshot = ReportSnapshot(), details: String = "PHP said no") =
        before.copy(status = ReportStatus.FAILED, failure = RunResult.Failure(kind, details), duration = 1.seconds)

    @Test
    fun `not configured says so and offers the settings`() {
        val state = state(ReportSnapshot(), FailureKind.NOT_CONFIGURED)

        assertEquals(
            listOf("Deptrac is not configured.", FailureKind.NOT_CONFIGURED.hint),
            state.emptyText.lines,
        )
        assertEquals(listOf(PanelLink.CONFIGURE), state.emptyText.links)
        assertTrue(state.banners.isEmpty())
    }

    @Test
    fun `an untrusted project says so and offers nothing`() {
        val state = state(ReportSnapshot(), FailureKind.NOT_TRUSTED)

        assertEquals("The project is not trusted.", state.emptyText.lines.first())
        assertEquals(emptyList<PanelLink>(), state.emptyText.links)
    }

    @Test
    fun `a blocked project with an older list keeps it under a banner`() {
        val state = state(succeeded(listOf(located())), FailureKind.NOT_CONFIGURED)

        assertEquals(1, state.nodes.size)
        assertEquals(
            Banner(true, "Deptrac is not configured. This list is from the check at 12:00.", listOf(PanelLink.CONFIGURE)),
            state.banners.single(),
        )
    }

    @Test
    fun `before the first run there is a link to start one`() {
        val state = state(ReportSnapshot())

        assertEquals(EmptyText(listOf("Analysis has not been run yet."), listOf(PanelLink.RUN)), state.emptyText)
        assertEquals("", state.status)
    }

    @Test
    fun `the first run shows Checking in the middle`() {
        val state = state(ReportSnapshot(status = ReportStatus.RUNNING))

        assertEquals(EmptyText(listOf("Checking…")), state.emptyText)
        assertEquals("Checking…", state.status)
    }

    @Test
    fun `during a later run the old list stays and the status says Checking`() {
        val state = state(succeeded(listOf(located())).copy(status = ReportStatus.RUNNING))

        assertEquals(1, state.nodes.size)
        assertEquals("Checking… · 1 violation in 1 file", state.status)
        assertTrue(state.banners.isEmpty())
    }

    @Test
    fun `no violations comes with the time and the duration`() {
        val state = state(succeeded())

        assertEquals(listOf("No violations.", "Checked 12:00, took 3.2 s."), state.emptyText.lines)
        assertEquals(listOf(PanelLink.RUN), state.emptyText.links)
        assertEquals("No violations listed · checked 12:00 · took 3.2 s", state.status)
    }

    @Test
    fun `errors without file names are never no violations`() {
        val state = state(succeeded(errors = 2))

        assertEquals(
            listOf(
                "Deptrac counted 2 errors, but its report does not name them.",
                "Usually an entry in skip_violations or in the baseline no longer matches anything and can be removed.",
                "Run Deptrac in a terminal to see which.",
            ),
            state.emptyText.lines,
        )
        assertFalse(state.emptyText.lines.any { "No violations" in it })
    }

    @Test
    fun `errors without file names put a banner over a list`() {
        val state = state(succeeded(listOf(located()), errors = 1))

        assertEquals(
            "Deptrac counted 1 error, but its report does not name it. Usually an entry in skip_violations " +
                "or in the baseline no longer matches anything and can be removed. Run Deptrac in a terminal to see which.",
            state.banners.single().text,
        )
    }

    @Test
    fun `an unread file is a row, not a clean result`() {
        val state = state(succeeded(unreadFiles = listOf(unread())))

        assertEquals(listOf(NodeKind.UNREAD_GROUP), state.nodes.map { it.kind })
        assertTrue(state.banners.isEmpty())
    }

    @Test
    fun `a failure without a list shows title, hint and two links`() {
        val state = state(failed(FailureKind.DOCKER_UNAVAILABLE))

        assertEquals(
            listOf("Docker is not responding.", FailureKind.DOCKER_UNAVAILABLE.hint),
            state.emptyText.lines,
        )
        assertEquals(listOf(PanelLink.CONFIGURE, PanelLink.DETAILS), state.emptyText.links)
        assertEquals("PHP said no", state.details)
    }

    @Test
    fun `without output there are no details to offer`() {
        val state = state(failed(FailureKind.TIMEOUT, details = ""))

        assertEquals(listOf(PanelLink.CONFIGURE), state.emptyText.links)
    }

    @Test
    fun `a failure over an older list is a banner with its time`() {
        val state = state(failed(FailureKind.TIMEOUT, succeeded(listOf(located()))))

        assertEquals(1, state.nodes.size)
        assertEquals(
            Banner(
                true,
                "Deptrac took too long. This list is from the check at 12:00.",
                listOf(PanelLink.CONFIGURE, PanelLink.DETAILS),
            ),
            state.banners.single(),
        )
        // The duration of the failed run says nothing about the list.
        assertEquals("1 violation in 1 file · checked 12:00", state.status)
    }

    @Test
    fun `a failure over an older clean result does not read as a fresh one`() {
        val state = state(failed(FailureKind.TIMEOUT, succeeded()))

        assertEquals(listOf("The last successful check (12:00) found no violations."), state.emptyText.lines)
        assertEquals(1, state.banners.size)
    }

    @Test
    fun `not configured is forgotten once nothing blocks a run`() {
        val state = state(failed(FailureKind.NOT_CONFIGURED, details = ""))

        assertEquals(listOf("Analysis has not been run yet."), state.emptyText.lines)
    }

    @Test
    fun `a config that was not checked is named with the reason`() {
        val snapshot = succeeded(listOf(located())).copy(
            failedConfigs = listOf(
                FailedConfig("deptrac.layers.yaml", FailureKind.CONFIG_BROKEN, "bad yaml"),
                FailedConfig("deptrac.domain.yaml", FailureKind.TIMEOUT, ""),
            ),
        )

        val state = state(snapshot)

        assertEquals(
            Banner(
                false,
                "deptrac.layers.yaml was not checked. The Deptrac config could not be loaded. " +
                    "deptrac.domain.yaml was not checked. Deptrac took too long.",
                listOf(PanelLink.DETAILS),
            ),
            state.banners.single(),
        )
        assertEquals("deptrac.layers.yaml:\nbad yaml", state.details)
    }

    @Test
    fun `no violations with a config left out says which part was checked`() {
        val snapshot = succeeded().copy(failedConfigs = listOf(FailedConfig("b.yaml", FailureKind.TIMEOUT, "")))

        assertEquals("No violations in the configs that were checked.", state(snapshot).emptyText.lines.first())
    }

    @Test
    fun `messages of PHP are in the details only`() {
        val state = state(succeeded(notices = listOf(Notice("PHP Deprecated: something"))))

        assertEquals("PHP Deprecated: something", state.details)
        assertEquals(emptyList<PanelLink>(), state.emptyText.links - PanelLink.RUN)
        assertFalse((state.emptyText.lines + state.status).any { "Deprecated" in it })
    }

    @Test
    fun `the status counts violations and files and keeps skipped apart`() {
        val state = state(
            succeeded(
                listOf(
                    located(),
                    located(dependent = "App\\B"),
                    located("src/Domain/Other.php"),
                    located(severity = Severity.WARNING),
                ),
            ),
        )

        assertEquals("3 violations in 2 files · 1 skipped or uncovered · checked 12:00 · took 3.2 s", state.status)
    }

    @Test
    fun `the status shows both numbers when they differ`() {
        val more = state(succeeded(listOf(located()), counted = 2)).status
        val fewer = state(succeeded(listOf(located()), counted = 0)).status

        assertTrue(more, more.startsWith("1 violation in 1 file"))
        assertTrue(more, more.endsWith("Deptrac counted 2, listed 1: repeats are shown once"))
        assertTrue(fewer, fewer.endsWith("· Deptrac counted 0, listed 1"))
    }

    @Test
    fun `up to fifty violations the tree is open, above only the groups show`() {
        fun many(count: Int) = state(succeeded((1..count).map { located(line = it) })).expandByDefault

        assertTrue(many(50))
        assertFalse(many(51))
    }
}
