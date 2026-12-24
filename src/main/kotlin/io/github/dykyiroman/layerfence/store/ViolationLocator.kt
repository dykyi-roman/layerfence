package io.github.dykyiroman.layerfence.store

import com.intellij.openapi.util.io.FileUtil
import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.runner.PathMapper
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.time.Instant

/** Finds the files of a report on this computer and reads the reported lines. Does disk work. */
internal class ViolationLocator(
    private val mapper: PathMapper,
    private val workingDirectory: Path,
    private val startedAt: Instant,
) {
    private class Source(val path: String, val found: Boolean, val lines: List<String>?)

    fun locate(violations: List<Violation>): List<LocatedViolation> {
        val sources = HashMap<String, Source>()
        return violations.map { violation ->
            val source = sources.getOrPut(violation.file) { read(violation.file) }
            val lineText = violation.line?.let { source.lines?.getOrNull(it - 1) }
            LocatedViolation(violation, source.path, source.found, lineText)
        }
    }

    fun unreadFiles(notices: List<Notice>): List<UnreadFile> = notices.mapNotNull { notice ->
        notice.file?.let(::read)?.let { UnreadFile(notice, it.path, it.found) }
    }

    private fun read(reportedPath: String): Source {
        val mapped = mapper.toLocal(reportedPath)
        val shown = FileUtil.toSystemIndependentName(mapped)
        val file = try {
            workingDirectory.resolve(mapped)
        } catch (_: InvalidPathException) {
            return Source(shown, false, null)
        }
        // Not always the reported path: `/home/me/shop` inside WSL is `\\wsl.localhost\Ubuntu\home\me\shop` here.
        val localPath = FileUtil.toSystemIndependentName(file.toString())
        // A path that is already absolute stays as reported, also a Windows one seen on another system.
        if (!Files.isRegularFile(file)) return Source(if (ABSOLUTE.containsMatchIn(shown)) shown else localPath, false, null)
        val lines = try {
            val text = String(Files.readAllBytes(file), Charsets.UTF_8)
            // Checked after reading, so that a change made meanwhile is noticed too.
            text.lines().takeIf { Files.getLastModifiedTime(file).toInstant() < startedAt }
        } catch (_: IOException) {
            null
        }
        return Source(localPath, true, lines)
    }

    private companion object {
        val ABSOLUTE = Regex("""^([A-Za-z]:)?/""")
    }
}
