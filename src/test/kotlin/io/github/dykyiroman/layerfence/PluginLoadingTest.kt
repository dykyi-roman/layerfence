package io.github.dykyiroman.layerfence

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.notification.NotificationGroupManager
import com.intellij.openapi.extensions.PluginId
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class PluginLoadingTest : BasePlatformTestCase() {
    fun testPluginIsLoaded() {
        val plugin = PluginManagerCore.getPlugin(PluginId.getId("io.github.dykyi-roman.layerfence"))

        assertNotNull("LayerFence is not loaded by the platform", plugin)
        assertEquals("LayerFence", plugin!!.name)
        assertEquals("Roman Dykyi", plugin.vendor)
    }

    fun testRegistrationFromIncludedDescriptorIsVisible() {
        val group = NotificationGroupManager.getInstance().getNotificationGroup("LayerFence")

        assertNotNull("layerfence-runner.xml is not included into plugin.xml", group)
        assertEquals("LayerFence", LayerFenceBundle.message("notification.group.layerfence"))
    }
}
