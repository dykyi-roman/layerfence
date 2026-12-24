package io.github.dykyiroman.layerfence.settings

import com.intellij.project.stateStore
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import java.io.File

class SettingsStorageTest : HeavyPlatformTestCase() {
    override fun isCreateDirectoryBasedProject() = true

    fun testSettingsAreWrittenToTheWorkspaceFileOnly() {
        // In tests the platform neither loads nor saves project components unless asked to.
        project.stateStore.isOptimiseTestLoadSpeed = false
        LayerFenceSettings.getInstance(project).apply {
            command = "marker-command"
            configFiles = listOf("marker-config")
        }

        PlatformTestUtil.saveProject(project, true)

        val withSettings = File(project.basePath!!, ".idea").walk()
            .filter { it.isFile && it.readText().let { text -> "marker-" in text || "LayerFence" in text } }
            .map { it.name }
            .toList()
        assertEquals(listOf("workspace.xml"), withSettings)
    }
}
