package io.github.dykyiroman.layerfence.highlight

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInsight.multiverse.anyContext
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory
import com.intellij.testFramework.fixtures.TempDirTestFixture
import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.Samples
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Summary
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.report.parsed
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.PathMapper
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.store.ReportStore
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

private const val DB = "App\\Infrastructure\\Db"

/** Files are on disk, because the store reads the reported lines from there. */
class LayerFenceViolationInspectionTest : BasePlatformTestCase() {
    private lateinit var contentRoot: VirtualFile
    private val store get() = project.service<ReportStore>()

    override fun createTempDirTestFixture(): TempDirTestFixture =
        IdeaTestFixtureFactory.getFixtureFactory().createTempDirTestFixture()

    override fun setUp() {
        super.setUp()
        myFixture.enableInspections(LayerFenceViolationInspection::class.java)
        // The IDE inspects only files that belong to the project.
        contentRoot = myFixture.tempDirFixture.findOrCreateDir("src")
        PsiTestUtil.addContentRoot(module, contentRoot)
    }

    override fun tearDown() {
        try {
            PsiTestUtil.removeContentEntry(module, contentRoot)
        } finally {
            super.tearDown()
        }
    }

    fun testShortName() {
        val file = php("use $DB;", "function f() { new Db(); }")

        analyse(violation(file, 4))

        assertEquals(listOf("Db" to 4), marks(file))
        val info = highlights().single()
        assertEquals(HighlightSeverity.WARNING, info.severity)
        assertEquals("Domain must not depend on Infrastructure\nApp\\Domain\\Order \u2192 $DB", info.description)
        assertTrue(info.toolTip!!, info.toolTip!!.contains("Infrastructure<br"))
    }

    fun testAlias() {
        val file = php("use $DB as Storage;", "class Db {}", "function f(Storage \$s) { new Db(); }")

        analyse(violation(file, 5))

        assertEquals(listOf("Storage" to 5), marks(file))
    }

    fun testFullyQualifiedAndRelativeNames() {
        val file = php("use App\\Infrastructure;", "new \\$DB(new Infrastructure\\Db(), new Other());")

        analyse(violation(file, 4))

        assertEquals(listOf("\\$DB" to 4, "Infrastructure\\Db" to 4), marks(file))
    }

    fun testTypesAttributesPhpDocAndStaticAccess() {
        val file = php(
            "use $DB;",
            "#[Db]",
            "class Order extends Db {",
            "    /** @var Db|null */",
            "    private ?Db \$db;",
            "    public function f(): Db { Db::connect(); return Db::NAME; }",
            "}",
        )

        analyse(*(4..8).map { violation(file, it) }.toTypedArray())

        assertEquals(listOf("Db" to 4, "Db" to 5, "Db" to 6, "Db" to 7, "Db" to 8, "Db" to 8, "Db" to 8), marks(file))
    }

    fun testUseLineAndArrayInPhpDoc() {
        val file = php("use $DB;", "/** @param Db[] \$all */", "function f(array \$all) {}")

        analyse(violation(file, 3), violation(file, 4))

        assertEquals(listOf(DB to 3, "Db" to 4), marks(file).map { it.first.removeSuffix("[]") to it.second })
    }

    /** One file as both versions of Deptrac reported it: the lines are different, the marks are not. */
    fun testNamesInPhpDocByTheLinesEachVersionReports() {
        val lines = javaClass.getResource("/project/src/Domain/Report.php")!!.readText().trimEnd().lines()
        val file = php(*lines.toTypedArray(), head = "")

        for (version in listOf("2.0.7", "4.7.3")) {
            val violations = parsed(Samples.load(version, "project").stdout).violations.map { it.copy(file = file.path) }
            analyse(*violations.toTypedArray())

            assertEquals(version, listOf(10, 11, 18, 22, 28, 29, 35, 41, 43).map { "StockGateway" to it }, marks(file))
        }
    }

    fun testNamesInMultilinePhpDoc() {
        val file = php(
            "use $DB;",
            "use App\\Infrastructure\\Mail as Post;",
            "/**",
            " * @param Db[] \$a",
            " * @param Post<int> \$b",
            " * @return ?Db|Post|null",
            " * @var list<Post> \$c",
            " */",
            "function f(\$a, \$b) {}",
        )
        val mail = "App\\Infrastructure\\Mail"

        val expected = listOf("Db" to 6, "Post" to 7, "Db" to 8, "Post" to 8, "Post" to 9)

        for (line in listOf(5, 11)) {
            analyse(violation(file, line), violation(file, line, mail))
            assertEquals("reported on line $line", expected, marks(file))
        }
    }

    fun testANameInPhpDocIsFoundAgainAfterAnEdit() {
        val file = php("/**", " * @return \\$DB", " */", "function f() {}", "/** Other */", "function g() {}")
        analyse(violation(file, 6))

        insertLine(2, "new \\App\\Other();")
        assertEquals(listOf("\\$DB" to 5), marks(file))

        replace(" * @return \\$DB", " * @return int")
        assertEquals(emptyList<Pair<String, Int>>(), marks(file))
    }

    fun testANameInPhpDocOfOtherCodeIsLeftAlone() {
        val file = php("/** @return \\$DB */", "function f() {}", "function g() {}")

        analyse(violation(file, 5))

        assertEquals(listOf("function g() {}" to 5), marks(file))
    }

    fun testTwoViolationsInOneLine() {
        val file = php("new \\$DB(new \\App\\Infrastructure\\Mail());")

        analyse(violation(file, 3), violation(file, 3, "App\\Infrastructure\\Mail"))

        assertEquals(listOf("\\$DB" to 3, "\\App\\Infrastructure\\Mail" to 3), marks(file))
    }

    fun testSameClassTwiceReportedKeepsBothMessages() {
        val file = php("new \\$DB();")

        analyse(violation(file, 3), violation(file, 3, from = "Core"))

        assertEquals(2, highlights().also { marks(file) }.size)
        assertEquals(
            setOf("Domain", "Core"),
            highlights().map { it.description.substringBefore(' ') }.toSet(),
        )
    }

    fun testWholeLineWhenTheNameIsNotThere() {
        val file = php("class Order extends Parcel {", "}")

        analyse(violation(file, 3), violation(file, 90))

        assertEquals(listOf("class Order extends Parcel {" to 3), marks(file))
    }

    fun testNoLineAndUnknownMessage() {
        val file = php("    f();  ")

        analyse(violation(file, null), Violation(file.path, 3, Severity.ERROR, "Something new"))

        assertEquals(listOf("f();" to 3), marks(file))
        assertEquals("Something new", highlights().single().description)
    }

    fun testSkippedViolationIsWeaker() {
        val file = php("new \\$DB();")
        val message = "App\\Domain\\Order should not depend on $DB (Domain on Infrastructure)"

        analyse(violation(file, 3).copy(severity = Severity.WARNING, message = message))

        val info = highlights().single()
        assertEquals(HighlightSeverity.WEAK_WARNING, info.severity)
        assertEquals(message, info.description)
    }

    fun testSuppression() {
        val file = php("/** @noinspection LayerFenceViolation */", "new \\$DB();", "", "new \\$DB();")

        analyse(violation(file, 4), violation(file, 6))

        assertEquals(listOf("\\$DB" to 6), marks(file))
    }

    fun testFileWithoutViolationsIsClean() {
        val other = php("new \\$DB();", name = "Other.php")
        val file = php("new \\$DB();")

        analyse(violation(other, 3))

        assertEquals(emptyList<Pair<String, Int>>(), marks(file))
    }

    fun testLineInsertedAboveMovesTheMark() {
        val file = php("new \\$DB();", "new \\App\\Allowed();")
        analyse(violation(file, 3))
        assertEquals(listOf("\\$DB" to 3), marks(file))

        insertLine(2, "new \\App\\Other();")

        assertEquals(listOf("\\$DB" to 4), marks(file))
    }

    fun testLineInsertedAboveWithTheSameTextTwiceGivesNoWrongMark() {
        val file = php("x();", "new \\$DB();", "y();", "new \\$DB();")
        analyse(violation(file, 4))

        insertLine(2, "z();")

        assertEquals(emptyList<Pair<String, Int>>(), marks(file))
    }

    fun testLineInsertedAboveHidesAMarkWithoutAName() {
        val file = php("class Order extends Parcel {", "}")
        analyse(violation(file, 3))

        insertLine(2, "// new")

        assertEquals(emptyList<Pair<String, Int>>(), marks(file))
    }

    fun testChangedUseGivesNoMark() {
        val file = php("use $DB;", "new Db();")
        analyse(violation(file, 4))

        replace("use $DB;", "use App\\Domain\\Db;")

        assertEquals(emptyList<Pair<String, Int>>(), marks(file))
    }

    fun testFileChangedOnDiskAfterTheAnalysisStarted() {
        val file = php("new \\$DB();")
        val startedAt = Instant.now().minusSeconds(60)
        Files.writeString(Path.of(file.path), "<?php\n// edited\nnew \\$DB();\n")
        reload(file)

        analyse(violation(file, 3), startedAt = startedAt)

        assertEquals(emptyList<Pair<String, Int>>(), marks(file))
    }

    fun testFileSavedAfterTheReportWasRead() {
        val file = php("class Order extends Parcel {", "}", "new \\$DB();")
        analyse(violation(file, 3), violation(file, 5))

        replace("}", "}\n// more")
        WriteCommandAction.runWriteCommandAction(project) {
            FileDocumentManager.getInstance().saveDocument(myFixture.editor.document)
        }

        assertEquals(listOf("\\$DB" to 6), marks(file))
    }

    fun testProjectOpenedThroughASymbolicLink() {
        val real = Files.createTempDirectory("layerfence-real").toRealPath()
        val link = real.resolveSibling("${real.fileName}-link")
        try {
            Files.writeString(real.resolve("Linked.php"), "<?php\nnew \\$DB();\n")
            age(real.resolve("Linked.php"))
            Files.createSymbolicLink(link, real)
            VfsRootAccess.allowRootAccess(testRootDisposable, real.toString(), link.toString())
            val linked = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(link)!!
            PsiTestUtil.addContentRoot(module, linked)
            val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(link.resolve("Linked.php"))!!
            assertTrue(file.path.contains("-link/"))

            analyse(Violation(real.resolve("Linked.php").toString(), 2, Severity.ERROR, "m", dependent = DB))

            assertEquals(listOf("\\$DB" to 2), marks(file))
            PsiTestUtil.removeContentEntry(module, linked)
        } finally {
            Files.deleteIfExists(link)
            Files.deleteIfExists(real.resolve("Linked.php"))
            Files.deleteIfExists(real)
        }
    }

    /** A folder typed by hand in the settings, on a system that takes any letter case. */
    fun testPathInAnotherLetterCase() {
        if (SystemInfo.isFileSystemCaseSensitive) return
        val file = php("new \\$DB();")

        analyse(violation(file, 3).copy(file = file.path.uppercase()))

        assertEquals(listOf("\\$DB" to 3), marks(file))
    }

    fun testNewReportUpdatesTheOpenFile() {
        val file = php("new \\$DB();")
        analyse(violation(file, 3))
        assertEquals(listOf("\\$DB" to 3), marks(file))

        analyse()

        assertEquals(emptyList<Pair<String, Int>>(), openHighlights())
    }

    fun testFailedRunKeepsTheMarks() {
        val file = php("new \\$DB();")
        analyse(violation(file, 3))
        assertEquals(listOf("\\$DB" to 3), marks(file))

        store.started()
        store.failed(RunResult.Failure(FailureKind.TIMEOUT, ""), 1.seconds)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(listOf("\\$DB" to 3), marks(file))
    }

    fun testOnlyANewReportRestartsTheAnalysis() {
        php("new \\$DB();")
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        fun checked() = daemon.fileStatusMap.allDirtyScopesAreNull(myFixture.editor.document, anyContext())

        analyse()
        myFixture.doHighlighting()
        assertTrue(checked())

        store.started()
        store.failed(RunResult.Failure(FailureKind.TIMEOUT, ""), 1.seconds)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertTrue(checked())

        analyse()
        assertFalse(checked())
    }

    /** A PHP file last saved an hour ago. Its first code line is line 3, unless it brings its own [head]. */
    private fun php(
        vararg lines: String,
        name: String = "Order.php",
        head: String = "<?php\nnamespace App\\Domain;\n",
    ): VirtualFile {
        val text = head + lines.joinToString("\n") + "\n"
        val file = myFixture.addFileToProject("src/$name", text).virtualFile
        // Opening through the fixture writes the file again, so its time is set afterwards.
        myFixture.configureFromExistingVirtualFile(file)
        FileDocumentManager.getInstance().saveAllDocuments()
        age(Path.of(file.path))
        reload(file)
        return file
    }

    private fun reload(file: VirtualFile) {
        VfsUtil.markDirtyAndRefresh(false, false, false, file)
        PsiDocumentManager.getInstance(project).commitAllDocuments()
    }

    private fun age(path: Path) {
        Files.setLastModifiedTime(path, FileTime.from(Instant.now().minusSeconds(3600)))
    }

    private fun violation(file: VirtualFile, line: Int?, dependent: String = DB, from: String = "Domain") = Violation(
        file.path,
        line,
        Severity.ERROR,
        "App\\Domain\\Order must not depend on $dependent ($from on Infrastructure)",
        "App\\Domain\\Order",
        dependent,
        from,
        "Infrastructure",
    )

    /** Puts a report into the store, as a run that started at [startedAt] would. */
    private fun analyse(vararg violations: Violation, startedAt: Instant = Instant.now().minusSeconds(1800)) {
        val report = DeptracReport(Summary(violations.size, 0, 0, 0, 0, 0), violations.toList(), emptyList())
        ApplicationManager.getApplication().executeOnPooledThread {
            store.succeeded(RunResult.Success(report, emptyList()), PathMapper(emptyList()), Path.of("/"), startedAt, 1.seconds)
        }.get()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }

    private fun highlights(): List<HighlightInfo> =
        myFixture.doHighlighting().filter { it.inspectionToolId == "LayerFenceViolation" }

    private fun marked(infos: List<HighlightInfo>) = infos.sortedBy { it.startOffset }.map {
        val document = myFixture.editor.document
        document.text.substring(it.startOffset, it.endOffset) to document.getLineNumber(it.startOffset) + 1
    }

    /** The marked texts with their lines, as the editor shows [file]. */
    private fun marks(file: VirtualFile): List<Pair<String, Int>> {
        myFixture.openFileInEditor(file)
        return marked(highlights())
    }

    private fun openHighlights() = marked(highlights())

    private fun insertLine(line: Int, text: String) = WriteCommandAction.runWriteCommandAction(project) {
        val document = myFixture.editor.document
        document.insertString(document.getLineStartOffset(line), "$text\n")
    }

    private fun replace(old: String, new: String) = WriteCommandAction.runWriteCommandAction(project) {
        val document = myFixture.editor.document
        val start = document.text.indexOf(old)
        document.replaceString(start, start + old.length, new)
    }
}
