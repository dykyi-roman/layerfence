package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import io.github.dykyiroman.layerfence.analysis.RunnerTestCase
import io.github.dykyiroman.layerfence.runner.FailureKind
import kotlinx.coroutines.runBlocking

/** The offer shows its message from the UI thread, which therefore has to stay free. */
internal fun offerFirstRun(project: Project) {
    val offer = ApplicationManager.getApplication().executeOnPooledThread {
        runBlocking { FirstRunOffer().execute(project) }
    }
    PlatformTestUtil.waitWithEventsDispatching("Timed out waiting for the offer", { offer.isDone }, 90)
    offer.get()
}

class MessagesTest : RunnerTestCase() {
    private fun visibleTitles() = notifications.filterNot { it.isExpired }.map { it.title }

    private fun failToStart() {
        settings.command = "no-such-program-layerfence"
        runManually()
    }

    fun testOnlyTheLatestMessageIsShown() {
        write("deptrac.yaml", "deptrac:\n")
        offerFirstRun(project)
        assertEquals(listOf("Deptrac config found"), visibleTitles())

        failToStart()
        failToStart()

        assertEquals(3, notifications.size)
        assertEquals(listOf(FailureKind.COMMAND_NOT_FOUND.title), visibleTitles())
    }

    fun testASuccessfulCheckTakesTheMessageBack() {
        failToStart()

        fakeDeptrac("echo '${report()}'")
        runManually()

        assertEquals(1, notifications.size)
        assertEmpty(visibleTitles())
    }

    fun testAMessageAboutAnUncheckedConfigStaysUntilItIsChecked() {
        val checksAll = "echo '${report()}'"
        fakeDeptrac("for a in \"\$@\"; do case \"\$a\" in *bad*) exit 1;; esac; done\n$checksAll")
        settings.configFiles = listOf("good.yaml", "bad.yaml")
        runManually()
        assertEquals(1, visibleTitles().size)

        saveInIde("Order.php")
        waitFor("the run after the change") { runCount() >= 4 }
        waitUntilIdle()
        assertEquals("bad.yaml is still not checked", 1, visibleTitles().size)

        fakeDeptrac(checksAll)
        runManually()
        assertEmpty(visibleTitles())
    }

    /** What stays in the list of notifications keeps the classes of the plugin in memory. */
    fun testTheMessageGoesWithThePlugin() {
        failToStart()
        assertTrue("an expired message stays in the list as a grey one", notifications.single().isRemoveWhenExpired)

        Disposer.dispose(project.service<Messages>())

        assertEmpty(visibleTitles())
    }
}
