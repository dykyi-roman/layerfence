package io.github.dykyiroman.layerfence.analysis

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings

/**
 * Asks for a run when PHP files or Deptrac configs of this project change, no matter who changed them: the
 * editor, git or another program. The IDE looks for outside changes when its window becomes active and, by
 * default, every 15 seconds while it is inactive.
 */
internal class FileChangeListener(private val project: Project) : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        val settings = LayerFenceSettings.getInstance(project)
        val configs = settings.configFiles.map { FileUtil.toSystemIndependentName(it).substringAfterLast('/') }
        val folders = (listOfNotNull(project.basePath, settings.workingDirectory) + settings.pathMappings.map { it.localPath })
            .filter(FileUtil::isAbsolute)
            .map { FileUtil.toSystemIndependentName(it).trimEnd('/') }

        val relevant = events.any { event ->
            event.fileSystem is LocalFileSystem &&
                changedPaths(event).any { isWatched(it, isFolder(event), configs, folders) }
        }
        if (relevant) project.service<DeptracRunService>().requestRun(RunReason.FILE_CHANGE)
    }

    private fun changedPaths(event: VFileEvent): List<String> = when (event) {
        is VFileMoveEvent -> listOf(event.oldPath, event.newPath)
        is VFilePropertyChangeEvent -> if (event.isRename) listOf(event.oldPath, event.newPath) else emptyList()
        else -> listOf(event.path)
    }

    /** A new or deleted folder comes as one event, without events for the files inside. */
    private fun isFolder(event: VFileEvent): Boolean =
        if (event is VFileCreateEvent) event.isDirectory else event.file?.isDirectory == true

    private fun isWatched(path: String, isFolder: Boolean, configs: List<String>, folders: List<String>): Boolean {
        val containing = folders.filter { FileUtil.isAncestor(it, path, false) }
        if (containing.isEmpty()) return false

        val name = path.substringAfterLast('/')
        if (!isFolder) {
            if (name in configs) return true
            if (!name.endsWith(".php", ignoreCase = true) && !DEPTRAC_CONFIG.matches(name)) return false
        }
        val end = if (isFolder) "/" else ""
        return containing.any { !NOT_WRITTEN_HERE.containsMatchIn(path.removePrefix(it) + end) } && !isExcluded(path)
    }

    /** Nothing is left at the path of a deleted or renamed file, so the closest folder above answers for it. */
    private fun isExcluded(path: String): Boolean {
        val closest = generateSequence(path) { it.substringBeforeLast('/', "").ifEmpty { null } }
            .firstNotNullOfOrNull(LocalFileSystem.getInstance()::findFileByPath)
        return closest != null && ProjectFileIndex.getInstance(project).isExcluded(closest)
    }

    private companion object {
        val DEPTRAC_CONFIG = Regex("""(deptrac|depfile).*\.ya?ml""")

        /** Folders of packages, tools and framework caches: their PHP files change without anybody writing code. */
        val NOT_WRITTEN_HERE = Regex("""/(\.[^/]+|vendor|node_modules|var/cache|storage/framework)/""")
    }
}
