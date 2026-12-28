package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.ide.ui.laf.darcula.DarculaLaf
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.ui.JBColor
import io.github.dykyiroman.layerfence.Screenshots
import io.github.dykyiroman.layerfence.runner.FailureKind
import java.awt.Dimension
import javax.swing.SwingUtilities
import javax.swing.UIManager

/** Pictures of the states, to look at without starting the IDE. Writes nothing by default. */
class PanelScreenshotsTest : PanelTestCase() {
    private fun picture(name: String) {
        // The panel is as tall as the tool window, not as its content.
        panel.preferredSize = Dimension(WIDTH, HEIGHT)
        Screenshots.save(panel, name, WIDTH)
        dark { Screenshots.save(panel, "$name-dark", WIDTH) }
    }

    /** The dark look for one picture; the light one of the tests comes back afterwards. */
    private fun dark(picture: () -> Unit) {
        val light = UIManager.getLookAndFeel()
        fun restyle() {
            // Components made before the change keep their colours until they are told.
            SwingUtilities.updateComponentTreeUI(panel)
            panel.refresh()
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        }
        try {
            UIManager.setLookAndFeel(DarculaLaf())
            JBColor.setDark(true)
            restyle()
            picture()
        } finally {
            UIManager.setLookAndFeel(light)
            JBColor.setDark(false)
            restyle()
        }
    }

    fun testScreenshots() {
        settings.command = ""
        waitForState("not configured") { it.emptyText.links == listOf(PanelLink.CONFIGURE) }
        picture("panel-not-configured")

        fakeDeptrac("echo 'Cannot connect to the Docker daemon' >&2; exit 1")
        runManually()
        waitForState("the failure") { PanelLink.DETAILS in it.emptyText.links }
        picture("panel-error-no-list")

        deptracPrints(layered())
        runManually()
        waitForState("the clean result") { it.emptyText.lines.first() == "No violations." }
        picture("panel-clean")

        deptracPrints(layered(errors = 1))
        runManually()
        waitForState("the errors") { "counted 1 error" in it.emptyText.lines.first() }
        picture("panel-errors-no-list")

        deptracPrints(layered("src/Domain/Order.php" to 9, errors = 2))
        runManually()
        waitForState("the errors over a list") { it.nodes.isNotEmpty() && it.banners.isNotEmpty() }
        picture("panel-errors-list")

        val violations = arrayOf(
            "src/Domain/Order.php" to 9, "src/Domain/Order.php" to 14, "src/Domain/Invoice.php" to 7,
        )
        val report = layered(*violations)
        val more = """"${escaped("$root/src/Application/PlaceOrder.php")}":{"messages":[""" +
            """{"message":"App\\Application\\PlaceOrder must not depend on App\\Infrastructure\\Payment\\CardTerminal """ +
            """(Application on Infrastructure)","line":13,"type":"error"},""" +
            """{"message":"App\\Application\\PlaceOrder should not depend on App\\Infrastructure\\Mail\\Mailer """ +
            """(Application on Infrastructure)","line":15,"type":"warning"},""" +
            """{"message":"App\\Application\\PlaceOrder has uncovered dependency on App\\Shared\\Clock (Application)",""" +
            """"line":11,"type":"warning"}]},"""
        write("src/Application/PlaceOrder.php", "<?php\n")
        deptracPrints(report.replace("\"files\":{", "\"files\":{$more").replace("\"Violations\":3", "\"Violations\":4"))
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() && it.banners.isEmpty() }
        picture("panel-violations")

        write("src/Domain/Refund.php", "<?php\n")
        val unread = "Syntax Error on File $root/src/Domain/Refund.php\nSyntax error, unexpected T_STRING on line 21\n" +
            "Syntax Error on File /app/src/Domain/Voucher.php\n"
        deptracPrints(unread + report)
        runManually()
        waitForState("the unread files") { it.nodes.first().kind == NodeKind.UNREAD_GROUP }
        picture("panel-unread")

        fakeDeptrac("echo 'Cannot connect to the Docker daemon' >&2; exit 1")
        runManually()
        waitForState("the banner") { it.banners.isNotEmpty() }
        picture("panel-error-old-list")
        assertEquals(FailureKind.DOCKER_UNAVAILABLE, snapshot.failure?.kind)
    }

    fun testScreenshotOfNewViolations() {
        val old = arrayOf("src/Domain/Order.php" to 9, "src/Domain/Invoice.php" to 7)
        deptracPrints(layered(*old))
        runManually()
        waitForState("the list") { it.nodes.isNotEmpty() }

        deptracPrints(layered(*old, "src/Domain/Order.php" to 14, "src/Domain/Refund.php" to 21))
        runManually()
        waitForState("the new rows") { "2 new" in it.status && "took" in it.status }
        picture("panel-new")
    }

    private companion object {
        const val WIDTH = 900
        const val HEIGHT = 320
    }
}
