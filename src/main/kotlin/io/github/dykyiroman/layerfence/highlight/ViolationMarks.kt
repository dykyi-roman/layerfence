package io.github.dykyiroman.layerfence.highlight

import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.containers.CollectionFactory
import com.jetbrains.php.lang.documentation.phpdoc.psi.PhpDocComment
import com.jetbrains.php.lang.documentation.phpdoc.psi.PhpDocType
import com.jetbrains.php.lang.psi.elements.ClassReference
import com.jetbrains.php.lang.psi.elements.PhpReference
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.store.LocatedViolation
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import java.time.Instant

/** What to mark for one violation: [range] is inside [element]. */
internal data class Mark(val element: PsiElement, val range: TextRange, val violation: Violation)

/**
 * Puts the violations of the last report onto the current text of a file. The text may differ from the one
 * Deptrac read, and a wrong mark is worse than a missing one, so in a changed file a violation is marked only
 * where both its line and the forbidden class name are found again.
 */
internal class ViolationMarks(
    private val file: PsiFile,
    private val virtualFile: VirtualFile,
    private val document: Document,
    private val analysedAt: Instant,
) {
    private val lines by lazy { (0 until document.lineCount).map(::lineText) }

    /** Class names in code and attributes, and type names in PHPDoc, which are mostly references of their own kind. */
    private val names by lazy {
        PsiTreeUtil.findChildrenOfAnyType(file, ClassReference::class.java, PhpDocType::class.java).map { it as PhpReference }
    }

    private val namesByLine by lazy { names.groupBy(::lineOf) }

    /**
     * Names in PHPDoc by the lines Deptrac reports for them, which are not those of the names themselves:
     * Deptrac 2 gives the first line of the comment, Deptrac 4 the first line of the code under it.
     */
    private val docNamesByLine by lazy {
        names.groupBy { PsiTreeUtil.getParentOfType(it, PhpDocComment::class.java) }
            .flatMap { (comment, inside) ->
                val code = comment?.let { PsiTreeUtil.skipWhitespacesAndCommentsForward(it) }
                listOfNotNull(comment, code).map(::lineOf).distinct().map { line -> line to inside }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, found) -> found.flatten() }
    }

    private val unchanged = !FileDocumentManager.getInstance().isDocumentUnsaved(document) &&
        Instant.ofEpochMilli(virtualFile.timeStamp) < analysedAt

    fun of(located: LocatedViolation): List<Mark> {
        val violation = located.violation
        val reported = (violation.line ?: return emptyList()) - 1
        // Deptrac's reading of the file keeps the byte order mark, the document does not.
        val expected = located.lineText?.removePrefix("\uFEFF") ?: return emptyList()
        val sameText = lines.getOrNull(reported) == expected

        val line = when {
            unchanged || sameText -> reported.takeIf { it in lines.indices }
            else -> lines.indices.singleOrNull { lines[it] == expected }
        } ?: return emptyList()

        val names = listOf(namesByLine, docNamesByLine)
            .map { found -> found[line].orEmpty().filter { names(it, violation.dependent) } }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        if (names.isNotEmpty()) return names.map { Mark(it, nameRange(it), violation) }
        return if (unchanged && sameText) listOfNotNull(wholeLine(line, violation)) else emptyList()
    }

    /** Without what follows the name in PHPDoc, such as `[]` or `<int>`. */
    private fun nameRange(reference: PhpReference): TextRange {
        val length = reference.text.indexOfAny(charArrayOf('[', '<', '{'))
        return TextRange(0, if (length > 0) length else reference.textLength)
    }

    private fun names(reference: PhpReference, dependent: String?): Boolean {
        if (dependent == null) return false
        val names = if (reference is PhpDocType) docNames(reference) else listOfNotNull(reference.fqn)
        return names.any { it.trimStart('\\').equals(dependent.trimStart('\\'), ignoreCase = true) }
    }

    /**
     * The `fqn` of a PHPDoc type ignores `use`, its type does not. The type of `list<Foo>` is `Foo[]`, but the
     * name written there is `list`: the brackets are dropped only when the name itself carries them.
     */
    private fun docNames(type: PhpDocType): Collection<String> {
        val written = type.text.substringBefore('<').substringBefore('{')
        return if (written.endsWith("[]")) type.type.types.map { it.substringBefore('[') } else type.type.types
    }

    private fun lineOf(element: PsiElement): Int = document.getLineNumber(element.textRange.startOffset)

    private fun lineText(line: Int): String = document.charsSequence
        .subSequence(document.getLineStartOffset(line), document.getLineEndOffset(line))
        .toString()

    /** The line without its indent, held by the closest element around it, so that suppression comments work. */
    private fun wholeLine(line: Int, violation: Violation): Mark? {
        val text = lines[line]
        if (text.isBlank()) return null
        val lineStart = document.getLineStartOffset(line)
        val range = TextRange(lineStart + text.indexOfFirst { !it.isWhitespace() }, lineStart + text.trimEnd().length)
        var element = file.findElementAt(range.startOffset) ?: return null
        while (!element.textRange.contains(range)) element = element.parent ?: return null
        return Mark(element, range.shiftLeft(element.textRange.startOffset), violation)
    }

    companion object {
        /** The violations of [snapshot] that belong to [virtualFile], also when it is opened through a link. */
        fun violationsOf(virtualFile: VirtualFile, snapshot: ReportSnapshot): List<LocatedViolation> {
            // Letter case counts only where the file system tells it apart: a folder typed in the settings may differ.
            val paths = CollectionFactory.createFilePathSet(listOfNotNull(virtualFile.path, virtualFile.canonicalPath))
            return snapshot.violations.filter { it.localPath in paths }
        }
    }
}
