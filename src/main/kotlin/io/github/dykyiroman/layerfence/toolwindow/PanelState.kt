package io.github.dykyiroman.layerfence.toolwindow

/** Everything the panel shows, worked out without any component. */
internal data class PanelState(
    val nodes: List<ViolationNode>,
    /** Shown in the middle while [nodes] is empty. */
    val emptyText: EmptyText,
    val banners: List<Banner> = emptyList(),
    val status: String = "",
    /** The original output behind "Show details"; empty when there is nothing to show. */
    val details: String = "",
    /** Whether a tree that is shown for the first time has its groups and files open. */
    val expandByDefault: Boolean = true,
)

internal enum class PanelLink { RUN, CONFIGURE, DETAILS }

internal data class EmptyText(val lines: List<String>, val links: List<PanelLink> = emptyList())

internal data class Banner(val isError: Boolean, val text: String, val links: List<PanelLink> = emptyList())

internal enum class NodeKind { UNREAD_GROUP, UNREAD_FILE, LAYER_GROUP, OTHER_GROUP, FILE, VIOLATION }

/** Where a node leads: [line] starts at 1, [lineText] is that line as Deptrac saw it. */
internal data class Target(val path: String, val line: Int?, val lineText: String? = null)

/**
 * @property id the same for the same thing in two reports, so that open rows and the selection survive.
 * @property grey the secondary text behind [text].
 * @property copy what copying the row puts on the clipboard.
 * @property tooltip for a violation the message of Deptrac.
 * @property dimmed the whole row is grey: Deptrac does not count it as a violation.
 * @property isNew the violation of this row is a new one.
 */
internal data class ViolationNode(
    val kind: NodeKind,
    val id: String,
    val text: String,
    val grey: String = "",
    val copy: String = text,
    val tooltip: String? = null,
    val dimmed: Boolean = false,
    val isNew: Boolean = false,
    val count: Int? = null,
    val target: Target? = null,
    val children: List<ViolationNode> = emptyList(),
) {
    /** `TreeState` tells rows apart by this text. */
    override fun toString(): String = id
}
