package io.github.dykyiroman.layerfence.runner

import io.github.dykyiroman.layerfence.report.DeptracReport

sealed interface RunResult {
    /** At least one config gave a report. [failedConfigs] lists the ones that did not. */
    data class Success(val report: DeptracReport, val failedConfigs: List<FailedConfig> = emptyList()) : RunResult

    /** [details] is the original text of the program, when there is any. */
    data class Failure(val kind: FailureKind, val details: String = "") : RunResult
}

/** [config] is empty for the run without `--config-file`. */
data class FailedConfig(val config: String, val kind: FailureKind, val details: String)
