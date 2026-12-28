package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.ide.ActivityTracker
import com.intellij.ide.CommonActionsManager
import com.intellij.ide.DefaultTreeExpander
import com.intellij.ide.util.treeView.TreeState
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.PlatformDataKeys
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.InlineBanner
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TreeSpeedSearch
import com.intellij.ui.components.JBLabel
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.EditSourceOnDoubleClickHandler
import com.intellij.util.EditSourceOnEnterKeyHandler
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.text.DateFormatUtil
import com.intellij.util.ui.JBUI
import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.analysis.DeptracRunService
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.store.ReportListener
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.ReportStore
import java.awt.BorderLayout
import java.awt.event.HierarchyEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.ToolTipManager
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

/** The content of the tool window. It shows the [PanelState] of the latest snapshot and works nothing out. */
internal class ViolationsPanel(private val project: Project) :
    SimpleToolWindowPanel(false, true), UiDataProvider, Disposable {

    private val treeModel = DefaultTreeModel(DefaultMutableTreeNode(ROOT_ID))

    /** Rows are told apart by an id, which nothing that reads the tree as text may get to see. */
    val tree = object : Tree(treeModel) {
        override fun convertValueToText(
            value: Any?,
            selected: Boolean,
            expanded: Boolean,
            leaf: Boolean,
            row: Int,
            hasFocus: Boolean,
        ): String = ((value as? DefaultMutableTreeNode)?.userObject as? ViolationNode)?.text.orEmpty()
    }
    val banners = JPanel()
    val status = JBLabel()

    /** What is on the screen; null until the first state has been built. */
    var shown: PanelState? = null
        private set

    var showDetails: (String) -> Unit = { DetailsDialog(project, it).show() }
    var configure: () -> Unit = { openSettings(project) }

    private val navigator = Navigator(project)

    /** What [showNew] was asked for before there was a row to show. */
    private var wanted = emptySet<String>()

    /** One thread, so that states arrive in the order of the changes. */
    private val builder = AppExecutorUtil.createBoundedApplicationPoolExecutor("LayerFence tool window", 1)

    @Volatile
    private var disposed = false

    init {
        setUpTree()
        setUpToolbar()

        banners.layout = BoxLayout(banners, BoxLayout.Y_AXIS)
        status.border = JBUI.Borders.empty(3, 8)
        val content = JPanel(BorderLayout())
        content.add(banners, BorderLayout.NORTH)
        content.add(ScrollPaneFactory.createScrollPane(tree, true), BorderLayout.CENTER)
        content.add(status, BorderLayout.SOUTH)
        setContent(content)

        project.messageBus.connect(this).subscribe(ReportListener.TOPIC, ReportListener { refresh() })
        // Trust and settings can change without a new report, so look again whenever the panel comes into view.
        addHierarchyListener {
            if (it.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L && isShowing) refresh()
        }
        refresh()
    }

    /**
     * Opens, selects and scrolls to the first new violation with one of these messages of Deptrac, now or as soon
     * as its row is there.
     */
    fun showNew(messages: Set<String>) {
        val listed = project.service<ReportStore>().snapshot.violations
            .any { it.isNew && it.violation.message in messages }
        wanted = if (selectNew(messages) || !listed) emptySet() else messages
    }

    private fun selectNew(messages: Set<String>): Boolean {
        // Not the root of the last state built: the tree keeps the old one while the rows stay the same.
        val node = (treeModel.root as DefaultMutableTreeNode).preorderEnumeration().asSequence()
            .map { it as DefaultMutableTreeNode }
            .firstOrNull { row -> (row.userObject as? ViolationNode)?.let { it.isNew && it.tooltip in messages } == true }
            ?: return false
        val path = TreePath(node.path)
        tree.selectionPath = path
        tree.scrollPathToVisible(path)
        return true
    }

    /** Takes the snapshot here, builds the rows in the background and shows them back on the UI thread. */
    fun refresh() {
        val snapshot = project.service<ReportStore>().snapshot
        val blocked = project.service<DeptracRunService>().blockedBy()
        builder.execute {
            if (disposed) return@execute
            val (state, root) = prepare(snapshot, blocked)
            ApplicationManager.getApplication().invokeLater({ if (!disposed) show(state, root) }, project.disposed)
        }
    }

    /** Thousands of rows take a while, so this must not run on the UI thread. */
    private fun prepare(snapshot: ReportSnapshot, blocked: FailureKind?): Pair<PanelState, DefaultMutableTreeNode> {
        check(!ApplicationManager.getApplication().isDispatchThread) { "Keep building the tree off the UI thread" }
        val state = PanelModel(project.basePath, ::formatTime).state(snapshot, blocked)
        val root = DefaultMutableTreeNode(ROOT_ID)
        state.nodes.forEach { root.add(treeNode(it)) }
        return state to root
    }

    private fun treeNode(node: ViolationNode): DefaultMutableTreeNode {
        val result = DefaultMutableTreeNode(node)
        node.children.forEach { result.add(treeNode(it)) }
        return result
    }

    private fun show(state: PanelState, root: DefaultMutableTreeNode) {
        showTree(state, root)
        showEmptyText(state)
        showBanners(state)
        status.text = state.status
        status.toolTipText = state.status.ifEmpty { null }
        status.isVisible = state.status.isNotEmpty()
        shown = state
        // Run and Stop would otherwise keep their old state until the mouse moves.
        ActivityTracker.getInstance().inc()
        revalidate()
        repaint()
        if (wanted.isNotEmpty()) showNew(wanted)
    }

    /** Open rows and the selection stay; rows that were not there before open as on the first show. */
    private fun showTree(state: PanelState, root: DefaultMutableTreeNode) {
        val before = shown?.nodes.orEmpty()
        if (state.nodes == before) return
        val treeState = TreeState.createOn(tree)
        val selected = selectedNode()?.id
        val known = HashSet<String>()
        fun remember(node: ViolationNode) {
            known += node.id
            node.children.forEach(::remember)
        }
        before.forEach(::remember)

        treeModel.setRoot(root)
        if (before.isNotEmpty()) treeState.applyTo(tree)
        if (state.expandByDefault) expandNew(TreePath(root), known)
        if (selected != null) select(root, selected)
    }

    private fun selectedNode() =
        (tree.selectionPath?.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? ViolationNode

    /** `TreeState` does not bring the selection back after the root has been replaced. */
    private fun select(root: DefaultMutableTreeNode, id: String) {
        val node = root.depthFirstEnumeration().asSequence()
            .map { it as DefaultMutableTreeNode }
            .firstOrNull { (it.userObject as? ViolationNode)?.id == id }
            ?: return
        tree.selectionPath = TreePath(node.path)
    }

    private fun expandNew(path: TreePath, known: Set<String>) {
        val node = path.lastPathComponent as DefaultMutableTreeNode
        for (child in node.children()) {
            val childPath = path.pathByAddingChild(child)
            val row = (child as DefaultMutableTreeNode).userObject as ViolationNode
            if (row.children.isEmpty()) continue
            if (row.id !in known) tree.expandPath(childPath)
            expandNew(childPath, known)
        }
    }

    private fun showEmptyText(state: PanelState) {
        val empty = tree.emptyText
        empty.clear()
        state.emptyText.lines.forEachIndexed { index, line ->
            if (index == 0) empty.appendText(line) else empty.appendLine(line)
        }
        state.emptyText.links.forEachIndexed { index, link ->
            val action = { run(link, state.details) }
            if (index == 0) {
                empty.appendLine(label(link), SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { action() }
            } else {
                empty.appendText("   ")
                empty.appendText(label(link), SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { action() }
            }
        }
    }

    private fun showBanners(state: PanelState) {
        banners.removeAll()
        state.banners.forEach { banner ->
            val color =
                if (banner.isError) EditorNotificationPanel.Status.Error else EditorNotificationPanel.Status.Warning
            // The banner reads its text as HTML, and names of config files come from the project.
            val component = InlineBanner(StringUtil.escapeXmlEntities(banner.text), color)
            component.showCloseButton(false)
            banner.links.forEach { link -> component.addAction(label(link)) { run(link, state.details) } }
            banners.add(component)
        }
        banners.isVisible = state.banners.isNotEmpty()
    }

    private fun label(link: PanelLink) = when (link) {
        PanelLink.RUN -> message("toolwindow.run")
        PanelLink.CONFIGURE -> message("toolwindow.configure")
        PanelLink.DETAILS -> message("toolwindow.showDetails")
    }

    fun run(link: PanelLink, details: String) {
        when (link) {
            PanelLink.RUN -> runAnalysis(project)
            PanelLink.CONFIGURE -> {
                configure()
                refresh()
            }
            PanelLink.DETAILS -> showDetails(details)
        }
    }

    override fun uiDataSnapshot(sink: DataSink) {
        super.uiDataSnapshot(sink)
        val rows = tree.selectionRows?.sorted().orEmpty().mapNotNull {
            (tree.getPathForRow(it)?.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? ViolationNode
        }
        sink[PlatformDataKeys.COPY_PROVIDER] = RowCopyProvider(rows)
        val target = selectedNode()?.target ?: return
        sink.lazy(CommonDataKeys.NAVIGATABLE) { navigator.navigatable(target) }
    }

    private fun setUpTree() {
        tree.isRootVisible = false
        tree.showsRootHandles = true
        tree.cellRenderer = ViolationCellRenderer()
        ToolTipManager.sharedInstance().registerComponent(tree)
        TreeSpeedSearch.installOn(tree, false) { path: TreePath ->
            ((path.lastPathComponent as DefaultMutableTreeNode).userObject as? ViolationNode)?.text.orEmpty()
        }
        EditSourceOnDoubleClickHandler.install(tree)
        EditSourceOnEnterKeyHandler.install(tree)
    }

    private fun setUpToolbar() {
        val actions = ActionManager.getInstance()
        val expander = DefaultTreeExpander(tree)
        val common = CommonActionsManager.getInstance()
        val group = DefaultActionGroup()
        group.add(actions.getAction("LayerFence.Run"))
        group.add(actions.getAction("LayerFence.Stop"))
        group.addSeparator()
        group.add(common.createExpandAllAction(expander, tree))
        group.add(common.createCollapseAllAction(expander, tree))
        group.addSeparator()
        group.add(actions.getAction("LayerFence.MarkAllAsSeen"))
        group.add(actions.getAction("LayerFence.Configure"))
        val toolbar = actions.createActionToolbar("LayerFenceToolWindow", group, false)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)
    }

    private fun formatTime(time: Instant): String {
        val today = LocalDate.now() == LocalDate.ofInstant(time, ZoneId.systemDefault())
        val millis = time.toEpochMilli()
        return if (today) DateFormatUtil.formatTime(millis) else DateFormatUtil.formatDateTime(millis)
    }

    override fun dispose() {
        disposed = true
        builder.shutdown()
    }

    private companion object {
        const val ROOT_ID = "root"
    }
}
