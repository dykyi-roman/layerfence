package io.github.dykyiroman.layerfence.report

/**
 * One message of a Deptrac report.
 *
 * @property file path exactly as Deptrac printed it, possibly a path inside a container.
 * @property line null when the report has no usable line number.
 * @property dependentLayer null for uncovered dependencies, and for any message whose layers cannot be told apart.
 */
data class Violation(
    val file: String,
    val line: Int?,
    val severity: Severity,
    val message: String,
    val depender: String? = null,
    val dependent: String? = null,
    val dependerLayer: String? = null,
    val dependentLayer: String? = null,
)

/** Deptrac reports skipped and uncovered dependencies as warnings. A type this plugin does not know counts as an error. */
enum class Severity { ERROR, WARNING }
