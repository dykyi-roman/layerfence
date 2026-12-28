package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.ide.ActivityTracker
import com.intellij.ide.DataManager
import com.intellij.ide.impl.HeadlessDataManager
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.components.service
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.wm.ToolWindowEP
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.speedSearch.SpeedSearchSupply
import com.intellij.util.ui.UIUtil
import io.github.dykyiroman.layerfence.analysis.RunReason
import io.github.dykyiroman.layerfence.store.ReportStatus
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.KeyStroke
import javax.swing.tree.TreePath
import kotlin.time.measureTime

class ViolationsPanelTest : PanelTestCase() {
    private val order = "src/Domain/Order.php"

    private fun action(id: String) = ActionManager.getInstance().getAction(id)

    private fun event(id: String): AnActionEvent {
        val context = SimpleDataContext.getProjectContext(project)
        return AnActionEvent.createEvent(action(id), context, null, ActionPlaces.MAIN_MENU, ActionUiKind.NONE, null)
    }

    private fun isEnabled(id: String): Boolean = event(id).also { action(id).update(it) }.presentation.isEnabled

    override fun setUp() {
        super.setUp()
        // Without this tests answer for the data of a component themselves and never ask the panel.
        HeadlessDataManager.fallbackToProductionDataManager(testRootDisposable)
    }

    /** The IDE would hold the icon for ten more minutes, and with it the plugin that was turned off. */
    fun testTheIconIsForgottenWithThePlugin() {
        IconLoader.activate()
        try {
            val icon = IconLoader.getIcon("/icons/layerfence.svg", javaClass.classLoader)
            val disabled = IconLoader.getDisabledIcon(icon)
            assertSame(disabled, IconLoader.getDisabledIcon(icon))

            Disposer.dispose(service<IconCleaner>())

            assertNotSame(disabled, IconLoader.getDisabledIcon(icon))
        } finally {
            IconLoader.deactivate()
        }
    }

    fun testTheToolWindowAndTheActionsAreRegistered() {
        val window = ExtensionPointName<ToolWindowEP>("com.intellij.toolWindow").extensionList
            .single { it.id == "LayerFence" }
        assertEquals("bottom", window.anchor)
        assertEquals(LayerFenceToolWindowFactory::class.java.name, window.factoryClass)
        assertNotNull(IconLoader.findIcon(window.icon!!, javaClass.classLoader))

        val group = action("LayerFence") as DefaultActionGroup
        val manager = ActionManager.getInstance()
        assertEquals(
            listOf("LayerFence.Run", "LayerFence.Stop", "LayerFence.MarkAllAsSeen", "LayerFence.Configure"),
            group.getChildren(manager).map { manager.getId(it) },
        )
        val tools = action("ToolsMenu") as DefaultActionGroup
        assertTrue(group in tools.getChildren(manager))
        assertEquals("Run Analysis", action("LayerFence.Run").templateText)
        assertEquals("Stop Analysis", action("LayerFence.Stop").templateText)
        assertEquals("Settings…", action("LayerFence.Configure").templateText)
        assertEquals("Mark All as Seen", action("LayerFence.MarkAllAsSeen").templateText)
        for (name in listOf("layerfence.svg", "layerfence_dark.svg", "expui/layerfence@20x20.svg", "expui/layerfence_dark.svg")) {
            assertNotNull(name, javaClass.getResource("/icons/$name"))
        }
        assertNotNull(javaClass.getResource("/LayerFenceIconMappings.json"))
    }

    fun testTheToolbarHasItsSixButtonsAndTypingSearchesTheTree() {
        val toolbar = UIUtil.findComponentsOfType(panel, JComponent::class.java).filterIsInstance<ActionToolbar>().single()
        val manager = ActionManager.getInstance()
        val buttons = (toolbar.actionGroup as DefaultActionGroup).getChildren(manager).filterNot { it is Separator }

        assertEquals(
            listOf("LayerFence.Run", "LayerFence.Stop", null, null, "LayerFence.MarkAllAsSeen", "LayerFence.Configure"),
            buttons.map { manager.getId(it) },
        )
        assertEquals(listOf("Expand All", "Collapse All"), buttons.subList(2, 4).map { it.javaClass.simpleName.toWords() })
        assertNotNull(SpeedSearchSupply.getSupply(panel.tree, true))
    }

    private fun String.toWords() = removeSuffix("Action").replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")

    fun testTheDetailsCanBeReadAndCopiedButNotChanged() {
        val dialog = DetailsDialog(project, "first line\nsecond line")
        try {
            val area = UIUtil.findComponentsOfType(dialog.createCenterPanel(), JBTextArea::class.java).single()

            assertEquals("first line\nsecond line", area.text)
            assertFalse(area.isEditable)
            assertTrue(area.isEnabled)
        } finally {
            dialog.close(0)
        }
    }

    fun testARunFromTheLinkFillsTheTreeAndTheStatus() {
        deptracPrints(layered(order to 3, order to 9))
        waitForState("the first state") { it.emptyText.links == listOf(PanelLink.RUN) }

        panel.run(PanelLink.RUN, "")

        waitForState("the list") { it.nodes.isNotEmpty() && snapshot.status == ReportStatus.SUCCEEDED }
        waitForState("the finished state") { "took" in it.status }
        assertEquals(
            listOf("Domain → Infrastructure", "  Order.php", "    App\\Db3", "    App\\Db9"),
            rows(),
        )
        assertEquals("src/Domain", row(1).grey)
        assertTrue(panel.status.text, panel.status.text.startsWith("2 violations in 1 file · checked "))
        assertTrue(panel.status.isVisible)
        assertEquals(emptyList<Any>(), banners())
    }

    fun testAnotherProjectStateShowsItsTextAndLinks() {
        settings.command = ""
        var opened = 0
        panel.configure = { opened++ }
        waitForState("the state") { it.emptyText.links == listOf(PanelLink.CONFIGURE) }

        val text = panel.tree.emptyText.wrappedFragmentsIterable.joinToString("\n") { it.toString() }
        assertTrue(text, "Deptrac is not configured." in text)
        assertTrue(text, "Configure…" in text)
        assertFalse(panel.status.isVisible)
        panel.run(PanelLink.CONFIGURE, "")
        assertEquals(1, opened)

        TrustedProjects.setProjectTrusted(project, false)
        panel.refresh()
        waitForState("the trust state") { it.emptyText.lines.first() == "The project is not trusted." }
    }

    fun testAFailedRunKeepsTheListUnderABannerWithWorkingLinks() {
        deptracPrints(layered(order to 3))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }
        val details = mutableListOf<String>()
        var opened = 0
        panel.showDetails = { details += it }
        panel.configure = { opened++ }

        fakeDeptrac("echo 'something broke' >&2; exit 2")
        runManually()
        waitForState("the banner") { it.banners.isNotEmpty() }

        assertEquals(1, shown.nodes.size)
        assertEquals(1, banners().size)
        val links = bannerLinks().filter { it.text != "More" }
        assertEquals(listOf("Configure…", "Show details"), links.map { it.text })
        links.forEach { it.doClick() }
        assertEquals(1, opened)
        assertTrue(details.toString(), "something broke" in details.single())
    }

    fun testABannerShowsTheNameOfAConfigAsItIs() {
        write("report.json", layered(order to 3))
        fakeDeptrac("case \"\$*\" in *'a<b>&c.yaml'*) echo broken >&2; exit 1;; esac; cat report.json")
        settings.configFiles = listOf("good.yaml", "a<b>&c.yaml")
        panel
        runManually()
        waitForState("the banner") { it.banners.isNotEmpty() }

        val html = UIUtil.findComponentsOfType(panel.banners, JEditorPane::class.java).single()
        val text = html.document.getText(0, html.document.length)
        assertTrue(text, "a<b>&c.yaml was not checked." in text)
    }

    fun testOpenRowsAndTheSelectionStayAfterARefresh() {
        val other = "src/Domain/Other.php"
        deptracPrints(layered(order to 3, other to 4))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }
        assertEquals(5, panel.tree.rowCount)
        // Close the first file, select the violation of the second one.
        panel.tree.collapseRow(1)
        panel.tree.setSelectionRow(3)
        assertEquals("App\\Db4", row(3).text)

        write("src/Domain/New.php", "<?php\n// line\n")
        deptracPrints(layered(order to 3, other to 4, "src/Domain/New.php" to 2))
        runManually()
        waitForState("the new list") { it.nodes.single().count == 3 && "took" in it.status }

        assertEquals(
            listOf("Domain → Infrastructure", "  New.php", "    App\\Db2", "  Order.php", "  Other.php", "    App\\Db4"),
            rows(),
        )
        assertEquals("App\\Db4", row(panel.tree.selectionRows!!.single()).text)
    }

    fun testARowClosedByTheUserStaysClosedThroughAStartingRun() {
        deptracPrints(layered(order to 3))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }
        panel.tree.collapseRow(0)

        fakeDeptrac(hanging())
        service.requestRun(RunReason.MANUAL)
        waitForState("the run") { it.status.startsWith("Checking…") }
        waitFor("Deptrac to start") { pid() != null }

        assertEquals(listOf("Domain → Infrastructure"), rows())
        assertTrue(isEnabled("LayerFence.Stop"))
        action("LayerFence.Stop").actionPerformed(event("LayerFence.Stop"))
        waitUntilIdle()
        waitForState("the old list") { !it.status.startsWith("Checking…") }
        assertFalse(isEnabled("LayerFence.Stop"))
        assertEquals(listOf("Domain → Infrastructure"), rows())
    }

    fun testAboveFiftyViolationsOnlyTheGroupsShow() {
        deptracPrints(layered(*(1..51).map { order to it }.toTypedArray()))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }

        assertEquals(listOf("Domain → Infrastructure"), rows())
        assertEquals(51, row(0).count)
    }

    fun testWhatTheUserOpenedInALongListStaysOpen() {
        deptracPrints(layered(*(1..51).map { order to it }.toTypedArray()))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }
        panel.tree.expandRow(0)

        deptracPrints(layered(*(1..52).map { order to it }.toTypedArray()))
        runManually()
        waitForState("the new list") { it.nodes.single().count == 52 }

        assertEquals(listOf("Domain → Infrastructure", "  Order.php"), rows())
    }

    private fun clipboard() = CopyPasteManager.getInstance().getContents<String>(DataFlavor.stringFlavor)

    fun testCopyGivesReadableLinesForTheSelectedRowsAndNoIds() {
        deptracPrints(layered(order to 3, order to 9))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }
        panel.tree.selectionRows = intArrayOf(3, 0, 1)
        CopyPasteManager.getInstance().setContents(StringSelection("nothing"))

        val context = DataManager.getInstance().getDataContext(panel.tree)
        val copy = action("\$Copy")
        copy.actionPerformed(AnActionEvent.createEvent(copy, context, null, ActionPlaces.KEYBOARD_SHORTCUT, ActionUiKind.NONE, null))

        assertEquals(
            "Domain → Infrastructure\n$order\n" +
                "$order:9 App\\Order must not depend on App\\Db9 (Domain on Infrastructure)",
            clipboard(),
        )
        for (index in 0 until panel.tree.rowCount) {
            val value = panel.tree.getPathForRow(index).lastPathComponent
            assertEquals(row(index).text, panel.tree.convertValueToText(value, false, false, false, index, false))
        }
    }

    fun testANewStateTellsTheButtonsToUpdate() {
        panel
        waitForState("the first state") { it.emptyText.lines.isNotEmpty() }
        val before = ActivityTracker.getInstance().count
        val state = panel.shown

        panel.refresh()
        waitFor("the next state") { panel.shown !== state }

        assertTrue(ActivityTracker.getInstance().count > before)
    }

    fun testRunFromTheMenuStartsAnalysis() {
        deptracPrints(layered())

        action("LayerFence.Run").actionPerformed(event("LayerFence.Run"))
        waitUntilIdle()

        assertEquals(1, runCount())
        assertEquals(ReportStatus.SUCCEEDED, snapshot.status)
    }

    /** A project with one violation on line 5, which has since moved to line 7. */
    private fun movedViolation(): FileEditorManager {
        val source = write(order, "<?php\n\nclass Order\n{\n    private Db \$db;\n}\n")
        deptracPrints(layered(order to 5))
        // The file is older than the run, so the store remembers the text of the line.
        source.toFile().setLastModified(System.currentTimeMillis() - 60_000)
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }
        // The list has to stay as it is: a new run would report the old line again.
        settings.runOnChange = false
        saveInIde(order, "<?php\n\nuse App\\Db;\n\nclass Order\n{\n    private Db \$db;\n}\n")
        panel.tree.selectionPath = panel.tree.getPathForRow(2)
        return FileEditorManager.getInstance(project)
    }

    private fun assertCaretOnTheMovedLine(editors: FileEditorManager) {
        waitFor("the editor") { editors.selectedTextEditor != null }
        val caret = editors.selectedTextEditor!!.caretModel.logicalPosition
        assertEquals(6, caret.line)
        assertEquals(4, caret.column)
        editors.openFiles.forEach(editors::closeFile)
    }

    fun testEnterOnAViolationOpensTheLineEvenWhenItHasMoved() {
        val editors = movedViolation()

        val enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)
        panel.tree.getActionForKeyStroke(enter).actionPerformed(ActionEvent(panel.tree, ActionEvent.ACTION_PERFORMED, ""))

        assertCaretOnTheMovedLine(editors)
    }

    fun testAMissingFileOffersNoNavigation() {
        deptracPrints(layered(order to 3).replace("Order.php", "Gone.php"))
        panel
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }

        panel.tree.selectionPath = panel.tree.getPathForRow(2)

        assertNull(CommonDataKeys.NAVIGATABLE.getData(DataManager.getInstance().getDataContext(panel.tree)))
    }

    fun testFiveThousandViolationsAreBuiltQuickly() {
        deptracPrints(
            layered(*(0 until 5000).map { "src/Domain/File${it % 500}.php" to (it / 500 + 1) }.toTypedArray()),
        )
        runManually()
        val snapshot = snapshot
        assertEquals(5000, snapshot.violations.size)

        val model = PanelModel(project.basePath) { "12:00" }
        val state = model.state(snapshot, null)
        // The best of three: a busy machine may pause during one of them.
        val modelMillis = (1..3).minOf { measureTime { model.state(snapshot, null) } }.inWholeMilliseconds

        // The panel builds on its own thread: prepare() fails loudly on the UI thread.
        val panelStarted = System.nanoTime()
        panel
        waitForState("the panel") { it.nodes.isNotEmpty() }
        val panelMillis = (System.nanoTime() - panelStarted) / 1_000_000

        println("5000 violations: model $modelMillis ms, panel ready after $panelMillis ms")
        assertEquals(5000, state.nodes.single().count)
        assertEquals(1, panel.tree.rowCount)
        assertTrue("$modelMillis ms", modelMillis < 2000)
    }
}
