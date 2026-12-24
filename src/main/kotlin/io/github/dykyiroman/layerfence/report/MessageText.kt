package io.github.dykyiroman.layerfence.report

/** Takes class and layer names out of the text of a Deptrac message. */
internal object MessageText {
    data class Parts(
        val depender: String,
        val dependent: String,
        val dependerLayer: String?,
        val dependentLayer: String?,
    )

    private val forbidden = Regex("""(\S+) (?:must|should) not depend on (\S+) \((.+)\)""")
    private val uncovered = Regex("""(\S+) has uncovered dependency on (\S+) \((.+)\)""")
    private const val LAYER_SEPARATOR = " on "

    fun split(message: String): Parts? {
        forbidden.matchEntire(message)?.destructured?.let { (depender, dependent, layers) ->
            // Layer names may contain " on " themselves; then there is no telling where one ends.
            val names = layers.split(LAYER_SEPARATOR).takeIf { it.size == 2 }
            return Parts(depender, dependent, names?.get(0), names?.get(1))
        }
        uncovered.matchEntire(message)?.destructured?.let { (depender, dependent, layer) ->
            return Parts(depender, dependent, layer, null)
        }
        return null
    }
}
