package io.github.dykyiroman.layerfence.settings

import com.intellij.util.xmlb.XmlSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LayerFenceSettingsTest {
    @Test
    fun `defaults`() {
        val settings = LayerFenceSettings()

        assertEquals("", settings.command)
        assertEquals("", settings.workingDirectory)
        assertEquals(emptyList<String>(), settings.configFiles)
        assertEquals(emptyList<PathMapping>(), settings.pathMappings)
        assertEquals(300, settings.timeoutSeconds)
        assertEquals(true, settings.runOnChange)
        assertEquals(false, settings.reportSkipped)
    }

    @Test
    fun `every field survives saving and loading`() {
        val saved = LayerFenceSettings().apply {
            command = "docker exec php vendor/bin/deptrac"
            workingDirectory = "/work"
            configFiles = listOf("a.yaml", "b.yaml")
            pathMappings = listOf(PathMapping("/work", "/app"))
            timeoutSeconds = 7
            runOnChange = false
            reportSkipped = true
        }

        val loaded = LayerFenceSettings()
        loaded.loadState(XmlSerializer.deserialize(XmlSerializer.serialize(saved.state), LayerFenceSettings.Options::class.java))

        assertEquals("docker exec php vendor/bin/deptrac", loaded.command)
        assertEquals("/work", loaded.workingDirectory)
        assertEquals(listOf("a.yaml", "b.yaml"), loaded.configFiles)
        assertEquals(listOf(PathMapping("/work", "/app")), loaded.pathMappings)
        assertEquals(7, loaded.timeoutSeconds)
        assertEquals(false, loaded.runOnChange)
        assertEquals(true, loaded.reportSkipped)
    }

    @Test
    fun `replacing a list counts as a change, so that it gets saved`() {
        val settings = LayerFenceSettings().apply {
            configFiles = listOf("a.yaml")
            pathMappings = listOf(PathMapping("/a", "/b"))
        }

        var before = settings.stateModificationCount
        settings.configFiles = listOf("b.yaml")
        assertNotEquals(before, settings.stateModificationCount)

        before = settings.stateModificationCount
        settings.pathMappings = listOf(PathMapping("/a", "/c"))
        assertNotEquals(before, settings.stateModificationCount)
    }
}
