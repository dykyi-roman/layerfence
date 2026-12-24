package io.github.dykyiroman.layerfence.toolwindow

import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Summary
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.store.LocatedViolation
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStatus
import io.github.dykyiroman.layerfence.store.UnreadFile
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds

internal const val ROOT = "/work/shop"

internal val ANALYSED_AT: Instant = Instant.parse("2026-01-01T12:00:00Z")

internal fun located(
    file: String = "src/Domain/Order.php",
    line: Int? = 11,
    from: String? = "Domain",
    to: String? = "Infrastructure",
    dependent: String = "App\\Infrastructure\\Db",
    severity: Severity = Severity.ERROR,
    found: Boolean = true,
    message: String = "App\\Domain\\Order must not depend on $dependent ($from on $to)",
): LocatedViolation {
    val violation = Violation(
        file = "$ROOT/$file",
        line = line,
        severity = severity,
        message = message,
        depender = "App\\Domain\\Order",
        dependent = dependent,
        dependerLayer = from,
        dependentLayer = to,
    )
    return LocatedViolation(violation, "$ROOT/$file", found)
}

internal fun unread(file: String = "src/Domain/Invoice.php", line: Int? = 12, found: Boolean = true): UnreadFile {
    val message = if (line == null) "Syntax Error on File $ROOT/$file" else "Syntax error, unexpected '}'"
    return UnreadFile(Notice(message, "$ROOT/$file", line), "$ROOT/$file", found)
}

/** A snapshot as the store has it after a successful run. */
internal fun succeeded(
    violations: List<LocatedViolation> = emptyList(),
    unreadFiles: List<UnreadFile> = emptyList(),
    errors: Int = 0,
    counted: Int = violations.count { it.violation.severity == Severity.ERROR },
    notices: List<Notice> = emptyList(),
) = ReportSnapshot(
    status = ReportStatus.SUCCEEDED,
    report = DeptracReport(
        Summary(counted, 0, 0, 0, 0, errors),
        violations.map { it.violation },
        notices + unreadFiles.map { it.notice },
    ),
    violations = violations,
    unreadFiles = unreadFiles,
    analysedAt = ANALYSED_AT,
    duration = 3200.milliseconds,
)
