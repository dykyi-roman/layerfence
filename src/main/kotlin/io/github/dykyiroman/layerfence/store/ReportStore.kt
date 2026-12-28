package io.github.dykyiroman.layerfence.store

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.dykyiroman.layerfence.runner.PathMapper
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.runner.RunSettings
import io.github.dykyiroman.layerfence.settings.PathMapping
import java.nio.file.Path
import java.time.Instant
import kotlin.time.Duration

/** Keeps the latest result of the project and announces changes through [ReportListener]. */
@Service(Service.Level.PROJECT)
class ReportStore(private val project: Project) {
    @Volatile
    var snapshot: ReportSnapshot = ReportSnapshot()
        private set

    private var beforeRun: ReportSnapshot? = null

    /** What decides which violations a run can find. With another one the comparison starts again. */
    private data class Setup(
        val command: String,
        val workingDirectory: String,
        val configFiles: List<String>,
        val pathMappings: List<PathMapping>,
    )

    // The starting point of new violations; it lives as long as the project is open. Guarded by the lock.
    private var known: KnownViolations? = null
    private var knownFor: Setup? = null
    private var knownSince: Instant? = null

    internal fun started() = update {
        beforeRun = it
        it.copy(status = ReportStatus.RUNNING)
    }

    /** Reads the reported files, so it must not be called on the UI thread. */
    internal fun succeeded(
        result: RunResult.Success,
        settings: RunSettings,
        workingDirectory: Path,
        startedAt: Instant,
        duration: Duration,
    ) {
        check(!ApplicationManager.getApplication().isDispatchThread) { "Reads files, keep it off the UI thread" }
        val locator = ViolationLocator(PathMapper(settings.pathMappings), workingDirectory, startedAt)
        val violations = locator.locate(result.report.violations)
        val unreadFiles = locator.unreadFiles(result.report.notices)
        val setup = with(settings) { Setup(command, this.workingDirectory, configFiles, pathMappings) }
        update {
            // Under the lock: "Mark All as Seen" may come while the files are being read.
            val marked = compare(violations, unreadFiles, setup, result.failedConfigs.isEmpty(), startedAt)
            ReportSnapshot(
                status = ReportStatus.SUCCEEDED,
                report = result.report,
                violations = marked,
                unreadFiles = unreadFiles,
                analysedAt = startedAt,
                failedConfigs = result.failedConfigs,
                duration = duration,
                newSince = knownSince,
            )
        }
    }

    private fun compare(
        violations: List<LocatedViolation>,
        unreadFiles: List<UnreadFile>,
        setup: Setup,
        complete: Boolean,
        startedAt: Instant,
    ): List<LocatedViolation> {
        if (setup != knownFor) {
            known = null
            knownSince = null
        }
        val unreadPaths = unreadFiles.mapTo(HashSet()) { it.localPath }
        known?.let { return it.mark(violations, unreadPaths, complete) }
        // Only a check of everything can be what later ones are compared with.
        if (complete) {
            known = KnownViolations(violations, unreadPaths)
            knownFor = setup
            knownSince = startedAt
        }
        return violations
    }

    /** From now on only what appears after the violations listed now counts as new. */
    fun markAllAsSeen(): Unit = synchronized(this) {
        val known = known ?: return
        update { now ->
            // What is not listed stays known: it may be on another branch, or in a config that has failed.
            known.add(now.violations, now.unreadFiles.map { it.localPath })
            val since = Instant.now()
            knownSince = since
            fun seen(snapshot: ReportSnapshot) = snapshot.copy(
                violations = snapshot.violations.map { it.copy(isNew = false) },
                newSince = since,
            )
            // A cancelled run brings this back, and the marks must not come with it.
            beforeRun = beforeRun?.let(::seen)
            seen(now)
        }
    }

    internal fun failed(failure: RunResult.Failure, duration: Duration?) = update {
        it.copy(status = ReportStatus.FAILED, failure = failure, duration = duration)
    }

    /** Brings back what was there before the run started. */
    internal fun cancelled() = update { beforeRun ?: it }

    private fun update(change: (ReportSnapshot) -> ReportSnapshot) {
        synchronized(this) {
            snapshot = change(snapshot)
            if (snapshot.status != ReportStatus.RUNNING) beforeRun = null
        }
        ApplicationManager.getApplication().invokeLater(
            { project.messageBus.syncPublisher(ReportListener.TOPIC).reportChanged() },
            project.disposed,
        )
    }
}
