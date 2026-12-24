package io.github.dykyiroman.layerfence.settings

/** One folder as this computer sees it and as Deptrac sees it, for example inside a container. */
data class PathMapping(
    var localPath: String = "",
    var remotePath: String = "",
)
