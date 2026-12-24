package io.github.dykyiroman.layerfence.store

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import io.github.dykyiroman.layerfence.runner.PathMapper
import io.github.dykyiroman.layerfence.runner.RunResult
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

    internal fun started() = update {
        beforeRun = it
        it.copy(status = ReportStatus.RUNNING)
    }

    /** Reads the reported files, so it must not be called on the UI thread. */
    internal fun succeeded(
        result: RunResult.Success,
        mapper: PathMapper,
        workingDirectory: Path,
        startedAt: Instant,
        duration: Duration,
    ) {
        check(!ApplicationManager.getApplication().isDispatchThread) { "Reads files, keep it off the UI thread" }
        val locator = ViolationLocator(mapper, workingDirectory, startedAt)
        val violations = locator.locate(result.report.violations)
        val unreadFiles = locator.unreadFiles(result.report.notices)
        update {
            ReportSnapshot(
                status = ReportStatus.SUCCEEDED,
                report = result.report,
                violations = violations,
                unreadFiles = unreadFiles,
                analysedAt = startedAt,
                failedConfigs = result.failedConfigs,
                duration = duration,
            )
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
