package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import javax.swing.Action
import javax.swing.JComponent

/** The original output of Deptrac and PHP, to read and to copy. */
internal class DetailsDialog(project: Project, private val details: String) : DialogWrapper(project) {
    init {
        title = message("toolwindow.details.title")
        init()
    }

    public override fun createCenterPanel(): JComponent {
        val area = JBTextArea(details)
        area.isEditable = false
        area.lineWrap = true
        area.wrapStyleWord = true
        area.caretPosition = 0
        val scroll = JBScrollPane(area)
        scroll.preferredSize = JBUI.size(700, 350)
        return scroll
    }

    override fun createActions(): Array<Action> = arrayOf(okAction)
}
