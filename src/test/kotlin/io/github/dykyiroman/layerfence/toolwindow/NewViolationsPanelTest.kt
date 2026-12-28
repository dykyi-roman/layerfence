package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import java.awt.Container

/** How the panel shows new violations. */
class NewViolationsPanelTest : PanelTestCase() {
    private val order = "src/Domain/Order.php"
    private val invoice = "src/Domain/Invoice.php"

    private fun check(vararg violations: Pair<String, Int>) {
        deptracPrints(layered(*violations))
        runManually()
    }

    private val markAll get() = ActionManager.getInstance().getAction("LayerFence.MarkAllAsSeen")

    private fun event() = AnActionEvent.createEvent(
        markAll, SimpleDataContext.getProjectContext(project), null, ActionPlaces.MAIN_MENU, ActionUiKind.NONE, null,
    )

    private fun isEnabled() = event().also { markAll.update(it) }.presentation.isEnabled

    /** The texts of a row as drawn, each with whether it is bold. */
    private fun drawn(index: Int): List<Pair<String, Boolean>> {
        val value = panel.tree.getPathForRow(index).lastPathComponent
        val component = panel.tree.cellRenderer
            .getTreeCellRendererComponent(panel.tree, value, false, false, false, index, false) as SimpleColoredComponent
        val fragments = component.iterator()
        val result = mutableListOf<Pair<String, Boolean>>()
        while (fragments.hasNext()) {
            val text = fragments.next()
            val bold = fragments.textAttributes.style and SimpleTextAttributes.STYLE_BOLD != 0
            result += text to bold
        }
        return result
    }

    private fun selected() = row(panel.tree.selectionRows!!.single()).text

    /** What Deptrac says about the violation on this line. */
    private fun message(line: Int) = "App\\Order must not depend on App\\Db$line (Domain on Infrastructure)"

    private fun layOut(container: Container) {
        container.doLayout()
        container.components.filterIsInstance<Container>().forEach(::layOut)
    }

    fun testNewRowsFilesGroupsAndTheStatusSayWhatIsNew() {
        check(order to 3)
        panel
        check(order to 3, order to 9, invoice to 7)
        waitForState("the new list") { it.nodes.singleOrNull()?.count == 3 && "took" in it.status }

        assertEquals(
            listOf("Domain → Infrastructure", "  Invoice.php", "    App\\Db7", "  Order.php", "    App\\Db3", "    App\\Db9"),
            rows(),
        )
        assertEquals(listOf("Domain → Infrastructure" to false, "  3 · 2 new" to false), drawn(0))
        assertEquals("src/Domain · 1 new", row(1).grey)
        assertEquals(listOf("App\\Db7" to true, "  line 7 · new" to false), drawn(2))
        assertEquals("src/Domain · 1 new", row(3).grey)
        assertEquals(listOf("App\\Db3" to false, "  line 3" to false), drawn(4))
        assertTrue(panel.status.text, panel.status.text.startsWith("3 violations in 2 files · 2 new · checked "))
    }

    fun testTheActionIsThereForNewViolationsOnlyAndRemovesTheMarks() {
        check(order to 3)
        panel
        waitForState("the list") { it.nodes.isNotEmpty() }
        assertFalse(isEnabled())

        check(order to 3, order to 9)
        waitForState("the new row") { "1 new" in it.status }
        assertTrue(isEnabled())
        markAll.actionPerformed(event())

        waitForState("no marks") { "new" !in it.status }
        assertFalse(isEnabled())
        assertEquals(listOf("src/Domain", "line 3", "line 9"), listOf(row(1).grey, row(2).grey, row(3).grey))
        assertEquals("2", row(0).count.toString() + row(0).grey)
    }

    /** Above it are another new violation and an old one with the same message. */
    fun testTheNewRowThatIsAskedForIsSelected() {
        check(order to 3)
        deptracPrints(layered(order to 3, order to 9, invoice to 7).replace("Db9 ", "Db3 "))
        runManually()
        panel
        waitForState("the list") { it.nodes.isNotEmpty() }

        panel.showNew(setOf(message(3)))

        assertEquals("line 9 · new", row(panel.tree.selectionRows!!.single()).grey)
    }

    fun testARowThatIsGoneIsNotWaitedFor() {
        check(order to 3)
        check(order to 3, order to 9)
        panel
        waitForState("the list") { it.nodes.isNotEmpty() }

        panel.showNew(setOf(message(7)))
        check(order to 3, order to 9, invoice to 7)
        waitForState("the new row") { "2 new" in it.status }

        assertTrue(panel.tree.isSelectionEmpty)
    }

    fun testANewRowIsShownInAClosedTree() {
        val old = (1..59).map { order to it }.toTypedArray()
        check(*old)
        panel
        waitForState("the list") { it.nodes.isNotEmpty() }
        check(*old, order to 60)
        waitForState("the new row") { it.nodes.single().count == 60 && "1 new" in it.status }
        assertEquals(listOf("Domain → Infrastructure"), rows())
        panel.setSize(600, 200)
        layOut(panel)

        panel.showNew(setOf(message(60)))

        assertEquals("App\\Db60", selected())
        // Without a window the tree gets the height of its new rows only when it is laid out again.
        layOut(panel)
        val bounds = panel.tree.getRowBounds(panel.tree.selectionRows!!.single())
        assertTrue("$bounds in ${panel.tree.visibleRect}", panel.tree.visibleRect.contains(bounds.x, bounds.y))
    }

    fun testAPanelThatHasNoRowsYetShowsTheNewOneWhenTheyCome() {
        check(order to 3)
        check(order to 3, order to 9)
        assertNull(panel.shown)

        panel.showNew(setOf(message(9)))

        waitForState("the list") { it.nodes.isNotEmpty() }
        assertEquals("App\\Db9", selected())
    }

    /** The rows are the same, so the tree keeps the root it has. */
    fun testANewRowIsFoundAfterARefreshThatChangedNothing() {
        check(order to 3)
        check(order to 3, order to 9)
        panel
        waitForState("the list") { it.nodes.isNotEmpty() }
        val state = panel.shown
        panel.refresh()
        waitFor("the next state") { panel.shown !== state }
        panel.tree.collapseRow(0)

        panel.showNew(setOf(message(9)))

        assertEquals("App\\Db9", selected())
    }
}
