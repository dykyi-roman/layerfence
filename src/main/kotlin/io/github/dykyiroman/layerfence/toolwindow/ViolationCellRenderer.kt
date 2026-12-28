package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.SimpleTextAttributes
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode

internal class ViolationCellRenderer : ColoredTreeCellRenderer() {
    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean,
    ) {
        val node = (value as? DefaultMutableTreeNode)?.userObject as? ViolationNode ?: return
        icon = when (node.kind) {
            NodeKind.UNREAD_GROUP, NodeKind.UNREAD_FILE -> AllIcons.General.Warning
            NodeKind.FILE -> FileTypeManager.getInstance().getFileTypeByFileName(node.text).icon
            NodeKind.VIOLATION -> if (node.dimmed) AllIcons.General.Information else AllIcons.General.Error
            NodeKind.LAYER_GROUP, NodeKind.OTHER_GROUP -> null
        }
        val main = when {
            node.dimmed -> SimpleTextAttributes.GRAYED_ATTRIBUTES
            node.isNew -> SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES
            else -> SimpleTextAttributes.REGULAR_ATTRIBUTES
        }
        append(node.text, main)
        val grey = listOfNotNull(node.count?.toString(), node.grey.ifEmpty { null }).joinToString(" · ")
        if (grey.isNotEmpty()) append("  $grey", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        toolTipText = node.tooltip
    }
}
