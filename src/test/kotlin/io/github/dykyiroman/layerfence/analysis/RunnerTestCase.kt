package io.github.dykyiroman.layerfence.analysis

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStore
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A trusted project on disk whose Deptrac is a small shell script. */
abstract class RunnerTestCase : HeavyPlatformTestCase() {
    protected lateinit var root: Path
    protected val notifications = mutableListOf<Notification>()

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
        service.timeoutOverride = 20.seconds
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    if (notification.groupId == "LayerFence") notifications += notification
                }
            },
        )
    }

    override fun tearDown() {
        try {
            service.cancel()
            waitFor("the service to stop") { service.isIdle }
            pid()?.let { ProcessHandle.of(it).ifPresent(ProcessHandle::destroyForcibly) }
        } finally {
            val previous = headlessTrustProperty
            if (previous == null) System.clearProperty(TRUST_PROPERTY) else System.setProperty(TRUST_PROPERTY, previous)
            super.tearDown()
        }
    }

    protected fun waitFor(what: String, condition: () -> Boolean) {
        PlatformTestUtil.waitWithEventsDispatching("Timed out waiting for $what", condition, 10)
    }

    protected fun waitUntilIdle() {
        waitFor("the runs to finish") { service.isIdle }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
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
            """"$path":{"messages":[{"message":"A must not depend on B (X on Y)","line":$line,"type":"error"}]}"""
        }
        val summary = """"Violations":${violations.size},"Skipped violations":0,"Uncovered":0,"Allowed":0,"Warnings":0,"Errors":0"""
        return """{"Report":{$summary},"files":{$files}}"""
    }

    private companion object {
        const val TRUST_PROPERTY = "idea.trust.headless.disabled"
    }
}
