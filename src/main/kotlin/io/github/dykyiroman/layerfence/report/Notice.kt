package io.github.dykyiroman.layerfence.report

/** Something Deptrac or PHP printed around the report, for example about a file that could not be read. */
data class Notice(
    val message: String,
    val file: String? = null,
    val line: Int? = null,
)
