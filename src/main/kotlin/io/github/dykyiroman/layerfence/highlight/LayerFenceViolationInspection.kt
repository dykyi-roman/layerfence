package io.github.dykyiroman.layerfence.highlight

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemDescriptorBase
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.openapi.components.service
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.PsiFile
import com.jetbrains.php.lang.psi.PhpFile
import io.github.dykyiroman.layerfence.LayerFenceBundle
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.store.ReportStore

/** Marks the violations of the last Deptrac report. It only reads the [ReportStore] and never runs anything. */
class LayerFenceViolationInspection : LocalInspectionTool() {
    override fun checkFile(file: PsiFile, manager: InspectionManager, isOnTheFly: Boolean): Array<ProblemDescriptor>? {
        // A PHP file also has an HTML tree over the same text, and it would be checked a second time.
        if (file !is PhpFile) return null
        val virtualFile = file.originalFile.virtualFile ?: return null
        val snapshot = file.project.service<ReportStore>().snapshot
        val analysedAt = snapshot.analysedAt ?: return null
        val violations = ViolationMarks.violationsOf(virtualFile, snapshot)
        if (violations.isEmpty()) return null
        val document = file.viewProvider.document ?: return null
        val marks = ViolationMarks(file, virtualFile, document, analysedAt)
        return violations.flatMap(marks::of).distinctBy { Triple(it.element, it.range, it.violation.message) }
            .map { descriptor(it, isOnTheFly) }
            .toTypedArray()
    }

    private fun descriptor(mark: Mark, isOnTheFly: Boolean): ProblemDescriptor {
        val description = description(mark.violation)
        // The tooltip is HTML, where the line break of the description would be lost.
        val tooltip = "<html>" + StringUtil.escapeXmlEntities(description).replace("\n", "<br>") + "</html>"
        // A skipped or uncovered dependency stays weak whatever level the user gives the inspection.
        val type =
            if (mark.violation.severity == Severity.WARNING) ProblemHighlightType.WEAK_WARNING
            else ProblemHighlightType.GENERIC_ERROR_OR_WARNING
        return object : ProblemDescriptorBase(
            mark.element, mark.element, description, LocalQuickFix.EMPTY_ARRAY, type, false, mark.range, true, isOnTheFly,
        ) {
            override fun getTooltipTemplate(): String = tooltip
        }
    }

    private fun description(violation: Violation): String {
        val from = violation.dependerLayer
        val to = violation.dependentLayer
        if (violation.severity == Severity.WARNING || from == null || to == null) return violation.message
        return LayerFenceBundle.message(
            "inspection.violation.description",
            from,
            to,
            violation.depender.orEmpty(),
            violation.dependent.orEmpty(),
        )
    }
}
