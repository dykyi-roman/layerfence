package io.github.dykyiroman.layerfence.setup

import com.intellij.icons.AllIcons
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.asContextElement
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.ToolbarDecorator
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.ui.components.panels.VerticalLayout
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.COLUMNS_SHORT
import com.intellij.ui.dsl.builder.LabelPosition
import com.intellij.ui.dsl.builder.Row
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.runner.DeptracExecution
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.settings.PathMapping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Rectangle
import java.nio.file.Path
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel
import javax.swing.SwingUtilities
import javax.swing.event.DocumentEvent
import javax.swing.table.DefaultTableModel

/**
 * The components of the settings page. What they show and mean is decided elsewhere; [dispose] stops the
 * background work. UI thread only.
 */
internal class SettingsPage(private val project: Project) {
    val command = JBTextField()
    val workingDirectory = TextFieldWithBrowseButton()
    val configs = DefaultTableModel(arrayOf(message("settings.configs.column")), 0)
    val mappings = DefaultTableModel(
        arrayOf(message("settings.mappings.remote"), message("settings.mappings.local")),
        0,
    )
    val timeout = JSpinner(
        SpinnerNumberModel(
            LayerFenceSettings.DEFAULT_TIMEOUT_SECONDS,
            SettingsValues.MIN_TIMEOUT,
            SettingsValues.MAX_TIMEOUT,
            10,
        ),
    )
    val runOnChange = JBCheckBox(message("settings.runOnChange"))
    val reportSkipped = JBCheckBox(message("settings.reportSkipped"))
    val testButton = JButton(message("settings.test.button"))

    /** Offers made from what was found in the project. */
    val foundDeptrac = column()
    val foundConfigs = column()
    val answerPanel = column()

    private val configTable = table(configs)
    private val mappingTable = table(mappings)
    private var files = ProjectFiles()
    private var scanJob: Job? = null
    private var testJob: Job? = null

    private lateinit var terminalRow: Row
    private lateinit var clashRow: Row

    val component: DialogPanel = build()

    init {
        configTable.emptyText.text = message("settings.configs.empty")
        mappingTable.emptyText.text = message("settings.mappings.empty")
        command.document.addDocumentListener(onChange { showOffers() })
        workingDirectory.textField.document.addDocumentListener(onChange { showOffers() })
        configs.addTableModelListener { showOffers() }
        testButton.addActionListener { test() }
        showOffers()
    }

    private fun build(): DialogPanel {
        workingDirectory.addBrowseFolderListener(
            project,
            FileChooserDescriptorFactory.singleDir().withTitle(message("settings.directory.chooser")),
        )
        // No row may be as wide as its text: a page wider than the settings window has to be scrolled sideways.
        return panel {
            row(message("settings.command.label")) {
                cell(command).columns(COLUMNS_SHORT).align(AlignX.FILL)
                    .comment(message("settings.command.comment"), COMMENT_WIDTH)
            }
            terminalRow = row("") {
                icon(AllIcons.General.Warning)
                label(message("settings.command.terminal"))
                link(message("settings.command.removeTerminal")) {
                    command.text = CommandCheck.withoutTerminal(command.text)
                }
            }
            row("") { cell(foundDeptrac) }
            row(message("settings.directory.label")) {
                cell(workingDirectory).columns(COLUMNS_SHORT).align(AlignX.FILL)
                    .comment(message("settings.directory.comment"), COMMENT_WIDTH)
            }
            row {
                cell(decorated(configTable, configs)).align(AlignX.FILL)
                    .label(message("settings.configs.label"), LabelPosition.TOP)
                    .comment(message("settings.configs.comment"))
            }
            clashRow = row {
                icon(AllIcons.General.Warning)
                text(message("settings.configs.clash"), COMMENT_WIDTH)
            }
            row { cell(foundConfigs) }
            row {
                cell(decorated(mappingTable, mappings)).align(AlignX.FILL)
                    .label(message("settings.mappings.label"), LabelPosition.TOP)
                    .comment(message("settings.mappings.comment"))
            }
            row(message("settings.timeout.label")) {
                cell(timeout).comment(message("settings.timeout.comment"))
            }
            row { cell(runOnChange).comment(message("settings.runOnChange.comment")) }
            row { cell(reportSkipped) }
            row { cell(testButton).comment(message("settings.test.comment")) }
            row { cell(answerPanel).align(AlignX.FILL) }
        }
    }

    /** The values as they are on the screen, including a table cell that is still being typed. */
    fun values(): SettingsValues = SettingsValues(
        command.text,
        workingDirectory.text,
        (0 until configs.rowCount).map { cellText(configTable, it, 0) },
        (0 until mappings.rowCount).map {
            PathMapping(localPath = cellText(mappingTable, it, 1), remotePath = cellText(mappingTable, it, 0))
        },
        timeout.value as Int,
        runOnChange.isSelected,
        reportSkipped.isSelected,
    )

    fun setValues(values: SettingsValues) {
        stopEditing()
        command.text = values.command
        command.caretPosition = 0
        workingDirectory.text = values.workingDirectory
        configs.rowCount = 0
        values.configFiles.forEach { configs.addRow(arrayOf(it)) }
        mappings.rowCount = 0
        values.pathMappings.forEach { mappings.addRow(arrayOf(it.remotePath, it.localPath)) }
        timeout.value = values.timeoutSeconds
        runOnChange.isSelected = values.runOnChange
        reportSkipped.isSelected = values.reportSkipped
    }

    fun stopEditing() {
        configTable.cellEditor?.stopCellEditing()
        mappingTable.cellEditor?.stopCellEditing()
    }

    /** Looks through the project in the background. Nothing is filled in until the user asks for it. */
    fun scan() {
        val root = project.basePath ?: return
        scanJob = project.service<SettingsScope>().scope.launch(Dispatchers.IO) {
            val found = ProjectScan.scan(Path.of(root))
            // Only components of this page change, so it may happen under any dialog.
            withContext(Dispatchers.EDT + ModalityState.any().asContextElement()) {
                files = found
                showOffers()
            }
        }
    }

    fun dispose() {
        scanJob?.cancel()
        testJob?.cancel()
    }

    private fun test() {
        testJob?.cancel()
        testButton.isEnabled = false
        val cancel = ActionLink(message("settings.test.cancel")) { cancelTest() }
        showUnderTheButton(listOf(row(JBLabel(message("settings.test.running")), cancel)))
        val run = values().normalized().toRunSettings()
        // The dialog is modal: without its modality the answer would wait until it is closed.
        val modality = ModalityState.stateForComponent(testButton).asContextElement()
        testJob = project.service<SettingsScope>().scope.launch {
            val answer = SettingsTestRun.answer(project, run)
            withContext(Dispatchers.EDT + modality) {
                testButton.isEnabled = true
                show(answer)
            }
        }
    }

    private fun cancelTest() {
        testJob?.cancel()
        testButton.isEnabled = true
        show(null)
    }

    fun show(answer: TestAnswer?) {
        if (answer == null) return show(answerPanel, emptyList())
        val icon = when (answer.level) {
            TestAnswer.Level.OK -> AllIcons.General.InspectionsOK
            TestAnswer.Level.WARNING -> AllIcons.General.Warning
            TestAnswer.Level.ERROR -> AllIcons.General.Error
        }
        val components = mutableListOf<JComponent>(
            JBLabel(answer.title, icon, JBLabel.LEADING).apply { font = JBUI.Fonts.label().asBold() },
        )
        answer.lines.forEach { line ->
            components += wrapped(line)
            // The link belongs right under the line that describes the mapping.
            val mapping = answer.suggestion ?: return@forEach
            if (line == TestAnswer.suggestionLine(mapping)) {
                components += leading(ActionLink(message("settings.test.useSuggestion")) { use(mapping) })
            }
        }
        if (answer.details.isNotEmpty()) {
            val details = JBTextArea(answer.details).apply {
                isEditable = false
                lineWrap = true
                border = JBUI.Borders.empty(4)
                caretPosition = 0
            }
            components += JBScrollPane(details).apply {
                // A short message needs no more room than it takes.
                if (answer.details.length > SHORT_DETAILS || answer.details.lines().size > SHORT_DETAILS_LINES) {
                    preferredSize = JBUI.size(TEXT_WIDTH, DETAILS_HEIGHT)
                }
            }
        }
        showUnderTheButton(components)
    }

    /** The button may be at the lower edge of the window: without scrolling, what appears under it is out of sight. */
    private fun showUnderTheButton(components: List<JComponent>) {
        show(answerPanel, components)
        SwingUtilities.invokeLater { answerPanel.scrollRectToVisible(Rectangle(answerPanel.size)) }
    }

    private fun use(mapping: PathMapping) {
        stopEditing()
        val changed = mapping.addedTo(values().pathMappings)
        mappings.rowCount = 0
        changed.forEach { mappings.addRow(arrayOf(it.remotePath, it.localPath)) }
        // The answer on the screen is about the old table.
        test()
    }

    /** Warnings about what is typed, and offers from the scan that are not taken yet. */
    private fun showOffers() {
        terminalRow.visible(CommandCheck.asksForTerminal(command.text))
        val listed = (0 until configs.rowCount).map { cellText(configTable, it, 0).trim() }
        clashRow.visible(listed.any { it.isNotEmpty() } && CommandCheck.namesConfigFile(command.text))

        val root = project.basePath?.let(Path::of) ?: return
        val directory = DeptracExecution.workingDirectory(project, workingDirectory.text)
        // Only into an empty field: one click must not wipe what was typed.
        val installations = files.deptracFolders
            .takeIf { command.text.isBlank() }
            .orEmpty()
            .take(OFFERS)
            .flatMap { folder ->
                val relative = ProjectScan.relative(root, folder)
                val name = relative.ifEmpty { message("settings.projectRoot") }
                listOf(
                    JBLabel(message("settings.command.found", short(name))).apply { toolTipText = name },
                    leading(
                        ActionLink(message("settings.command.use")) {
                            workingDirectory.text = relative
                            command.text = LOCAL_COMMAND
                        },
                    ),
                )
            }
        show(foundDeptrac, installations)

        val offered = directory?.let { from -> files.configs.map { ProjectScan.relative(from, it) } }
            .orEmpty()
            .filterNot { it in listed }
        val links = offered.take(OFFERS).map { path ->
            leading(
                ActionLink(message("settings.configs.add", short(path))) { configs.addRow(arrayOf(path)) }
                    .apply { toolTipText = path },
            )
        }
        val more = offered.size - links.size
        val header = if (links.isEmpty()) emptyList() else listOf(JBLabel(message("settings.configs.found")))
        val rest = if (more > 0) listOf(JBLabel(message("settings.configs.more", more))) else emptyList()
        show(foundConfigs, header + links + rest)
    }

    private fun show(container: JPanel, components: List<JComponent>) {
        container.removeAll()
        components.forEach(container::add)
        container.isVisible = components.isNotEmpty()
        container.revalidate()
        container.repaint()
    }

    private fun decorated(table: JBTable, model: DefaultTableModel): JPanel =
        ToolbarDecorator.createDecorator(table)
            .setAddAction {
                stopEditing()
                model.addRow(arrayOfNulls<Any>(model.columnCount))
                val added = model.rowCount - 1
                table.selectionModel.setSelectionInterval(added, added)
                table.editCellAt(added, 0)
                table.editorComponent?.requestFocusInWindow()
            }
            .setRemoveAction {
                val selected = table.selectedRows.sortedDescending()
                table.cellEditor?.cancelCellEditing()
                selected.forEach(model::removeRow)
            }
            .disableUpDownActions()
            .createPanel()
            .apply {
                preferredSize = JBUI.size(TEXT_WIDTH, TABLE_HEIGHT)
                minimumSize = preferredSize
            }

    private fun table(model: DefaultTableModel) = JBTable(model).apply {
        tableHeader.reorderingAllowed = false
        putClientProperty("terminateEditOnFocusLost", true)
    }

    private fun cellText(table: JBTable, row: Int, column: Int): String {
        val typed = table.isEditing && table.editingRow == row && table.editingColumn == column
        val value = if (typed) table.cellEditor.cellEditorValue else table.model.getValueAt(row, column)
        return value?.toString().orEmpty()
    }

    private fun short(path: String) = StringUtil.shortenPathWithEllipsis(path, PATH_LENGTH, true)

    private fun column() = JPanel(VerticalLayout(JBUI.scale(4))).apply { isOpaque = false }

    /** Keeps a link or a label at its own width in a column. */
    private fun leading(component: JComponent): JComponent = row(component)

    private fun row(vararg components: JComponent) =
        JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEADING, 0, 0)).apply {
            isOpaque = false
            components.forEachIndexed { index, component ->
                if (index > 0) component.border = JBUI.Borders.emptyLeft(8)
                add(component)
            }
        }

    private fun wrapped(text: String) = JBTextArea(text).apply {
        isEditable = false
        isOpaque = false
        lineWrap = true
        wrapStyleWord = true
        border = JBUI.Borders.empty()
        font = JBUI.Fonts.label()
        foreground = UIUtil.getLabelForeground()
        // A wrapping text reports its height for the width it already has.
        setSize(JBUI.scale(TEXT_WIDTH), Short.MAX_VALUE.toInt())
    }

    private fun onChange(action: () -> Unit) = object : DocumentAdapter() {
        override fun textChanged(event: DocumentEvent) = action()
    }

    private companion object {
        const val LOCAL_COMMAND = "php vendor/bin/deptrac"
        const val OFFERS = 5

        // In characters. The usual 70 do not fit next to a label into the settings window as it first opens.
        const val COMMENT_WIDTH = 55
        const val PATH_LENGTH = 45
        const val TEXT_WIDTH = 500
        const val TABLE_HEIGHT = 100
        const val DETAILS_HEIGHT = 120
        const val SHORT_DETAILS = 200
        const val SHORT_DETAILS_LINES = 4
    }
}
