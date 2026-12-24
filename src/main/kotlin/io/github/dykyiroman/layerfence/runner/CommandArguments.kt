package io.github.dykyiroman.layerfence.runner

import com.intellij.util.execution.ParametersListUtil

/** Turns the configured command into the argument list of one Deptrac run. No shell is involved. */
internal object CommandArguments {
    /** Splits at spaces, keeping quoted parts together. Nothing is expanded or interpreted. */
    fun split(command: String): List<String> = ParametersListUtil.parse(command.trim(), false, true)

    /** One entry per run; null stands for a run without `--config-file`. */
    fun configRuns(configFiles: List<String>): List<String?> =
        configFiles.map { it.trim() }.filter { it.isNotEmpty() }.distinct().ifEmpty { listOf(null) }

    /**
     * Deptrac 2 reads `--config-file` only when it stands before every option of `analyse`. Otherwise it checks
     * against the default `deptrac.yaml` without a word, so the config goes right after `analyse`.
     */
    fun forRun(command: List<String>, configFile: String?, reportSkipped: Boolean): List<String> {
        val analyse = command.indexOfLast { it == "analyse" || it == "analyze" }
        val ownOptions =
            if (analyse >= 0) command.drop(analyse + 1) else command.takeLastWhile { it.startsWith("-") }

        return buildList {
            addAll(command.dropLast(ownOptions.size))
            if (analyse < 0) add("analyse")
            if (configFile != null) add("--config-file=$configFile")
            addAll(ownOptions)
            add("--formatter=json")
            add("--no-progress")
            if (reportSkipped) add("--report-skipped")
        }
    }
}
