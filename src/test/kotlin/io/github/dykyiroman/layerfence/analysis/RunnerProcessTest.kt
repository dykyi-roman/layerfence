package io.github.dykyiroman.layerfence.analysis

import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.store.ReportStatus
import kotlin.time.Duration.Companion.seconds

class RunnerProcessTest : RunnerTestCase() {
    /** The child keeps no pipe of the parent, so only killing the whole tree gets rid of it. */
    private val hanging =
        "sleep 30 > /dev/null 2>&1 &\necho \$! > child.tmp; mv child.tmp child.pid\nwait"

    private fun childIsAlive() = ProcessHandle.of(pid()!!).map { it.isAlive }.orElse(false)

    fun testTimeoutKillsTheProcessAndItsChild() {
        fakeDeptrac(hanging)
        service.timeoutOverride = 1.seconds

        runManually()

        assertEquals(FailureKind.TIMEOUT, snapshot.failure?.kind)
        waitFor("the child process to die") { !childIsAlive() }
    }

    fun testCancelKillsTheChildAndBringsBackThePreviousState() {
        fakeDeptrac("echo '${report("/nowhere/A.php" to 1)}'")
        runManually()
        val before = snapshot
        assertEquals(ReportStatus.SUCCEEDED, before.status)

        fakeDeptrac(hanging)
        service.requestRun(RunReason.MANUAL)
        waitFor("the child to start") { pid() != null }
        assertEquals(ReportStatus.RUNNING, snapshot.status)
        assertEquals(before.violations, snapshot.violations)

        service.cancel()
        waitUntilIdle()

        assertEquals(before, snapshot)
        waitFor("the child process to die") { !childIsAlive() }
    }
}
