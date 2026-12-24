package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.util.io.FileUtil
import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.runner.PathMapper
import io.github.dykyiroman.layerfence.settings.PathMapping
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Whether the files named in a report exist on this computer.
 *
 * @property suggestion a mapping under which more of them would be found.
 */
internal data class PathCheck(val total: Int, val found: Int, val suggestion: PathMapping? = null) {
    companion object {
        /**
         * [roots] are the local folders a container folder may stand for, for example the project root and the
         * working directory. Does disk work.
         */
        fun of(report: DeptracReport, mappings: List<PathMapping>, workingDirectory: Path, roots: List<Path>): PathCheck {
            val reported = (report.violations.map { it.file } + report.notices.mapNotNull { it.file }).distinct()
            fun missingWith(pairs: List<PathMapping>): List<String> {
                val mapper = PathMapper(pairs)
                return reported.filterNot { isFile(workingDirectory, mapper.toLocal(it)) }
            }

            val missing = missingWith(mappings)
            val found = reported.size - missing.size
            val suggestion = PathMappingSuggestion.suggest(missing, roots, anyFound = found > 0)
                // It takes the place of a mapping of the same folder, so it has to be a gain on the whole.
                ?.takeIf { missingWith(it.addedTo(mappings)).size < missing.size }
            return PathCheck(reported.size, found, suggestion)
        }

        private fun isFile(folder: Path, path: String): Boolean = try {
            Files.isRegularFile(folder.resolve(path))
        } catch (_: InvalidPathException) {
            false
        }
    }
}

/** Guesses which folder of the report is which folder of this computer. */
internal object PathMappingSuggestion {
    /** Enough files to tell a real pair from a chance hit, few enough to stay quick. */
    private const val SAMPLE = 30

    /** [remote] stands for [local]; [depth] counts the folders cut from the reported path. */
    private data class Candidate(val remote: String, val local: Path, val depth: Int)

    /**
     * Cuts folders off the start of each path that was not found until the rest is a file under one of the
     * [roots]. The pair that explains the most of the [missing] files wins; it must explain more than half of
     * them. When other files are found already, one file is not enough: a name such as `index.php` turns up
     * by chance.
     */
    fun suggest(missing: List<String>, roots: List<Path>, anyFound: Boolean = false): PathMapping? {
        val sample = missing.filter { it.startsWith("/") || WINDOWS_ROOT.containsMatchIn(it) }.take(SAMPLE)
        val candidates = LinkedHashSet<Candidate>()
        for (path in sample) {
            val parts = parts(path)
            // The first part stays on the remote side: the root of the container is nobody's project.
            for (depth in 1 until parts.size) {
                val rest = parts.drop(depth).joinToString("/")
                for (root in roots) {
                    if (exists(root, rest)) candidates += Candidate(remoteFolder(path, parts.take(depth)), root, depth)
                }
            }
        }
        val scored = candidates.map { it to score(it, sample) }
        // On a tie the shortest remote folder wins: it leaves the longest part of the path to agree.
        val best = scored.maxWithOrNull(compareBy<Pair<Candidate, Int>>({ it.second }, { -it.first.depth }))
            ?: return null
        val (candidate, score) = best
        if (score * 2 <= sample.size || anyFound && score < 2) return null
        val local = FileUtil.toSystemIndependentName(candidate.local.toString())
        return if (local == candidate.remote) null else PathMapping(local, candidate.remote)
    }

    private fun score(candidate: Candidate, sample: List<String>): Int {
        val prefix = candidate.remote.trimEnd('/') + "/"
        return sample.count { it.startsWith(prefix) && exists(candidate.local, it.substring(prefix.length)) }
    }

    private fun parts(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }

    private fun remoteFolder(path: String, parts: List<String>): String =
        (if (path.startsWith("/")) "/" else "") + parts.joinToString("/")

    private fun exists(root: Path, rest: String): Boolean = try {
        rest.isNotEmpty() && Files.isRegularFile(root.resolve(rest))
    } catch (_: InvalidPathException) {
        false
    }

    private val WINDOWS_ROOT = Regex("""^[A-Za-z]:/""")
}

/** [mappings] with this one in place of any other mapping of the same remote folder. */
internal fun PathMapping.addedTo(mappings: List<PathMapping>): List<PathMapping> =
    mappings.filterNot { it.remotePath.trim() == remotePath } + this
