package io.github.dykyiroman.layerfence.analysis

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.platform.ide.progress.withBackgroundProgress
import io.github.dykyiroman.layerfence.LayerFenceBundle
import io.github.dykyiroman.layerfence.runner.DeptracExecution
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.PathMapper
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.runner.toRunSettings
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.store.ReportStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

enum class RunReason { MANUAL, FILE_CHANGE }

/**
 * Starts Deptrac in the background, one run per project at a time. Requests made during a run are folded
 * into a single repeat.
 */
@Service(Service.Level.PROJECT)
class DeptracRunService(private val project: Project, private val scope: CoroutineScope) {
    private val lock = Any()
    private var pending: RunReason? = null
    private var current: Job? = null
    private var changeTimer: Job? = null

    /** Changes that follow each other this closely count as one. */
    internal var changeDebounce: Duration = 1.seconds

    /** Replaces the timeout of the settings, which counts in whole seconds. */
    internal var timeoutOverride: Duration? = null

    /** Shows the progress of a run. Cancelling it there cancels what runs inside, not the whole job. */
    internal var withProgress: suspend (suspend () -> RunResult) -> RunResult = { action ->
        withBackgroundProgress(project, LayerFenceBundle.message("progress.title")) { action() }
    }

    internal val isIdle: Boolean
        get() = synchronized(lock) { current == null && pending == null && changeTimer?.isActive != true }

    private val settings get() = LayerFenceSettings.getInstance(project)
    private val store by lazy { project.service<ReportStore>() }

    /** Why nothing would be started now, or null. */
    fun blockedBy(): FailureKind? = DeptracExecution.blockedBy(project, settings.command)

    fun requestRun(reason: RunReason) {
        when (reason) {
            RunReason.MANUAL -> synchronized(lock) { enqueue(reason) }
            RunReason.FILE_CHANGE -> requestAfterChange()
        }
    }

    /** Stops the current run and forgets the waiting ones. */
    fun cancel() {
        synchronized(lock) {
            pending = null
            changeTimer?.cancel()
            current?.cancel()
        }
    }

    private fun requestAfterChange() {
        if (!settings.runOnChange || blockedBy() != null) return
        synchronized(lock) {
            changeTimer?.cancel()
            changeTimer = scope.launch {
                delay(changeDebounce)
                synchronized(lock) { if (isActive) enqueue(RunReason.FILE_CHANGE) }
            }
        }
    }

    private fun enqueue(reason: RunReason) {
        if (pending != RunReason.MANUAL) pending = reason
        if (current == null) startPending()
    }

    private fun startPending() {
        val reason = pending ?: return
        pending = null
        val job = scope.launch(start = CoroutineStart.LAZY) { execute(reason) }
        current = job
        job.invokeOnCompletion {
            synchronized(lock) {
                current = null
                startPending()
            }
        }
        job.start()
    }

    private suspend fun execute(reason: RunReason) {
        val manual = reason == RunReason.MANUAL
        val blocked = blockedBy()
        if (blocked != null) {
            if (manual) fail(RunResult.Failure(blocked), null, manual = true)
            return
        }
        try {
            if (manual) withContext(Dispatchers.EDT) { FileDocumentManager.getInstance().saveAllDocuments() }
            forgetEarlierChanges()
            analyse(manual)
        } catch (e: CancellationException) {
            store.cancelled()
            // The job itself is still alive when the user cancelled from the progress bar: stop there too.
            if (currentCoroutineContext().isActive) forgetWaiting()
            throw e
        } catch (e: Exception) {
            LOG.error(e)
            fail(RunResult.Failure(FailureKind.NO_REPORT, e.toString()), null, manual)
        }
    }

    /** This run sees everything changed so far, so those changes need no run of their own. */
    private fun forgetEarlierChanges() {
        synchronized(lock) {
            changeTimer?.cancel()
            if (pending == RunReason.FILE_CHANGE) pending = null
        }
    }

    private fun forgetWaiting() {
        synchronized(lock) {
            pending = null
            changeTimer?.cancel()
        }
    }

    private suspend fun analyse(manual: Boolean) {
        val run = settings.toRunSettings()
        store.started()
        val startedAt = Instant.now()
        val clock = TimeSource.Monotonic.markNow()

        val result = withProgress { DeptracExecution.run(project, run, emptyList(), timeoutOverride) }

        when (result) {
            is RunResult.Success -> {
                val duration = clock.elapsedNow()
                val directory = checkNotNull(DeptracExecution.workingDirectory(project, run.workingDirectory))
                withContext(Dispatchers.IO) {
                    store.succeeded(result, PathMapper(run.pathMappings), directory, startedAt, duration)
                }
                val failed = result.failedConfigs
                if (manual && failed.isNotEmpty()) announce(failed.first().kind, failed.map { it.config })
            }

            is RunResult.Failure -> fail(result, clock.elapsedNow(), manual)
        }
    }

    private fun fail(failure: RunResult.Failure, duration: Duration?, manual: Boolean) {
        store.failed(failure, duration)
        if (manual) announce(failure.kind, emptyList())
    }

    private fun announce(kind: FailureKind, failedConfigs: List<String>) {
        ApplicationManager.getApplication().invokeLater(
            { project.messageBus.syncPublisher(RunFailureListener.TOPIC).runFailed(kind, failedConfigs) },
            project.disposed,
        )
    }

    private companion object {
        val LOG = logger<DeptracRunService>()
    }
}
