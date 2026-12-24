package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.ide.CopyProvider
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.ide.CopyPasteManager
import java.awt.datatransfer.StringSelection

/** Copy in the tree: one line for each selected row. */
internal class RowCopyProvider(private val rows: List<ViolationNode>) : CopyProvider {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun performCopy(dataContext: DataContext) {
        CopyPasteManager.getInstance().setContents(StringSelection(rows.joinToString("\n") { it.copy }))
    }

    override fun isCopyEnabled(dataContext: DataContext) = rows.isNotEmpty()

    override fun isCopyVisible(dataContext: DataContext) = true
}
