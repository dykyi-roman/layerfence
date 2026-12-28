package io.github.dykyiroman.layerfence.analysis

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.testFramework.PlatformTestUtil
import io.github.dykyiroman.layerfence.store.ReportStatus
import io.github.dykyiroman.layerfence.store.ReportStore
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

/** What happens when a project that is already set up opens. */
class OpeningRunTest : RunnerTestCase() {
    fun testAnOpenedProjectIsCheckedOnce() {
        val folder = createTempDir("opened").toPath()
        val script = Files.writeString(folder.resolve("fake.sh"), "echo run >> runs.log\necho '${report()}'\n")
        Files.createDirectories(folder.resolve(".idea"))
        Files.writeString(
            folder.resolve(".idea/workspace.xml"),
            """
            <project version="4">
              <component name="LayerFenceSettings">
                <option name="command" value="sh &quot;$script&quot;" />
              </component>
            </project>
            """.trimIndent(),
        )
        TrustedProjects.setProjectTrusted(folder, true)

        val opened = PlatformTestUtil.loadAndOpenProject(folder, testRootDisposable)
        val store = opened.service<ReportStore>()
        waitFor("the run after opening") { store.snapshot.status == ReportStatus.SUCCEEDED }
        waitFor("the runs to finish") { opened.service<DeptracRunService>().isIdle }

        assertEquals(listOf("run"), Files.readAllLines(folder.resolve("runs.log")))
    }

    fun testAViolationOfTheFirstEditIsNew() {
        fakeDeptrac("echo '${report()}'")
        openedAgain()

        fakeDeptrac("echo '${report("/app/A.php" to 1)}'")
        saveInIde("src/A.php")
        waitUntilIdle()

        assertEquals(listOf(true), snapshot.violations.map { it.isNew })
    }

    fun testViolationsFromBeforeAreNotNew() {
        fakeDeptrac("echo '${report("/app/A.php" to 1)}'")

        openedAgain()

        assertEquals(listOf(false), snapshot.violations.map { it.isNew })
        assertEquals(emptyList<Any>(), newViolationNotifications)
    }

    fun testAFailureStaysSilent() {
        fakeDeptrac("echo boom >&2; exit 1")

        openedAgain()

        assertEquals(ReportStatus.FAILED, snapshot.status)
        assertEquals(emptyList<Any>(), notifications)
    }

    fun testNothingStartsWithoutTrustOrWhenSwitchedOff() {
        fakeDeptrac("echo '${report()}'")
        settings.runOnChange = false
        openedAgain()
        settings.runOnChange = true
        TrustedProjects.setProjectTrusted(project, false)
        openedAgain()
        assertEquals(0, runCount())
        assertEquals(ReportStatus.NEVER_RUN, snapshot.status)

        // Neither of the two is in the way now, so the checks above mean something.
        TrustedProjects.setProjectTrusted(project, true)
        openedAgain()
        assertEquals(1, runCount())
    }

    /** Opening the project of the test is over before it has a command, so its last step is repeated. */
    private fun openedAgain() {
        val opening = ApplicationManager.getApplication().executeOnPooledThread {
            runBlocking { OpeningRun().execute(project) }
        }
        waitFor("the opening") { opening.isDone }
        opening.get()
        waitUntilIdle()
    }
}
