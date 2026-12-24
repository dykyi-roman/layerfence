package io.github.dykyiroman.layerfence.analysis

import com.intellij.codeInspection.InspectionManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiManager
import com.intellij.testFramework.JUnit38AssumeSupportRunner
import com.intellij.testFramework.PlatformTestUtil
import io.github.dykyiroman.layerfence.highlight.LayerFenceViolationInspection
import io.github.dykyiroman.layerfence.runner.DeptracExecution
import io.github.dykyiroman.layerfence.runner.FailedConfig
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.runner.RunSettings
import io.github.dykyiroman.layerfence.settings.PathMapping
import io.github.dykyiroman.layerfence.setup.SettingsTestRun
import io.github.dykyiroman.layerfence.setup.TestAnswer
import io.github.dykyiroman.layerfence.store.LocatedViolation
import io.github.dykyiroman.layerfence.store.ReportStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.minutes

/**
 * The whole way from the settings to the marks in the files, with a real Deptrac. Skipped unless the
 * environment describes a project; `src/test/real-deptrac.sh` prepares one:
 *
 * - `LAYERFENCE_REAL_COMMAND`: for example `docker exec my-php php vendor/bin/deptrac`
 * - `LAYERFENCE_REAL_DIRECTORY`: the project folder on this computer
 * - `LAYERFENCE_REAL_REMOTE`: the same folder as Deptrac sees it, when it is another one
 * - `LAYERFENCE_REAL_CONFIGS`: config files separated by commas, optional
 * - `LAYERFENCE_REAL_EXPECTED`: violations, uncovered and allowed as Deptrac prints them in a terminal,
 *   added up over the configs, for example `4,292,1`
 * - `LAYERFENCE_REAL_FAILURES`: commands that must fail, one per line, each as `KIND | config | command`,
 *   optional; the config may be empty
 */
@RunWith(JUnit38AssumeSupportRunner::class)
class RealProjectTest : RunnerTestCase() {
    private val command by lazy { checkNotNull(env("COMMAND")) }
    private val directory by lazy { checkNotNull(env("DIRECTORY")) }
    private val remote = env("REMOTE")
    private val configs = env("CONFIGS")?.split(',').orEmpty()

    override fun shouldRunTest(): Boolean {
        assumeTrue("LAYERFENCE_REAL_COMMAND is not set", env("COMMAND") != null)
        return super.shouldRunTest()
    }

    override fun setUp() {
        super.setUp()
        VfsRootAccess.allowRootAccess(testRootDisposable, directory)
    }

    fun testTheResultMatchesTheTerminal() {
        settings.command = command
        settings.workingDirectory = directory
        settings.configFiles = configs
        settings.pathMappings = listOfNotNull(remote?.let { PathMapping(directory, it) })
        service.timeoutOverride = 5.minutes

        service.requestRun(RunReason.MANUAL)
        PlatformTestUtil.waitWithEventsDispatching("Deptrac did not finish", { service.isIdle }, 300)

        val summary = checkNotNull(snapshot.report) { "No report: ${snapshot.failure}" }.summary
        println("${snapshot.duration}, $summary, failed configs: ${snapshot.failedConfigs}")
        snapshot.violations.forEach { println("${it.localPath}:${it.violation.line} | ${it.lineText?.trim()} | ${it.violation.message}") }
        println("unread: ${snapshot.unreadFiles}")
        println("notices: ${snapshot.report?.notices}")

        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
        assertEquals(checkNotNull(env("EXPECTED")), "${summary.violations},${summary.uncovered},${summary.allowed}")
        assertEquals(emptyList<FailedConfig>(), snapshot.failedConfigs)
        assertTrue("files not found on this computer", snapshot.violations.all { it.fileFound && it.lineText != null })
        assertTrue("files not found on this computer", snapshot.unreadFiles.all { it.fileFound })

        val marks = snapshot.violations.map { it.localPath }.distinct().flatMap(::marksIn)
        marks.forEach { println("mark: $it") }
        for (violation in snapshot.violations) {
            assertTrue("no mark for $violation", marks.any { it.shows(violation) })
        }
    }

    fun testEveryBadCaseIsExplained() {
        for (case in env("FAILURES")?.lines().orEmpty().filter { it.isNotBlank() }) {
            val (kind, config, command) = case.split('|', limit = 3).map { it.trim() }
            val run = RunSettings(command, directory, listOf(config).filter { it.isNotEmpty() })

            val result = runBlocking { DeptracExecution.run(project, run) }

            println("bad case | $kind | $command $config | ${(result as? RunResult.Failure)?.details?.lines()?.joinToString(" ")}")
            assertEquals(case, FailureKind.valueOf(kind), (result as? RunResult.Failure)?.kind)
        }
    }

    /** The way of a new user: "Test" without a path mapping, then with the one it suggests. */
    fun testTheTestButtonFindsTheFiles() {
        val run = RunSettings(command, directory, configs)
        var answer = testButton(run)
        if (remote != null) {
            assertEquals(PathMapping(FileUtil.toSystemIndependentName(directory), remote), answer.suggestion)
            answer = testButton(run.copy(pathMappings = listOfNotNull(answer.suggestion)))
        }

        assertNull(answer.suggestion)
        val allFound = Regex("""(All \d+ reported files were|The reported file was) found on this computer\.""")
        assertTrue("files not found: ${answer.lines}", answer.lines.any(allFound::matches))
        assertEquals("nothing is stored", ReportStatus.NEVER_RUN, snapshot.status)
    }

    private fun testButton(run: RunSettings): TestAnswer {
        val answer = runBlocking { SettingsTestRun.answer(project, run) }
        println("test: ${answer.level} | ${answer.title} | ${answer.lines.joinToString(" ")}")
        return answer
    }

    private data class FoundMark(val path: String, val line: Int, val text: String, val tooltip: String) {
        /** On the reported line, or on the name of the class elsewhere: Deptrac names no lines inside PHPDoc. */
        fun shows(located: LocatedViolation): Boolean {
            val dependent = checkNotNull(located.violation.dependent)
            return path == located.localPath && dependent in tooltip &&
                (line == located.violation.line || text == dependent.substringAfterLast('\\'))
        }
    }

    /** What the inspection marks in a file of the real project. */
    private fun marksIn(path: String): List<FoundMark> {
        val virtualFile = checkNotNull(LocalFileSystem.getInstance().refreshAndFindFileByPath(path))
        val file = checkNotNull(PsiManager.getInstance(project).findFile(virtualFile))
        val document = checkNotNull(file.viewProvider.document)
        return LayerFenceViolationInspection().checkFile(file, InspectionManager.getInstance(project), true).orEmpty().map {
            val range = it.textRangeInElement.shiftRight(it.psiElement.textRange.startOffset)
            FoundMark(path, document.getLineNumber(range.startOffset) + 1, document.getText(range), it.tooltipTemplate)
        }
    }

    private fun env(name: String): String? = System.getenv("LAYERFENCE_REAL_$name")?.takeIf { it.isNotBlank() }
}
