package io.github.dykyiroman.layerfence.analysis

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.util.SystemInfo
import com.intellij.testFramework.PlatformTestUtil
import io.github.dykyiroman.layerfence.runner.DeptracExecution
import io.github.dykyiroman.layerfence.runner.FailedConfig
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.runner.RunSettings
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.settings.PathMapping
import io.github.dykyiroman.layerfence.store.ReportListener
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.time.Instant
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class DeptracRunServiceTest : RunnerTestCase() {
    /** Prints the report of the config it is given; a config without one fails. */
    private fun perConfig() = fakeDeptrac(
        "for a in \"\$@\"; do case \"\$a\" in --config-file=*) c=\${a#--config-file=};; esac; done\n" +
            "if [ -f \"\$c.json\" ]; then cat \"\$c.json\"; exit 1; fi\n" +
            "echo \"Could not load \$c. Reason: The file does not exist\" >&2; exit 1",
    )

    private val waitForRelease = "i=0; while [ ! -f release ] && [ \$i -lt 200 ]; do sleep 0.05; i=\$((i+1)); done"

    fun testNotConfigured() {
        settings.command = "  "

        runManually()

        assertEquals(FailureKind.NOT_CONFIGURED, service.blockedBy())
        assertEquals(FailureKind.NOT_CONFIGURED, snapshot.failure?.kind)
        assertEquals(1, notifications.size)
    }

    fun testCommandNotFound() {
        settings.command = "no-such-program-layerfence"

        runManually()

        assertEquals(ReportStatus.FAILED, snapshot.status)
        assertEquals(FailureKind.COMMAND_NOT_FOUND, snapshot.failure?.kind)
        assertEquals(FailureKind.COMMAND_NOT_FOUND.title, notifications.single().title)
    }

    fun testMissingWorkingDirectory() {
        fakeDeptrac("echo '${report()}'")
        settings.workingDirectory = "no-such-folder"

        runManually()

        assertEquals(FailureKind.WORKING_DIRECTORY_MISSING, snapshot.failure?.kind)
        assertEquals(0, runCount())
    }

    fun testTwoConfigsGiveOneReport() {
        perConfig()
        write("one.json", report("/app/src/A.php" to 2))
        write("two.json", report("/app/src/A.php" to 2, "/app/src/B.php" to 1))
        settings.configFiles = listOf("one", "two")
        settings.pathMappings = listOf(PathMapping(root.toString(), "/app"))
        write("src/A.php", "<?php\nnew B();\n")

        runManually()

        assertEquals(2, runCount())
        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
        assertEquals(3, snapshot.report!!.summary.violations)
        assertEquals(emptyList<FailedConfig>(), snapshot.failedConfigs)
        val (first, second) = snapshot.violations
        assertEquals(root.resolve("src/A.php").invariantSeparatorsPathString, first.localPath)
        assertEquals("new B();", first.lineText)
        assertTrue(first.fileFound)
        assertFalse(second.fileFound)
        assertNull(second.lineText)
    }

    fun testOneOfTwoConfigsFails() {
        perConfig()
        write("one.json", report("/app/A.php" to 1))
        settings.configFiles = listOf("one", "absent")

        runManually()

        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
        assertEquals(1, snapshot.violations.size)
        val failed = snapshot.failedConfigs.single()
        assertEquals("absent", failed.config)
        assertEquals(FailureKind.CONFIG_NOT_FOUND, failed.kind)
        assertEquals(1, notifications.size)
    }

    fun testAFailureAfterSavingKeepsTheLastReportSilently() {
        fakeDeptrac("echo '${report("/app/A.php" to 1)}'")
        runManually()
        fakeDeptrac("echo boom >&2; exit 1")

        saveInIde("src/A.php")
        waitUntilIdle()

        assertEquals(ReportStatus.FAILED, snapshot.status)
        assertEquals("boom", snapshot.failure?.details)
        assertEquals(1, snapshot.violations.size)
        assertEquals(emptyList<Any>(), notifications)
    }

    fun testAFileChangedDuringTheRunHasNoLineText() {
        write("src/A.php", "<?php\nnew B();\n")
        fakeDeptrac("echo '// more' >> src/A.php\necho '${report("src/A.php" to 2)}'")

        runManually()

        val violation = snapshot.violations.single()
        assertTrue(violation.fileFound)
        assertNull(violation.lineText)
    }

    fun testFiveSavesInARowGiveOneRun() {
        service.changeDebounce = 3.seconds
        fakeDeptrac("echo '${report()}'")

        val saving = measureTime { repeat(5) { saveInIde("src/A.php") } }
        waitUntilIdle()

        // When a busy machine pauses between two saves for longer than the delay, a second run is right.
        if (saving < service.changeDebounce) assertEquals(1, runCount())
        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
    }

    fun testASaveBeforeTheRunGivesNoSecondRun() {
        holdRunsAfterChanges()
        fakeDeptrac("echo '${report()}'")

        saveInIde("src/A.php")
        runManually()

        assertEquals(1, runCount())
    }

    fun testRequestsDuringARunLeaveExactlyOneRepeat() {
        fakeDeptrac("$waitForRelease\necho '${report()}'")
        service.requestRun(RunReason.MANUAL)
        waitFor("the first run") { runCount() == 1 }

        repeat(3) { service.requestRun(RunReason.MANUAL) }
        saveInIde("src/A.php")
        write("release", "")
        waitUntilIdle()

        assertEquals(2, runCount())
    }

    fun testASaveDuringARunGivesARepeat() {
        fakeDeptrac("$waitForRelease\necho '${report()}'")
        service.requestRun(RunReason.MANUAL)
        waitFor("the first run") { runCount() == 1 }

        saveInIde("deptrac.yaml", "deptrac:\n")
        write("release", "")
        waitUntilIdle()

        assertEquals(2, runCount())
    }

    fun testOtherFilesAndSwitchedOffSavingStartNothing() {
        fakeDeptrac("echo '${report()}'")

        saveInIde("notes.txt")
        assertTrue(service.isIdle)

        settings.runOnChange = false
        saveInIde("src/A.php")
        assertTrue(service.isIdle)
        assertEquals(0, runCount())
    }

    fun testManualRunSavesOpenDocumentsFirst() {
        holdRunsAfterChanges()
        fakeDeptrac("cat src/A.php > seen.log\necho '${report()}'")
        saveInIde("src/A.php", "old\n")
        service.cancel()
        val file = LocalFileSystem.getInstance()
            .refreshAndFindFileByNioFile(root.resolve("src/A.php"))!!
        val document = FileDocumentManager.getInstance().getDocument(file)!!
        WriteCommandAction.runWriteCommandAction(project) { document.setText("new\n") }

        runManually()

        assertEquals("new\n", Files.readString(root.resolve("seen.log")))
        assertEquals(1, runCount())
    }

    fun testListenerHearsTheStartAndTheEnd() {
        fakeDeptrac("$waitForRelease\necho '${report()}'")
        val heard = mutableListOf<ReportStatus>()
        project.messageBus.connect(testRootDisposable)
            .subscribe(ReportListener.TOPIC, ReportListener { heard += snapshot.status })

        service.requestRun(RunReason.MANUAL)
        waitFor("the start to be announced") { heard == listOf(ReportStatus.RUNNING) }
        write("release", "")
        waitUntilIdle()

        assertEquals(listOf(ReportStatus.RUNNING, ReportStatus.SUCCEEDED), heard)
    }

    fun testADirectRunTakesExtraArgumentsAndLeavesTheStoreAlone() {
        fakeDeptrac("printf '%s\\n' \"\$@\" > args.log; echo '${report("/app/A.php" to 1)}'")
        val typed = RunSettings(command = settings.command)
        settings.command = ""

        val result = runBlocking { DeptracExecution.run(project, typed, listOf("--report-uncovered")) }

        assertEquals(1, (result as RunResult.Success).report.violations.size)
        assertEquals("--report-uncovered", Files.readAllLines(root.resolve("args.log")).last())
        assertEquals(ReportSnapshot(), snapshot)
    }

    fun testTheReportKeepsItsStartTimeAndFailedConfigsAfterAFailedRun() {
        perConfig()
        write("one.json", report("/app/A.php" to 1))
        settings.configFiles = listOf("one", "absent")
        val asked = Instant.now()
        runManually()
        val good = snapshot
        assertTrue(good.analysedAt!! in asked..Instant.now())
        assertEquals("absent", good.failedConfigs.single().config)

        settings.configFiles = listOf("absent")
        runManually()

        assertEquals(ReportStatus.FAILED, snapshot.status)
        assertEquals(good.analysedAt, snapshot.analysedAt)
        assertEquals(good.failedConfigs, snapshot.failedConfigs)
    }

    fun testCancelFromTheProgressBarForgetsTheWaitingRequest() {
        val clicked = CompletableDeferred<Unit>()
        // Does what the platform does on a click: it cancels the scope around the work, not the caller.
        service.withProgress = { action ->
            // One click: a run started after it has a button of its own, which nobody presses.
            if (clicked.isCompleted) {
                action()
            } else {
                coroutineScope {
                    val progress = coroutineContext
                    val button = launch {
                        clicked.await()
                        progress.cancel()
                    }
                    action().also { button.cancel() }
                }
            }
        }
        fakeDeptrac("$waitForRelease\necho '${report()}'")
        service.requestRun(RunReason.MANUAL)
        waitFor("the first run") { runCount() == 1 }
        service.requestRun(RunReason.MANUAL)

        clicked.complete(Unit)
        waitFor("the first run to stop") { snapshot.status != ReportStatus.RUNNING || runCount() == 2 }
        write("release", "")
        waitUntilIdle()

        assertEquals(1, runCount())
        assertEquals("a repeat was started after the click", ReportStatus.NEVER_RUN, snapshot.status)
    }

    fun testARequestRightAfterCancelIsNotLost() {
        fakeDeptrac("$waitForRelease\necho '${report()}'")
        service.requestRun(RunReason.MANUAL)
        waitFor("the first run") { runCount() == 1 }

        service.cancel()
        service.requestRun(RunReason.MANUAL)
        waitFor("the second run") { runCount() == 2 }
        write("release", "")
        waitUntilIdle()

        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
    }

    fun testClosingTheProjectStopsDeptrac() {
        fakeDeptrac(hanging())
        val folder = createTempDir("other").toPath()
        TrustedProjects.setProjectTrusted(folder, true)
        val other = PlatformTestUtil.loadAndOpenProject(folder, testRootDisposable)
        LayerFenceSettings.getInstance(other).also {
            it.command = settings.command
            it.workingDirectory = root.toString()
        }
        other.service<DeptracRunService>().requestRun(RunReason.MANUAL)
        waitFor("Deptrac to start") { pid() != null }
        val deptrac = ProcessHandle.of(pid()!!).get()
        assertTrue(deptrac.isAlive)

        PlatformTestUtil.forceCloseProjectWithoutSaving(other)

        assertTrue(other.isDisposed)
        waitFor("Deptrac to stop") { !deptrac.isAlive }
    }

    fun testAWorkingDirectoryThatIsNoPathAtAll() {
        fakeDeptrac("echo '${report()}'")
        settings.workingDirectory = "a\u0000b"

        runManually()

        assertEquals(FailureKind.WORKING_DIRECTORY_MISSING, snapshot.failure?.kind)
        assertEquals(0, runCount())
    }

    fun testAProgramGivenRelativeToTheWorkingDirectory() {
        write("app/report.json", report())
        assertTrue(write("app/bin/deptrac", "#!/bin/sh\ncat report.json").toFile().setExecutable(true))
        // Windows cannot start the script itself, so Composer puts a second file next to it.
        if (SystemInfo.isWindows) write("app/bin/deptrac.bat", "@type report.json")
        settings.workingDirectory = "app"

        for (command in listOf("bin/deptrac", "bin/deptrac.bat").filter { exists("app/$it") }) {
            settings.command = command
            runManually()

            assertEquals("$command: ${snapshot.failure}", ReportStatus.SUCCEEDED, snapshot.status)
        }
    }
}
