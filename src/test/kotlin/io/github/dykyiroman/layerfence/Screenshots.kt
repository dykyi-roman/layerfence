package io.github.dykyiroman.layerfence

import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.util.ui.UIUtil
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.JTableHeader

/**
 * Draws a component into `<name>.png`, to look at it without starting the IDE. Does nothing unless the
 * environment variable `LAYERFENCE_SCREENSHOT_DIR` is set. UI thread only.
 */
object Screenshots {
    private const val SCALE = 2
    private const val LAYOUT_PASSES = 4

    fun save(component: JComponent, name: String, width: Int = 800) {
        val folder = System.getenv("LAYERFENCE_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() } ?: return

        // Without a window nothing lays itself out, and a table shows no header until it is added.
        component.addNotify()
        // Toolbars fill themselves when they are shown, which never happens here.
        UIUtil.findComponentsOfType(component, JComponent::class.java)
            .filterIsInstance<ActionToolbar>()
            .forEach { it.updateActionsAsync() }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        // The header renderer of the IDE paints black on black with the look and feel of tests.
        UIUtil.findComponentsOfType(component, JTableHeader::class.java)
            .forEach { it.defaultRenderer = DefaultTableCellRenderer() }
        try {
            // Wrapped texts know their height only after they have got their width, hence several passes.
            repeat(LAYOUT_PASSES) {
                component.setSize(width, component.preferredSize.height)
                layOut(component)
            }
            val image = BufferedImage(width * SCALE, component.height * SCALE, BufferedImage.TYPE_INT_RGB)
            val graphics = image.createGraphics()
            try {
                graphics.scale(SCALE.toDouble(), SCALE.toDouble())
                graphics.color = component.background
                graphics.fillRect(0, 0, width, component.height)
                component.print(graphics)
            } finally {
                graphics.dispose()
            }
            val file = File(folder, "$name.png")
            file.parentFile.mkdirs()
            ImageIO.write(image, "png", file)
        } finally {
            component.removeNotify()
        }
    }

    private fun layOut(container: Container) {
        container.invalidate()
        container.doLayout()
        container.components.filterIsInstance<Container>().forEach(::layOut)
    }
}
