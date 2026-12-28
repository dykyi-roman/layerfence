package io.github.dykyiroman.layerfence.store

import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.runner.FailedConfig
import io.github.dykyiroman.layerfence.runner.RunResult
import java.time.Instant
import kotlin.time.Duration

enum class ReportStatus { NEVER_RUN, RUNNING, SUCCEEDED, FAILED }

/**
 * What is known about the project right now. While a run is going on, and after a failed one, [report] and
 * [violations] are those of the last successful run. [duration] is that of the last finished run, which
 * may be a later, failed one.
 *
 * @property analysedAt when the run behind [report] started: a file changed later may no longer match it.
 * @property unreadFiles files Deptrac could not read, so nothing is known about their violations.
 * @property failedConfigs configs of the run behind [report] that gave no result.
 * @property newSince violations that appeared after this moment are new; null while there is nothing to
 * compare with.
 */
data class ReportSnapshot(
    val status: ReportStatus = ReportStatus.NEVER_RUN,
    val report: DeptracReport? = null,
    val violations: List<LocatedViolation> = emptyList(),
    val unreadFiles: List<UnreadFile> = emptyList(),
    val analysedAt: Instant? = null,
    val failure: RunResult.Failure? = null,
    val failedConfigs: List<FailedConfig> = emptyList(),
    val duration: Duration? = null,
    val newSince: Instant? = null,
)

/**
 * @property localPath the path on this computer, with forward slashes like `VirtualFile.path`.
 * @property lineText the line as Deptrac saw it; null when it is not known, for example because the file
 * changed after the run had started.
 * @property isNew an error that was not there at [ReportSnapshot.newSince].
 */
data class LocatedViolation(
    val violation: Violation,
    val localPath: String,
    val fileFound: Boolean,
    val lineText: String? = null,
    val isNew: Boolean = false,
)

/** [localPath] is the path on this computer, [notice] has the reason and maybe the line. */
data class UnreadFile(val notice: Notice, val localPath: String, val fileFound: Boolean)
