package io.github.dykyiroman.layerfence.analysis

import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import java.nio.file.Files

/** Files changed by another program: git, a formatter, a script. */
class FileChangeListenerTest : RunnerTestCase() {
    override fun setUp() {
        super.setUp()
        write("src/A.php", "<?php\n")
        listOf("vendor/acme", "var/cache/dev", "storage/framework/views", "node_modules/x", ".idea", "runtime", "docs")
            .forEach { write("$it/old.php", "<?php\n") }
        noticeChanges()
        VfsUtil.collectChildrenRecursively(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root)!!)
        fakeDeptrac("echo '${report()}'")
        settle()
    }

    fun testAChangedFile() = assertRuns(1) { write("src/A.php", "<?php // changed\n") }

    fun testANewFile() = assertRuns(1) { write("src/B.php", "<?php\n") }

    fun testADeletedFile() = assertRuns(1) { Files.delete(root.resolve("src/A.php")) }

    fun testANewFolderWithFiles() = assertRuns(1) { write("src/Billing/Domain/Invoice.php", "<?php\n") }

    fun testARenamedFile() = assertRuns(1) { Files.move(root.resolve("src/A.php"), root.resolve("src/C.php")) }

    fun testADeptracConfig() = assertRuns(1) { write("deptrac.yaml", "deptrac:\n") }

    fun testAConfigFromTheSettingsMayLiveInAHiddenFolder() {
        settings.configFiles = listOf(".idea/rules.yaml")
        assertRuns(1) { write(".idea/rules.yaml", "deptrac:\n") }
    }

    fun testOtherFiles() = assertRuns(0) { write("docs/readme.md", "text\n") }

    fun testInstalledAndGeneratedFiles() = assertRuns(0) {
        write("vendor/acme/New.php", "<?php\n")
        write("vendor/other/src/New.php", "<?php\n")
        write("vendor/acme/deptrac.yaml", "deptrac:\n")
        write("node_modules/x/new.php", "<?php\n")
        write("var/cache/dev/Container.php", "<?php\n")
        write("storage/framework/views/new.php", "<?php\n")
        write(".idea/new.php", "<?php\n")
        write(".tool/new.php", "<?php\n")
    }

    fun testAnExcludedFolder() {
        val folder = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root.resolve("runtime"))!!
        ModuleRootModificationUtil.updateModel(createModule("app")) { model ->
            model.addContentEntry(folder.parent).addExcludeFolder(folder)
        }
        settle()

        assertRuns(0) { write("runtime/view.php", "<?php\n") }
        assertRuns(0) { Files.delete(root.resolve("runtime/view.php")) }
        assertRuns(0) { WriteAction.runAndWait<Throwable> { folder.findChild("old.php")!!.rename(this, "new.php") } }
        assertRuns(1) { write("src/View.php", "<?php\n") }
    }

    fun testSwitchedOff() {
        settings.runOnChange = false
        assertRuns(0) { write("src/A.php", "<?php // changed\n") }
    }

    private fun assertRuns(expected: Int, change: () -> Unit) {
        val before = runCount()
        change()
        noticeChanges()
        waitUntilIdle()
        assertEquals(expected, runCount() - before)
    }

    /** What the IDE does when its window becomes active. */
    private fun noticeChanges() {
        val folder = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root)!!
        VfsUtil.markDirtyAndRefresh(false, true, true, folder)
    }

    private fun settle() {
        waitUntilIdle()
        Files.deleteIfExists(root.resolve("runs.log"))
    }
}
