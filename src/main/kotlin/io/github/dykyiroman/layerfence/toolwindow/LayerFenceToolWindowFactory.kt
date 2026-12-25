package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

internal class LayerFenceToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun init(toolWindow: ToolWindow) {
        service<IconCleaner>()
    }

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ViolationsPanel(project)
        val content = ContentFactory.getInstance().createContent(panel, "", false)
        content.preferredFocusableComponent = panel.tree
        content.setDisposer(panel)
        toolWindow.contentManager.addContent(content)
    }
}

/**
 * The IDE remembers the icon of a tool window for ten minutes after its last use, and the icon keeps the whole
 * plugin in memory. Without this the IDE advises a restart after the plugin is turned off.
 */
@Service
internal class IconCleaner : Disposable {
    /** Comes when the plugin is turned off or updated: the tool window is gone by then. */
    override fun dispose() = IconLoader.clearCache()
}
