package io.github.dykyiroman.layerfence.runner

import com.intellij.openapi.util.io.FileUtil
import io.github.dykyiroman.layerfence.settings.PathMapping

/**
 * Translates paths between this computer and the place where Deptrac runs. The longest matching folder wins,
 * a path outside all mapped folders stays as it is. Backslashes count as separators only on the local side:
 * in a container they are ordinary characters.
 */
class PathMapper(mappings: List<PathMapping>) {
    private val pairs = mappings
        .map { folder(FileUtil.toSystemIndependentName(it.localPath.trim())) to folder(it.remotePath.trim()) }
        .filter { (local, remote) -> local.isNotEmpty() && remote.isNotEmpty() }

    fun toLocal(remotePath: String): String =
        translate(remotePath, pairs.map { (local, remote) -> remote to local }) ?: remotePath

    fun toRemote(localPath: String): String =
        translate(FileUtil.toSystemIndependentName(localPath), pairs) ?: localPath

    private fun translate(path: String, directions: List<Pair<String, String>>): String? {
        val (from, to) = directions
            .filter { (from, _) -> path == from || path.startsWith(from.trimEnd('/') + "/") }
            .maxByOrNull { (from, _) -> from.length }
            ?: return null
        val rest = path.substring(from.trimEnd('/').length)
        return if (rest.isEmpty()) to else to.trimEnd('/') + rest
    }

    /** Without a trailing slash, except for the root itself. */
    private fun folder(path: String): String = path.trimEnd('/').ifEmpty { path.take(1) }
}
