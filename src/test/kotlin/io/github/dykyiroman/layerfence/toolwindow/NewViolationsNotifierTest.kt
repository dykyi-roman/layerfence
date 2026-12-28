package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import io.github.dykyiroman.layerfence.analysis.RunReason
import io.github.dykyiroman.layerfence.store.ReportStore

class NewViolationsNotifierTest : PanelTestCase() {
    private val order = "src/Domain/Order.php" to 3
    private val invoice = "src/Domain/Invoice.php" to 4
    private val refund = "src/Domain/Refund.php" to 5

    private val notifier get() = project.service<NewViolationsNotifier>()

    private fun check(vararg violations: Pair<String, Int>) {
        deptracPrints(layered(*violations))
        runManually()
    }

    /** A check in which Deptrac could not read this file. */
    private fun checkWithout(unread: String, vararg violations: Pair<String, Int>) {
        deptracPrints("Syntax Error on File $root/$unread\n" + layered(*violations))
        runManually()
    }

    /** From now on `other.yaml` gives no result, and the other config gives this report. */
    private fun otherConfigFails(report: String) {
        write("report.json", report)
        fakeDeptrac("case \"\$*\" in *other*) exit 1;; esac; cat report.json")
    }

    private fun shownMessages() = newViolationNotifications.filterNot { it.isExpired }.map { it.title to it.content }

    private fun open(path: String) {
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root.resolve(path))!!
        FileEditorManager.getInstance(project).openFile(file, true)
        assertContainsElements(FileEditorManager.getInstance(project).selectedFiles.toList(), file)
    }

    private fun closeAll() {
        val editors = FileEditorManager.getInstance(project)
        editors.openFiles.forEach(editors::closeFile)
    }

    fun testANewViolationIsToldOnce() {
        check(order)
        assertEmpty(newViolationNotifications)

        check(order, invoice)

        assertEquals(listOf("1 new layer violation" to "Invoice.php"), shownMessages())
        val message = newViolationNotifications.single()
        assertEquals(listOf("Show"), message.actions.map { it.templateText })
        assertTrue(message.isRemoveWhenExpired)
        check(order, invoice)
        assertEquals(1, newViolationNotifications.size)
    }

    fun testWhatIsOnTheScreenIsNotToldAndCountsAsSeen() {
        check(order)
        layered(invoice)
        notifier.isWindowActive = { true }
        try {
            open(invoice.first)
            check(order, invoice)
            assertEmpty(newViolationNotifications)

            closeAll()
            check(order, invoice)
            assertEmpty("it has been seen", newViolationNotifications)

            notifier.isPanelVisible = { true }
            check(order, invoice, refund)
            assertEmpty(newViolationNotifications)
        } finally {
            closeAll()
        }
    }

    fun testInAWindowThatIsNotActiveNothingIsOnTheScreen() {
        check(order)
        layered(invoice)
        notifier.isWindowActive = { false }
        notifier.isPanelVisible = { true }
        try {
            open(invoice.first)
            check(order, invoice)

            assertEquals(1, shownMessages().size)
        } finally {
            closeAll()
        }
    }

    fun testTheNextMessageReplacesTheFirstAndCountsBoth() {
        check(order)
        check(order, invoice)

        check(order, invoice, refund)

        assertEquals(2, newViolationNotifications.size)
        assertEquals(listOf("2 new layer violations" to "Invoice.php, Refund.php"), shownMessages())

        check(order, refund)
        assertEquals("one of the two is still there", 1, shownMessages().size)
    }

    /** The same two classes on another line give the same message once more. A config that fails changes nothing. */
    fun testASecondViolationWithTheSameMessageIsToldOnceToo() {
        settings.configFiles = listOf("good.yaml", "other.yaml")
        check(invoice)
        check(invoice, order)

        otherConfigFails(layered(invoice, order, order.first to 9).replace("Db9 ", "Db3 "))
        runManually()
        assertEquals(listOf("2 new layer violations" to "Order.php"), shownMessages())

        runManually()
        assertEquals(2, newViolationNotifications.size)
    }

    fun testAFourthFileIsOnlyCounted() {
        check()

        check(order, invoice, refund, "src/A.php" to 6, "src/B.php" to 7)

        // The order is that of the report.
        assertEquals(
            listOf("5 new layer violations" to "Order.php, Invoice.php, Refund.php and 2 more files"),
            shownMessages(),
        )
    }

    fun testItIsTakenBackWhenTheViolationIsGone() {
        check(order)
        check(order, invoice)

        checkWithout(invoice.first, order)
        assertEquals("nobody knows whether it is gone", 1, shownMessages().size)

        check(order)
        assertEmpty(shownMessages())
    }

    /** The other new violation stays, but it was on the screen and the message is not about it. */
    fun testItIsTakenBackWhenNothingItNamesIsLeft() {
        check(refund)
        layered(order)
        notifier.isWindowActive = { true }
        try {
            open(order.first)
            check(refund, order, invoice)
            assertEquals(listOf("1 new layer violation" to "Invoice.php"), shownMessages())

            check(refund, order)
            assertEmpty(shownMessages())
        } finally {
            closeAll()
        }
    }

    /** Some projects have a file that Deptrac can never read. */
    fun testAnotherFileThatCannotBeReadChangesNothing() {
        val broken = "src/Broken.php"
        checkWithout(broken, order)
        checkWithout(broken, order, invoice)
        assertEquals(1, shownMessages().size)

        checkWithout(broken, order)
        assertEmpty("it was fixed", shownMessages())

        checkWithout(broken, order, invoice)
        assertEquals("it was made again", 2, newViolationNotifications.size)
        assertEquals(1, shownMessages().size)
    }

    fun testItStaysThroughASuccessfulCheckWhileTheViolationIsThere() {
        check(order)
        check(order, invoice)

        check(order, invoice)

        assertEquals(1, shownMessages().size)
    }

    fun testWhatWasFixedAndMadeAgainIsToldAgain() {
        check(order)
        check(order, invoice)
        check(order)

        check(order, invoice)

        assertEquals(2, newViolationNotifications.size)
        assertEquals(1, shownMessages().size)
    }

    fun testAFileThatCouldNotBeReadForAWhileIsNotNews() {
        check(order)
        check(order, invoice)
        checkWithout(invoice.first, order)

        check(order, invoice)

        assertEquals(1, newViolationNotifications.size)
    }

    /** What is not listed may belong to the config that failed. */
    fun testAFailedConfigTakesNothingBackAndForgetsNothing() {
        settings.configFiles = listOf("good.yaml", "other.yaml")
        check(order)
        check(order, invoice)

        otherConfigFails(layered(order))
        runManually()
        assertEquals(listOf("other.yaml"), snapshot.failedConfigs.map { it.config })
        assertEquals(1, shownMessages().size)

        check(order, invoice)
        assertEquals(1, newViolationNotifications.size)
    }

    fun testMarkAllAsSeenTakesItBack() {
        check(order)
        check(order, invoice)

        project.service<ReportStore>().markAllAsSeen()
        waitFor("the message to go") { shownMessages().isEmpty() }
    }

    fun testMarkAllAsSeenDuringARunTakesItBack() {
        check(order)
        check(order, invoice)
        fakeDeptrac(hanging())
        service.requestRun(RunReason.MANUAL)
        waitFor("Deptrac to start") { pid() != null }

        project.service<ReportStore>().markAllAsSeen()
        waitFor("the message to go") { shownMessages().isEmpty() }

        service.cancel()
        waitUntilIdle()
        assertEquals("the old report must not be told again", 1, newViolationNotifications.size)
    }

    fun testTheNameOfAFileIsShownAsItIs() {
        check()
        // Windows has no such files, so it is only named.
        val report = layered(order).replace("Order.php", "a<b>&c.php")
        deptracPrints(report)

        runManually()

        assertEquals("a&lt;b&gt;&amp;c.php", shownMessages().single().second)
    }

    /** What stays in the list of notifications keeps the classes of the plugin in memory. */
    fun testTheMessageGoesWithThePlugin() {
        check(order)
        check(order, invoice)

        Disposer.dispose(notifier)

        assertEmpty(shownMessages())
    }
}
