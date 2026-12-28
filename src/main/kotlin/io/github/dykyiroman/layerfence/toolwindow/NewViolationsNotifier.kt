package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.util.text.StringUtil.escapeXmlEntities
import com.intellij.openapi.wm.IdeFrame
import com.intellij.openapi.wm.ToolWindowManager
import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.setup.MessageSlot
import io.github.dykyiroman.layerfence.store.LocatedViolation
import io.github.dykyiroman.layerfence.store.ReportListener
import io.github.dykyiroman.layerfence.store.ReportStatus
import io.github.dykyiroman.layerfence.store.ReportStore
import java.awt.KeyboardFocusManager
import java.time.Instant

/**
 * Says that new violations have appeared which are not on the screen, so that nobody has to keep the panel or
 * the file open while git or another program changes the code. UI thread only.
 */
@Service(Service.Level.PROJECT)
internal class NewViolationsNotifier(private val project: Project) : Disposable {
    private val slot = MessageSlot(project, "LayerFence.NewViolations")

    /** For every message of Deptrac, the files of the new violations with it that have been spoken of or seen. */
    private val told = HashMap<String, List<String>>()

    /** Those of them that the last balloon is about. It goes when none of these is left. */
    private var shown = emptySet<String>()
    private var since: Instant? = null

    // Not only the main window: an editor tab and the panel can be in windows of their own.
    internal var isWindowActive: () -> Boolean = {
        generateSequence(KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow) { it.owner }
            .any { it is IdeFrame && it.project == project }
    }
    internal var isPanelVisible: () -> Boolean =
        { ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)?.isVisible == true }

    fun reportChanged() {
        val snapshot = project.service<ReportStore>().snapshot
        // Before the status: "Mark All as Seen" can come during a run.
        if (snapshot.newSince != since) {
            since = snapshot.newSince
            told.clear()
            slot.takeBack()
        }
        if (snapshot.status != ReportStatus.SUCCEEDED) return

        val new = snapshot.violations.filter { it.isNew }
        val now = new.groupBy({ it.violation.message }, { it.localPath })
        val hidden = notOnScreen(new)
        val news = hidden.map { it.violation.message }.any { now.getValue(it).size > told[it].orEmpty().size }

        // What was fixed is news when it comes back. But it may only be out of sight: a config has failed, or its
        // own file could not be read. Other unread files say nothing about it, and some projects always have one.
        if (snapshot.failedConfigs.isEmpty()) {
            val unread = snapshot.unreadFiles.mapTo(HashSet()) { it.localPath }
            told.values.removeIf { files -> files.none { it in unread } }
        }
        told += now

        if (news) show(hidden) else if (shown.none { it in told }) slot.takeBack()
    }

    private fun notOnScreen(violations: List<LocatedViolation>): List<LocatedViolation> {
        if (violations.isEmpty() || !isWindowActive()) return violations
        if (isPanelVisible()) return emptyList()
        val open = FileEditorManager.getInstance(project).selectedFiles
        return violations.filter { violation -> open.none { FileUtil.pathsEqual(it.path, violation.localPath) } }
    }

    private fun show(violations: List<LocatedViolation>) {
        shown = violations.mapTo(HashSet()) { it.violation.message }
        val names = violations.map { it.localPath.substringAfterLast('/') }.distinct()
        val listed = names.take(NAMES).joinToString { escapeXmlEntities(it) }
        val content =
            if (names.size > NAMES) message("notification.new.more", listed, names.size - NAMES) else listed
        slot.show(
            message("notification.new.title", violations.size),
            content,
            NotificationType.WARNING,
            message("notification.new.show"),
            ::openPanel,
        )
    }

    private fun openPanel() {
        val window = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
        // The panel is made when the window is shown for the first time.
        window.activate {
            window.contentManager.contents.mapNotNull { it.component as? ViolationsPanel }.firstOrNull()?.showNew(shown)
        }
    }

    override fun dispose() = slot.dispose()

    private companion object {
        const val NAMES = 3
    }
}

internal class NewViolationsListener(private val project: Project) : ReportListener {
    override fun reportChanged() = project.service<NewViolationsNotifier>().reportChanged()
}
