package io.github.dykyiroman.layerfence.analysis

import com.intellij.execution.process.SelfKiller
import com.intellij.openapi.util.SystemInfo
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.ProcessExecutor
import io.github.dykyiroman.layerfence.store.ReportStatus
import java.io.InputStream
import java.io.OutputStream
import kotlin.time.Duration.Companion.seconds

class RunnerProcessTest : RunnerTestCase() {
    private fun childIsAlive() = ProcessHandle.of(pid()!!).map { it.isAlive }.orElse(false)

    fun testTimeoutKillsTheProcessAndItsChild() {
        fakeDeptrac(hanging(child = true))
        // Enough for the script to start its child, also on a busy machine. On Windows it starts five programs.
        service.timeoutOverride = if (SystemInfo.isWindows) 9.seconds else 3.seconds

        service.requestRun(RunReason.MANUAL)
        waitFor("the child to start") { pid() != null }
        waitUntilIdle()

        assertEquals(FailureKind.TIMEOUT, snapshot.failure?.kind)
        waitFor("the child process to die") { !childIsAlive() }
    }

    fun testCancelKillsTheChildAndBringsBackThePreviousState() {
        fakeDeptrac("echo '${report("/nowhere/A.php" to 1)}'")
        runManually()
        val before = snapshot
        assertEquals(ReportStatus.SUCCEEDED, before.status)

        fakeDeptrac(hanging(child = true))
        service.requestRun(RunReason.MANUAL)
        waitFor("the child to start") { pid() != null }
        assertEquals(ReportStatus.RUNNING, snapshot.status)
        assertEquals(before.violations, snapshot.violations)

        service.cancel()
        waitUntilIdle()

        assertEquals(before, snapshot)
        waitFor("the child process to die") { !childIsAlive() }
    }

    fun testAProgramInAnotherSystemIsAskedToStop() {
        val program = object : Process(), SelfKiller {
            var stopped = false

            override fun destroy() {
                stopped = true
            }

            override fun isAlive() = !stopped
            override fun pid(): Long = throw UnsupportedOperationException()
            override fun getInputStream(): InputStream = InputStream.nullInputStream()
            override fun getErrorStream(): InputStream = InputStream.nullInputStream()
            override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
            override fun waitFor() = 0
            override fun exitValue() = 0
        }

        ProcessExecutor.stop(program)

        assertTrue(program.stopped)
    }
}
