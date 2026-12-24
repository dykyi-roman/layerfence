package io.github.dykyiroman.layerfence.runner

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.project.Project
import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.ReportParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Runs Deptrac once per config and puts the outcomes together. Every start of a process goes through here,
 * and so through the check that the project is trusted.
 */
object DeptracExecution {
    /**
     * Does not store or announce anything. Safe to call from any thread; cancelling the caller kills the
     * process. [extraArguments] are added to every Deptrac call.
     */
    suspend fun run(project: Project, settings: RunSettings, extraArguments: List<String> = emptyList()): RunResult =
        run(project, settings, extraArguments, null)

    /** Why [command] would not be started in this project, or null. */
    internal fun blockedBy(project: Project, command: String): FailureKind? = when {
        !TrustedProjects.isProjectTrusted(project) -> FailureKind.NOT_TRUSTED
        CommandArguments.split(command).isEmpty() -> FailureKind.NOT_CONFIGURED
        else -> null
    }

    /** The project root when [configured] is empty, null when it cannot be a path at all. */
    internal fun workingDirectory(project: Project, configured: String): Path? = try {
        Path.of(project.basePath ?: ".").resolve(configured.trim())
    } catch (_: InvalidPathException) {
        null
    }

    internal suspend fun run(
        project: Project,
        settings: RunSettings,
        extraArguments: List<String>,
        timeoutOverride: Duration?,
    ): RunResult = withContext(Dispatchers.Default) {
        blockedBy(project, settings.command)?.let { return@withContext RunResult.Failure(it) }
        val directory = workingDirectory(project, settings.workingDirectory)
        if (directory == null || !Files.isDirectory(directory)) {
            val shown = directory?.toString() ?: settings.workingDirectory
            return@withContext RunResult.Failure(FailureKind.WORKING_DIRECTORY_MISSING, shown)
        }

        val command = CommandArguments.split(settings.command)
        val mapper = PathMapper(settings.pathMappings)
        val timeout = timeoutOverride ?: settings.timeoutSeconds.coerceAtLeast(1).seconds
        val reports = mutableListOf<DeptracReport>()
        val failed = mutableListOf<FailedConfig>()
        for (config in CommandArguments.configRuns(settings.configFiles)) {
            val arguments = CommandArguments.forRun(command, config?.let(mapper::toRemote), settings.reportSkipped)
            val outcome = ProcessExecutor.run(arguments + extraArguments, directory, timeout)
            when (val result = interpret(outcome)) {
                is RunResult.Success -> reports += result.report
                is RunResult.Failure -> failed += FailedConfig(config.orEmpty(), result.kind, result.details)
            }
        }
        combine(reports, failed)
    }

    private fun interpret(outcome: ProcessExecutor.Outcome): RunResult = when (outcome) {
        is ProcessExecutor.Outcome.NotStarted ->
            RunResult.Failure(FailureKind.COMMAND_NOT_FOUND, outcome.message)

        ProcessExecutor.Outcome.TimedOut -> RunResult.Failure(FailureKind.TIMEOUT)

        // Exit code 1 means both "violations found" and "broken", so only the report decides.
        is ProcessExecutor.Outcome.Finished ->
            ReportParser.parse(outcome.stdout)?.let { RunResult.Success(it) }
                ?: FailureClassifier.classify(outcome.exitCode, outcome.stdout, outcome.stderr)
    }

    private fun combine(reports: List<DeptracReport>, failed: List<FailedConfig>): RunResult {
        if (reports.isNotEmpty()) return RunResult.Success(ReportMerger.merge(reports), failed)
        val details = failed.singleOrNull()?.details
            ?: failed.joinToString("\n\n") { "${it.config}: ${it.details}" }
        return RunResult.Failure(failed.first().kind, details)
    }
}
