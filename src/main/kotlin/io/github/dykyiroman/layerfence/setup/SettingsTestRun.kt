package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import io.github.dykyiroman.layerfence.runner.DeptracExecution
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.runner.RunSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path

/** What the "Test" button does: one run with values that are not saved, and nothing else changes. */
internal object SettingsTestRun {
    /** Without uncovered dependencies the report of a clean project names no file to check the paths by. */
    private val extraArguments = listOf("--report-uncovered")

    suspend fun answer(project: Project, settings: RunSettings): TestAnswer = try {
        val result = DeptracExecution.run(project, settings, extraArguments)
        val paths = (result as? RunResult.Success)?.let { checkPaths(project, settings, it) }
        TestAnswer.of(result, paths)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger<SettingsTestRun>().warn(e)
        TestAnswer.of(RunResult.Failure(FailureKind.NO_REPORT, e.toString()), null)
    }

    private suspend fun checkPaths(project: Project, settings: RunSettings, result: RunResult.Success): PathCheck =
        withContext(Dispatchers.IO) {
            val root = Path.of(project.basePath ?: ".")
            val directory = checkNotNull(DeptracExecution.workingDirectory(project, settings.workingDirectory))
            // A container may hold one of the PHP projects inside this one, not all of it.
            val roots = (listOf(root, directory) + ProjectScan.scan(root).composerFolders)
                .map { it.normalize() }
                .distinct()
            PathCheck.of(result.report, settings.pathMappings, directory, roots)
        }
}
