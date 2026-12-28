package io.github.dykyiroman.layerfence.analysis

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStore
import java.io.IOException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/** A trusted project on disk whose Deptrac is a small shell script. */
abstract class RunnerTestCase : HeavyPlatformTestCase() {
    protected lateinit var root: Path
    protected val notifications = mutableListOf<Notification>()
    protected val newViolationNotifications = mutableListOf<Notification>()

    protected val service get() = project.service<DeptracRunService>()
    protected val settings get() = LayerFenceSettings.getInstance(project)
    protected val snapshot: ReportSnapshot get() = project.service<ReportStore>().snapshot

    private var headlessTrustProperty: String? = null

    override fun isCreateDirectoryBasedProject() = true

    override fun setUp() {
        super.setUp()
        // The platform trusts every project in tests unless it is told otherwise.
        headlessTrustProperty = System.setProperty(TRUST_PROPERTY, "false")
        TrustedProjects.setProjectTrusted(project, true)
        root = Files.createDirectories(Path.of(project.basePath!!))
        service.changeDebounce = 200.milliseconds
        service.timeoutOverride = 1.minutes
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    when (notification.groupId) {
                        "LayerFence" -> notifications += notification
                        "LayerFence.NewViolations" -> newViolationNotifications += notification
                    }
                }
            },
        )
    }

    override fun tearDown() {
        try {
            service.cancel()
            waitFor("the service to stop") { service.isIdle }
            pid()?.let { ProcessHandle.of(it).ifPresent(ProcessHandle::destroyForcibly) }
            if (SystemInfo.isWindows) waitFor("the programs in the project folder to end") { nobodyWorksIn(root) }
        } finally {
            val previous = headlessTrustProperty
            if (previous == null) System.clearProperty(TRUST_PROPERTY) else System.setProperty(TRUST_PROPERTY, previous)
            super.tearDown()
        }
    }

    /**
     * Windows does not delete a folder while a program works in it. What a stopped script has started may outlive it
     * for a moment: programs of Git for Windows are not in its tree of processes.
     */
    private fun nobodyWorksIn(folder: Path): Boolean = try {
        Files.deleteIfExists(folder)
        true
    } catch (_: DirectoryNotEmptyException) {
        true
    } catch (_: IOException) {
        false
    }

    protected fun waitFor(what: String, condition: () -> Boolean) {
        // Ends at once when the condition is met. A busy machine may need this long.
        PlatformTestUtil.waitWithEventsDispatching("Timed out waiting for $what", condition, 90)
    }

    protected fun waitUntilIdle() {
        waitFor("the runs to finish") { service.isIdle }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }

    /** A change still asks for a run, but it does not come before the end of the test. */
    protected fun holdRunsAfterChanges() {
        service.changeDebounce = 1.hours
    }

    protected fun runManually() {
        service.requestRun(RunReason.MANUAL)
        waitUntilIdle()
    }

    /** Writes the script and makes it the configured command. It runs in the project folder. */
    protected fun fakeDeptrac(body: String) {
        val script = write("fake.sh", "echo run >> runs.log\n$body\n")
        settings.command = "sh \"$script\""
    }

    protected fun runCount(): Int = root.resolve("runs.log").let { if (Files.exists(it)) Files.readAllLines(it).size else 0 }

    protected fun exists(name: String) = Files.exists(root.resolve(name))

    protected fun pid(): Long? =
        root.resolve("child.pid").takeIf(Files::exists)?.let { Files.readString(it).trim().toLongOrNull() }

    /**
     * A script that hangs and leaves its process number for [pid]. With [child] it is the number of a second process
     * that keeps no pipe of the first one, so that only killing the whole tree gets rid of it.
     */
    protected fun hanging(child: Boolean = false): String {
        val number = if (child) "\$!" else "\$\$"
        val output = if (child) "> /dev/null 2>&1" else ""
        if (!SystemInfo.isWindows) return "sleep 30 $output &\necho $number > child.pid\nwait"
        // The shell of Git for Windows has numbers of its own. Of the programs it starts only one of Windows itself
        // stays in the tree of processes, so not `sleep`. The number appears when that program runs: a shell killed
        // while starting it would leave a half-made process behind.
        return """
            ping -n 30 127.0.0.1 $output &
            until grep -qi ping /proc/$!/exename; do :; done
            read id < /proc/$number/winpid
            echo ${'$'}id > child.pid
            wait
        """.trimIndent()
    }

    protected fun write(name: String, content: String): Path {
        val file = root.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
        return file
    }

    /** Edits the file as the editor would and saves it. */
    protected fun saveInIde(name: String, content: String = "<?php // ${System.nanoTime()}\n") {
        val path = root.resolve(name)
        if (!Files.exists(path)) write(name, "\n")
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)!!
        val documents = FileDocumentManager.getInstance()
        val document = documents.getDocument(file)!!
        WriteCommandAction.runWriteCommandAction(project) { document.setText(content) }
        documents.saveDocument(document)
    }

    protected fun report(vararg violations: Pair<String, Int>): String {
        val files = violations.joinToString(",") { (path, line) ->
            """"${escaped(path)}":{"messages":[{"message":"A must not depend on B (X on Y)","line":$line,"type":"error"}]}"""
        }
        val summary = """"Violations":${violations.size},"Skipped violations":0,"Uncovered":0,"Allowed":0,"Warnings":0,"Errors":0"""
        return """{"Report":{$summary},"files":{$files}}"""
    }

    /** For JSON: on Windows Deptrac prints paths with backslashes. */
    protected fun escaped(path: String) = path.replace("\\", "\\\\")

    private companion object {
        const val TRUST_PROPERTY = "idea.trust.headless.disabled"
    }
}
