package io.github.dykyiroman.layerfence.setup

import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.runner.FailedConfig
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.settings.PathMapping
import org.jetbrains.annotations.Nls

/**
 * What the "Test" button says.
 *
 * @property details the original text of the program, when there is any.
 * @property suggestion a path mapping to offer.
 */
internal data class TestAnswer(
    val level: Level,
    val title: @Nls String,
    val lines: List<@Nls String>,
    val details: String = "",
    val suggestion: PathMapping? = null,
) {
    /** [WARNING] is "it runs, but", [ERROR] is no result at all. */
    enum class Level { OK, WARNING, ERROR }

    companion object {
        private const val NAMED_FILES = 3

        /** [paths] is needed for a successful run. */
        fun of(result: RunResult, paths: PathCheck?): TestAnswer = when (result) {
            is RunResult.Success -> success(result, checkNotNull(paths))
            is RunResult.Failure ->
                TestAnswer(Level.ERROR, result.kind.title, listOf(result.kind.hint), result.details)
        }

        private fun success(result: RunResult.Success, paths: PathCheck): TestAnswer {
            val failed = result.failedConfigs
            val missing = paths.total > paths.found
            val title = when {
                failed.isNotEmpty() -> message("test.title.partial")
                missing && paths.found == 0 -> message("test.title.missing")
                missing -> message("test.title.partlyMissing")
                result.report.notices.any { it.file != null } -> message("test.title.unread")
                result.report.summary.errors > 0 -> message("test.title.errors")
                paths.total == 0 -> message("test.title.unchecked")
                else -> message("test.title.ok")
            }
            val lines = buildList {
                addAll(failed.map(::failedLine))
                add(message("test.violations", result.report.summary.violations))
                add(pathLine(paths))
                paths.suggestion?.let { add(suggestionLine(it)) }
                addAll(incompleteLines(result.report))
            }
            val ok = failed.isEmpty() && !missing && result.report.isComplete && paths.total > 0
            val details = failed.filter { it.details.isNotEmpty() }
                .joinToString("\n\n") { "${it.config}: ${it.details}" }
            return TestAnswer(if (ok) Level.OK else Level.WARNING, title, lines, details, paths.suggestion)
        }

        fun suggestionLine(mapping: PathMapping): String =
            message("test.suggestion", mapping.remotePath, mapping.localPath)

        private fun failedLine(failed: FailedConfig): String =
            message("test.failedConfig", failed.config, failed.kind.title, failed.kind.hint)

        private fun pathLine(paths: PathCheck): String = when {
            paths.total == 0 -> message("test.paths.none")
            paths.found == paths.total -> message("test.paths.all", paths.total)
            paths.found == 0 -> message("test.paths.nothing", paths.total)
            else -> message("test.paths.some", paths.found, paths.total)
        }

        private fun incompleteLines(report: DeptracReport): List<String> {
            val unread = report.notices.mapNotNull { it.file }.distinct()
            if (unread.isNotEmpty()) {
                val names = unread.take(NAMED_FILES).joinToString { it.substringAfterLast('/') } +
                    if (unread.size > NAMED_FILES) ", …" else ""
                return listOf(message("test.unread", unread.size, names))
            }
            val errors = report.summary.errors
            return if (errors > 0) listOf(message("test.errors", errors)) else emptyList()
        }
    }
}
