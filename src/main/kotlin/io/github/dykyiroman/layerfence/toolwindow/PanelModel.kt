package io.github.dykyiroman.layerfence.toolwindow

import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStatus
import java.time.Instant
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.DurationUnit

/**
 * Turns what the store knows into what the panel shows. No components and no disk access: it may run on any
 * thread.
 */
internal class PanelModel(private val projectRoot: String?, private val formatTime: (Instant) -> String) {

    /** [blocked] is why nothing can be run now, see `DeptracRunService.blockedBy`. */
    fun state(snapshot: ReportSnapshot, blocked: FailureKind?): PanelState {
        val nodes = TreeBuilder(projectRoot).build(snapshot)
        val running = snapshot.status == ReportStatus.RUNNING
        // "Not configured" and "not trusted" are over once nothing blocks a run any more.
        val failure = snapshot.failure?.takeIf {
            snapshot.status == ReportStatus.FAILED && it.kind != FailureKind.NOT_CONFIGURED && it.kind != FailureKind.NOT_TRUSTED
        }
        val details = details(snapshot, failure)
        val detailsLink = listOfNotNull(PanelLink.DETAILS.takeIf { details.isNotEmpty() })
        return PanelState(
            nodes = nodes,
            emptyText = emptyText(snapshot, blocked, failure, detailsLink),
            banners = banners(snapshot, blocked, failure, nodes.isNotEmpty(), detailsLink),
            status = if (running) running(snapshot) else status(snapshot),
            details = details,
            expandByDefault = snapshot.violations.size <= EXPAND_LIMIT,
        )
    }

    private fun emptyText(
        snapshot: ReportSnapshot,
        blocked: FailureKind?,
        failure: RunResult.Failure?,
        detailsLink: List<PanelLink>,
    ): EmptyText {
        if (blocked != null) {
            val links = listOfNotNull(PanelLink.CONFIGURE.takeIf { blocked == FailureKind.NOT_CONFIGURED })
            return EmptyText(listOf(blocked.title + ".", blocked.hint), links)
        }
        if (snapshot.status == ReportStatus.RUNNING) return EmptyText(listOf(message("toolwindow.checking")))

        val report = snapshot.report
        val analysedAt = snapshot.analysedAt
        if (report == null || analysedAt == null) {
            return if (failure == null) {
                EmptyText(listOf(message("toolwindow.notRun")), listOf(PanelLink.RUN))
            } else {
                val links = listOf(PanelLink.CONFIGURE) + detailsLink
                EmptyText(listOf(failure.kind.title + ".", failure.kind.hint), links)
            }
        }
        return when {
            !report.isComplete -> EmptyText(
                listOf(
                    message("toolwindow.errors", report.summary.errors),
                    message("toolwindow.errors.cause"),
                    message("toolwindow.errors.hint"),
                ),
                detailsLink,
            )

            // The banner above already says that this is old.
            failure != null -> EmptyText(listOf(message("toolwindow.clean.old", formatTime(analysedAt))))

            else -> {
                val first = message(
                    if (snapshot.failedConfigs.isEmpty()) "toolwindow.clean" else "toolwindow.clean.partial",
                )
                val duration = snapshot.duration?.takeIf { snapshot.status == ReportStatus.SUCCEEDED }
                val second = if (duration == null) {
                    message("toolwindow.clean.checked", formatTime(analysedAt))
                } else {
                    message("toolwindow.clean.took", formatTime(analysedAt), format(duration))
                }
                EmptyText(listOf(first, second), listOf(PanelLink.RUN))
            }
        }
    }

    private fun banners(
        snapshot: ReportSnapshot,
        blocked: FailureKind?,
        failure: RunResult.Failure?,
        hasRows: Boolean,
        detailsLink: List<PanelLink>,
    ): List<Banner> {
        val report = snapshot.report ?: return emptyList()
        val analysedAt = snapshot.analysedAt ?: return emptyList()
        val banners = mutableListOf<Banner>()
        // Without rows the middle of the panel says why nothing can be run.
        if (blocked != null && hasRows) {
            val links = listOfNotNull(PanelLink.CONFIGURE.takeIf { blocked == FailureKind.NOT_CONFIGURED })
            banners += Banner(true, message("toolwindow.banner.failed", blocked.title, formatTime(analysedAt)), links)
        } else if (blocked == null && failure != null) {
            banners += Banner(
                true,
                message("toolwindow.banner.failed", failure.kind.title, formatTime(analysedAt)),
                listOf(PanelLink.CONFIGURE) + detailsLink,
            )
        }
        if (snapshot.failedConfigs.isNotEmpty()) {
            // With a single run a failure is the failure of everything, so every config here has a name.
            val text = snapshot.failedConfigs.joinToString(" ") {
                message("toolwindow.banner.failedConfig", it.config, it.kind.title)
            }
            banners += Banner(false, text, detailsLink)
        }
        if (hasRows && report.summary.errors > 0 && snapshot.unreadFiles.isEmpty()) {
            banners += Banner(false, message("toolwindow.banner.errors", report.summary.errors), detailsLink)
        }
        return banners
    }

    private fun running(snapshot: ReportSnapshot): String {
        val checking = message("toolwindow.checking")
        return if (snapshot.report == null) checking else "$checking · ${counts(snapshot)}"
    }

    private fun status(snapshot: ReportSnapshot): String {
        val report = snapshot.report ?: return ""
        val analysedAt = snapshot.analysedAt ?: return ""
        val parts = mutableListOf(counts(snapshot), message("toolwindow.status.checked", formatTime(analysedAt)))
        // After a failed run the duration is that of the failed one.
        snapshot.duration?.takeIf { snapshot.status == ReportStatus.SUCCEEDED }
            ?.let { parts += message("toolwindow.status.took", format(it)) }
        val listed = snapshot.violations.count { it.violation.severity == Severity.ERROR }
        val counted = report.summary.violations
        // Only a larger number of Deptrac can come from the same violation being found twice.
        if (counted > listed) parts += message("toolwindow.status.repeated", counted, listed)
        if (counted < listed) parts += message("toolwindow.status.counted", counted, listed)
        return parts.joinToString(" · ")
    }

    private fun counts(snapshot: ReportSnapshot): String {
        val (errors, warnings) = snapshot.violations.partition { it.violation.severity == Severity.ERROR }
        val violations =
            if (errors.isEmpty()) {
                message("toolwindow.status.none")
            } else {
                message("toolwindow.status.violations", errors.size, errors.distinctBy { it.localPath }.size)
            }
        val new = errors.count { it.isNew }
        return listOfNotNull(
            violations,
            if (new == 0) null else message("toolwindow.new.count", new),
            if (warnings.isEmpty()) null else message("toolwindow.status.warnings", warnings.size),
        ).joinToString(" · ")
    }

    /** What Deptrac and PHP printed: of the failed run, of the failed configs and around the report. */
    private fun details(snapshot: ReportSnapshot, failure: RunResult.Failure?): String {
        val blocks = mutableListOf<String>()
        failure?.details?.trim()?.takeIf { it.isNotEmpty() }?.let { blocks += it }
        snapshot.failedConfigs.filter { it.details.isNotBlank() }.forEach {
            blocks += "${it.config}:\n${it.details.trim()}"
        }
        val notices = snapshot.report?.notices.orEmpty().filter { it.file == null }
        if (notices.isNotEmpty()) blocks += notices.joinToString("\n") { it.message }
        return blocks.joinToString("\n\n")
    }

    private fun format(duration: Duration): String {
        val seconds = duration.toDouble(DurationUnit.SECONDS)
        if (seconds < 60) return message("toolwindow.seconds", String.format(Locale.US, "%.1f", seconds))
        val whole = duration.inWholeSeconds
        return message("toolwindow.minutes", whole / 60, whole % 60)
    }

    private companion object {
        const val EXPAND_LIMIT = 50
    }
}
