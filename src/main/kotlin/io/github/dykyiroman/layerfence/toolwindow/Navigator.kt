package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.pom.Navigatable

/** Opens the place a row of the tree stands for. */
internal class Navigator(private val project: Project) {
    fun navigatable(target: Target): Navigatable = object : Navigatable {
        override fun navigate(requestFocus: Boolean) = open(target, requestFocus)

        override fun canNavigate() = true

        override fun canNavigateToSource() = true
    }

    /** The file is looked for in the background; a file that is gone by now opens nothing. */
    fun open(target: Target, requestFocus: Boolean) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val file = LocalFileSystem.getInstance().refreshAndFindFileByPath(target.path) ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater(
                { descriptor(file, target).navigate(requestFocus) },
                project.disposed,
            )
        }
    }

    private fun descriptor(file: VirtualFile, target: Target): OpenFileDescriptor {
        val document = FileDocumentManager.getInstance().getDocument(file)
        if (target.line == null || document == null) return OpenFileDescriptor(project, file)

        val text = document.immutableCharSequence
        val lines = (0 until document.lineCount).map {
            text.subSequence(document.getLineStartOffset(it), document.getLineEndOffset(it))
        }
        val line = LineFinder.find(lines, target.line, target.lineText)
        val indent = if (line < document.lineCount) {
            document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
                .indexOfFirst { !it.isWhitespace() }
        } else {
            -1
        }
        return OpenFileDescriptor(project, file, line, indent.coerceAtLeast(0))
    }
}
