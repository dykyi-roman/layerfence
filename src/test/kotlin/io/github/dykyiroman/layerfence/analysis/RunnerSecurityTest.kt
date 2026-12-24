package io.github.dykyiroman.layerfence.analysis

import com.intellij.ide.trustedProjects.TrustedProjects
import io.github.dykyiroman.layerfence.runner.DeptracExecution
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.runner.toRunSettings
import io.github.dykyiroman.layerfence.store.ReportStatus
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

class RunnerSecurityTest : RunnerTestCase() {
    fun testUntrustedProjectStartsNothing() {
        fakeDeptrac("touch marker; echo '${report()}'")
        TrustedProjects.setProjectTrusted(project, false)
        assertEquals(FailureKind.NOT_TRUSTED, service.blockedBy())

        runManually()

        assertFalse("a manual run started a process", exists("marker"))
        assertEquals(ReportStatus.FAILED, snapshot.status)
        assertEquals(FailureKind.NOT_TRUSTED, snapshot.failure?.kind)

        saveInIde("src/A.php")
        waitUntilIdle()

        assertFalse("saving a file started a process", exists("marker"))

        // The same save does start it once the project is trusted, so the checks above mean something.
        TrustedProjects.setProjectTrusted(project, true)
        saveInIde("src/A.php")
        waitFor("the run after saving") { exists("marker") }
    }

    fun testShellSyntaxReachesTheProgramAsPlainText() {
        fakeDeptrac("printf '%s\\n' \"\$@\" > args.log; echo '${report()}'")
        settings.command += " ; touch m1 && \$(touch m2) `touch m3`"

        runManually()

        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
        assertEquals(
            listOf(";", "touch", "m1", "&&", "\$(touch", "m2)", "`touch", "m3`", "analyse", "--formatter=json", "--no-progress"),
            Files.readAllLines(root.resolve("args.log")),
        )
        assertEquals(emptyList<String>(), listOf("m1", "m2", "m3").filter(::exists))
    }

    fun testTheSharedRunFunctionStartsNothingInAnUntrustedProject() {
        fakeDeptrac("touch marker; echo '${report()}'")
        TrustedProjects.setProjectTrusted(project, false)

        val refused = runBlocking { DeptracExecution.run(project, settings.toRunSettings()) }

        assertEquals(RunResult.Failure(FailureKind.NOT_TRUSTED), refused)
        assertFalse(exists("marker"))

        TrustedProjects.setProjectTrusted(project, true)
        val allowed = runBlocking { DeptracExecution.run(project, settings.toRunSettings()) }

        assertTrue(allowed is RunResult.Success)
        assertTrue(exists("marker"))
    }
}
