package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.icons.AllIcons
import com.intellij.ide.projectView.ProjectView
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindow
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.terminal.frontend.view.TerminalViewSessionState
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeTerminals
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import javax.swing.DefaultListModel
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel

/**
 * OpenCode 工具窗首页底部的 Code Notes 区域（仿 Air：不单独占一个工具窗标签页）。
 *
 * - 每条 note 在添加时归属一个目标：已有 session 或 New session
 * - 已有 session 的 notes 按 session 分组，组头 `Send` 一次批量发送该组全部 notes
 * - 每条 New session note 是独立发送单元（标签统一为 New session），各自 `Send` 新建一个会话并只发这一条
 * - 右侧操作列固定宽度（分组头和 note 行对齐）；文本超出时省略文本，不撑宽面板
 * - 发送成功后移除对应 notes 并同步移除编辑器里的高亮/图标
 */
internal class CodeNotesSection(
    private val project: Project,
    private val toolWindow: ToolWindow,
    private val openSession: (OpenCodeSession) -> TerminalToolWindowTab?,
    private val openNewSession: () -> TerminalToolWindowTab?,
    private val onVisibilityChanged: (Boolean) -> Unit = {},
) {
    private data class Group(
        val key: String,
        val title: String,
        val notes: List<CodeNote>,
        val session: OpenCodeSession?,
        val isNewSession: Boolean,
        val sendable: Boolean,
    )

    private sealed interface Row {
        data class Header(val group: Group) : Row
        data class NoteRow(val note: CodeNote) : Row
    }

    private val service = CodeNotesService.getInstance(project)
    private val store = OpenCodeSessionsStore.getInstance(project)
    private val model = DefaultListModel<Row>()

    private val titleLabel = JBLabel().apply {
        foreground = JBUI.CurrentTheme.ContextHelp.FOREGROUND
        font = font.deriveFont(Font.PLAIN, font.size2D - 1f)
    }

    private val list: JBList<Row> = object : JBList<Row>(model) {
        override fun getToolTipText(event: MouseEvent): String? {
            val index = locationToIndex(event.point)
            if (index < 0) return null
            val bounds = getCellBounds(index, index) ?: return null
            if (!bounds.contains(event.point)) return null
            return when (val row = model.getElementAt(index)) {
                is Row.Header -> when {
                    !row.group.sendable -> "This session no longer exists. Delete the notes and add them again."
                    row.group.isNewSession -> "Create a new OpenCode session and send this note"
                    else -> "Send all ${row.group.notes.size} code note(s) to ${row.group.title}"
                }
                is Row.NoteRow -> {
                    if (event.x >= width - JBUI.scale(ACTION_COLUMN_WIDTH)) {
                        "Delete code note"
                    } else {
                        val note = row.note
                        when (val scope = note.scope) {
                            is CodeNoteScope.Lines -> {
                                val lines = if (scope.startLine == scope.endLine) {
                                    "Line ${scope.startLine}"
                                } else {
                                    "Lines ${scope.startLine}-${scope.endLine}"
                                }
                                buildString {
                                    append(scope.filePath).append(" — ").append(lines).append('\n')
                                    append(note.text).append("\n\n")
                                    append("Quoted code:\n").append(scope.quotedCode)
                                }
                            }
                            is CodeNoteScope.Paths -> buildString {
                                append(note.text).append("\n\n")
                                append(scope.paths.joinToString("\n"))
                            }
                        }
                    }
                }
            }
        }
    }.apply {
        val self = this
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        border = JBUI.Borders.empty()
        cellRenderer = RowCellRenderer()
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1) return
                val index = self.locationToIndex(e.point)
                if (index < 0) return
                val bounds = self.getCellBounds(index, index) ?: return
                if (!bounds.contains(e.point)) return
                when (val row = model.getElementAt(index)) {
                    is Row.Header -> {
                        if (row.group.sendable && e.x >= self.width - JBUI.scale(ACTION_COLUMN_WIDTH)) {
                            sendGroup(row.group)
                        }
                    }
                    is Row.NoteRow -> {
                        if (e.x >= self.width - JBUI.scale(ACTION_COLUMN_WIDTH)) {
                            service.remove(row.note.id)
                        } else if (e.clickCount == 2) {
                            openNote(row.note)
                        }
                    }
                }
            }

            override fun mouseExited(e: MouseEvent) {
                self.cursor = Cursor.getDefaultCursor()
                if (hoverIndex != -1) {
                    hoverIndex = -1
                    self.repaint()
                }
            }
        })
        addMouseMotionListener(object : MouseMotionAdapter() {
            override fun mouseMoved(e: MouseEvent) {
                val index = self.locationToIndex(e.point)
                    .takeIf { self.getCellBounds(it, it)?.contains(e.point) == true }
                    ?: -1
                val clickable = if (index < 0) {
                    false
                } else {
                    when (val row = model.getElementAt(index)) {
                        is Row.Header -> row.group.sendable && e.x >= self.width - JBUI.scale(ACTION_COLUMN_WIDTH)
                        is Row.NoteRow -> e.x >= self.width - JBUI.scale(ACTION_COLUMN_WIDTH)
                    }
                }
                self.cursor = if (clickable) {
                    Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                } else {
                    Cursor.getDefaultCursor()
                }
                if (index != hoverIndex) {
                    hoverIndex = index
                    self.repaint()
                }
            }
        })
    }

    private val scrollPane = JBScrollPane(list).apply {
        border = JBUI.Borders.empty()
        horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
    }

    private val component = JPanel(BorderLayout()).apply {
        isOpaque = false
        border = JBUI.Borders.customLine(JBColor.border(), 1, 0, 0, 0)
        add(JPanel(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty(6, 12, 4, 12)
            add(titleLabel, BorderLayout.WEST)
        }, BorderLayout.NORTH)
        add(scrollPane, BorderLayout.CENTER)
    }

    private var hoverIndex = -1

    init {
        service.addListener {
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) refresh()
            }
        }
        store.addListener {
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) refresh()
            }
        }
        // 列表宽度固定为 viewport 宽度，阻止长文本撑宽 JList 造成横向溢出
        scrollPane.viewport.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = updateListWidth()
        })
        refresh()
    }

    fun component(): JPanel = component

    private fun updateListWidth() {
        val width = scrollPane.viewport.width
        if (width > 0 && list.fixedCellWidth != width) {
            list.fixedCellWidth = width
            list.revalidate()
            list.repaint()
        }
    }

    private fun refresh() {
        val notes = service.all()
        val rows = buildRows(notes)
        model.clear()
        rows.forEach { model.addElement(it) }
        titleLabel.text = "Code Notes (${notes.size})"
        val visible = rows.isNotEmpty()
        if (component.isVisible != visible) {
            component.isVisible = visible
            onVisibilityChanged(visible)
            component.parent?.revalidate()
        }
        component.revalidate()
        component.repaint()
        updateListWidth()
    }

    private fun buildRows(notes: List<CodeNote>): List<Row> {
        val sessions = store.sessions()
        val sessionById = sessions.associateBy { it.id }
        val bySession = LinkedHashMap<String, MutableList<CodeNote>>()
        val newSessionNotes = mutableListOf<CodeNote>()
        notes.forEach { note ->
            val sessionId = note.targetSessionId
            if (sessionId == null) {
                newSessionNotes += note
            } else {
                bySession.getOrPut(sessionId) { mutableListOf() }.add(note)
            }
        }

        val rows = mutableListOf<Row>()
        // 已有 session 按 Sessions 列表的顺序分组；列表里已经不存在的 session 排到后面
        val orderedSessionIds = LinkedHashSet<String>()
        sessions.forEach { session -> if (bySession.containsKey(session.id)) orderedSessionIds += session.id }
        bySession.keys.forEach { orderedSessionIds += it }

        orderedSessionIds.forEach { sessionId ->
            val groupNotes = bySession[sessionId].orEmpty()
            if (groupNotes.isEmpty()) return@forEach
            val session = sessionById[sessionId]
            val title = session?.title?.takeIf { it.isNotBlank() }
                ?: groupNotes.firstOrNull()?.targetSessionTitle?.takeIf { it.isNotBlank() }
                ?: sessionId
            val group = Group(
                key = "session:$sessionId",
                title = title,
                notes = groupNotes,
                session = session,
                isNewSession = false,
                sendable = session != null,
            )
            rows += Row.Header(group)
            groupNotes.forEach { rows += Row.NoteRow(it) }
        }

        // 每条 New session note 独立成一个发送单元，标签统一为 "New session"
        newSessionNotes.forEach { note ->
            val group = Group(
                key = "new:${note.id}",
                title = "New session",
                notes = listOf(note),
                session = null,
                isNewSession = true,
                sendable = true,
            )
            rows += Row.Header(group)
            rows += Row.NoteRow(note)
        }
        return rows
    }

    private fun sendGroup(group: Group) {
        if (!group.sendable || group.notes.isEmpty()) return
        val session = group.session
        if (group.isNewSession || session == null) {
            val tab = openNewSession() ?: return
            waitForNewSessionReadyAndSend(tab, group.notes)
            return
        }
        val existingTab = openTerminalEntries().firstOrNull { it.sessionId == session.id }?.tab
        if (existingTab != null) {
            sendNotesTo(existingTab, group.notes)
        } else {
            val tab = openSession(session) ?: return
            waitForNewSessionReadyAndSend(tab, group.notes)
        }
    }

    private fun openTerminalEntries(): List<OpenCodeTerminals.Entry> {
        val contents = toolWindow.contentManager.contents
        return OpenCodeTerminals.getInstance(project).all()
            .filter { entry -> contents.any { it === entry.tab.content } }
    }

    /** 新打开/新建的终端需要等 TUI 启动完成后再输入，避免文本被 shell 吞掉。 */
    private fun waitForNewSessionReadyAndSend(tab: TerminalToolWindowTab, notes: List<CodeNote>) {
        AppExecutorUtil.getAppExecutorService().execute {
            val deadline = System.currentTimeMillis() + NEW_SESSION_READY_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline &&
                tab.view.sessionState.value !is TerminalViewSessionState.Running
            ) {
                Thread.sleep(POLL_INTERVAL_MS)
            }
            // 给 opencode TUI 一点初始化时间
            Thread.sleep(NEW_SESSION_TUI_SETTLE_MS)
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) sendNotesTo(tab, notes)
            }
        }
    }

    private fun sendNotesTo(tab: TerminalToolWindowTab, notes: List<CodeNote>) {
        if (notes.isEmpty()) return
        val name = tab.content.displayName?.takeIf { it.isNotBlank() } ?: "OpenCode session"
        if (tab.view.sessionState.value !is TerminalViewSessionState.Running) {
            notify("OpenCode terminal \"$name\" is not ready yet. Wait for the session to start and try again.", NotificationType.WARNING)
            return
        }
        val markdown = CodeNoteText.render(notes)
        val sent = tab.view.createSendTextBuilder()
            .useBracketedPasteMode()
            .shouldExecute()
            .trySend(markdown)
        if (sent) {
            // 只移除发送成功的批注；等待新会话期间新加的批注保留
            service.removeAll(notes.map { it.id })
        } else {
            notify("Failed to send code notes to \"$name\". Make sure the OpenCode session is running.", NotificationType.ERROR)
        }
    }

    private fun openNote(note: CodeNote) {
        when (val scope = note.scope) {
            is CodeNoteScope.Lines -> {
                val virtualFile = refreshLocalFile(scope.filePath) ?: run {
                    notify("File not found: ${scope.filePath}", NotificationType.WARNING)
                    return
                }
                OpenFileDescriptor(project, virtualFile, (scope.startLine - 1).coerceAtLeast(0), 0).navigate(true)
            }
            is CodeNoteScope.Paths -> {
                val path = scope.paths.firstOrNull() ?: return
                val virtualFile = refreshLocalFile(path) ?: run {
                    notify("Path not found: $path", NotificationType.WARNING)
                    return
                }
                if (virtualFile.isDirectory) {
                    ProjectView.getInstance(project).select(null, virtualFile, true)
                } else {
                    OpenFileDescriptor(project, virtualFile, 0, 0).navigate(true)
                }
            }
        }
    }

    private fun refreshLocalFile(path: String): com.intellij.openapi.vfs.VirtualFile? {
        val file = CodeNotesPaths.resolveFile(project, path)
        return LocalFileSystem.getInstance().refreshAndFindFileByPath(file.path)
    }

    private fun notify(message: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("OpenCode")
            .createNotification("OpenCode", message, type)
            .notify(project)
    }

    /** 限制最大宽度的操作列容器：分组头和 note 行的操作列宽度完全一致。 */
    private class FixedWidthPanel(private val fixedWidth: Int) : JPanel(BorderLayout()) {
        init {
            isOpaque = false
        }

        override fun getPreferredSize(): Dimension {
            val preferred = super.getPreferredSize()
            return Dimension(fixedWidth, preferred.height)
        }

        override fun getMinimumSize(): Dimension = Dimension(fixedWidth, super.getMinimumSize().height)

        override fun getMaximumSize(): Dimension = Dimension(fixedWidth, Int.MAX_VALUE)
    }

    /** 逐行绘制、自动省略的纯文本组件（不使用 HTML，宽度/字体测量准确）。 */
    private class LinesComponent(private val lineGap: Int) : JComponent() {
        var lines: List<String> = emptyList()
        var textColor: Color = Color.BLACK

        override fun getPreferredSize(): Dimension {
            if (lines.isEmpty()) return Dimension(0, 0)
            val fm = getFontMetrics(font)
            val height = fm.height * lines.size + lineGap * (lines.size - 1).coerceAtLeast(0)
            return Dimension(0, height)
        }

        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            if (lines.isEmpty()) return
            val g2 = g.create() as Graphics2D
            try {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g2.font = font
                g2.color = textColor
                val fm = g2.fontMetrics
                var baseline = fm.ascent
                for (line in lines) {
                    g2.drawString(line, 0, baseline)
                    baseline += fm.height + lineGap
                }
            } finally {
                g2.dispose()
            }
        }
    }

    /**
     * 列表行渲染：
     * - 分组头：session 标题 + 可选数量/会话已删除 + 固定宽度操作列里的 Send
     * - note 行：`路径: 行号` + 批注正文（最多 [MAX_NOTE_LINES] 行）+ 引用代码（最多 [MAX_QUOTE_LINES] 行）
     *   + 固定宽度操作列里的删除图标；所有超长文本都在文本列内省略，绝不改变操作列宽度
     */
    private inner class RowCellRenderer : JPanel(BorderLayout()), ListCellRenderer<Row> {
        private val groupTitleLabel = JBLabel().apply { font = font.deriveFont(Font.BOLD) }
        private val groupCountLabel = JBLabel().apply {
            foreground = JBUI.CurrentTheme.ContextHelp.FOREGROUND
            border = JBUI.Borders.emptyLeft(8)
        }
        private val groupLeft = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(groupTitleLabel, BorderLayout.WEST)
            add(groupCountLabel, BorderLayout.CENTER)
        }
        private val groupSendLabel = JBLabel("Send").apply {
            foreground = JBUI.CurrentTheme.Link.Foreground.ENABLED
            horizontalAlignment = JBLabel.CENTER
        }
        private val groupActionColumn = FixedWidthPanel(JBUI.scale(ACTION_COLUMN_WIDTH)).apply {
            add(groupSendLabel, BorderLayout.CENTER)
        }
        private val groupHeader = JPanel(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.empty(8, 12, 4, 0)
            add(groupLeft, BorderLayout.CENTER)
            add(groupActionColumn, BorderLayout.EAST)
        }

        private val labelFont = JBUI.Fonts.label()
        private val commentLines = LinesComponent(JBUI.scale(2)).apply {
            font = labelFont.deriveFont(Font.BOLD)
        }
        private val locationLabel = JBLabel().apply {
            font = labelFont.deriveFont(Font.PLAIN, labelFont.size2D - 1f)
            border = JBUI.Borders.empty(1, 0, 1, 0)
        }
        private val quoteLines = LinesComponent(JBUI.scale(1)).apply {
            font = labelFont.deriveFont(Font.PLAIN, labelFont.size2D - 1f)
        }
        private val deleteLabel = JBLabel(AllIcons.General.Delete).apply { horizontalAlignment = JBLabel.CENTER }
        private val noteActionColumn = FixedWidthPanel(JBUI.scale(ACTION_COLUMN_WIDTH)).apply {
            add(deleteLabel, BorderLayout.CENTER)
        }
        private val noteBody = JPanel(BorderLayout(0, JBUI.scale(2))).apply {
            isOpaque = false
            add(commentLines, BorderLayout.NORTH)
            add(locationLabel, BorderLayout.CENTER)
            add(quoteLines, BorderLayout.SOUTH)
        }
        private val noteRow = JPanel(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.empty(6, 20, 6, 0)
            add(noteBody, BorderLayout.CENTER)
            add(noteActionColumn, BorderLayout.EAST)
        }

        override fun getListCellRendererComponent(
            list: JList<out Row>,
            value: Row,
            index: Int,
            isSelected: Boolean,
            cellHasFocus: Boolean,
        ): Component {
            val foreground = if (isSelected) list.selectionForeground else list.foreground
            val muted = if (isSelected) list.selectionForeground else JBUI.CurrentTheme.ContextHelp.FOREGROUND
            val background = when {
                isSelected -> list.selectionBackground
                index == hoverIndex -> hoverBackground(list)
                else -> list.background
            }
            val totalWidth = (list.width.takeIf { it > 0 } ?: list.parent?.width?.takeIf { it > 0 } ?: 320)
            val actionWidth = JBUI.scale(ACTION_COLUMN_WIDTH)
            return when (value) {
                is Row.Header -> {
                    val countText = when {
                        !value.group.sendable -> "session removed"
                        !value.group.isNewSession && value.group.notes.size > 1 -> "${value.group.notes.size} notes"
                        else -> ""
                    }
                    groupCountLabel.text = countText
                    groupCountLabel.isVisible = countText.isNotEmpty()
                    val headerContentWidth = (totalWidth - actionWidth - JBUI.scale(16)).coerceAtLeast(JBUI.scale(60))
                    val countWidth = if (countText.isEmpty()) {
                        0
                    } else {
                        groupCountLabel.getFontMetrics(groupCountLabel.font).stringWidth(countText) + JBUI.scale(8)
                    }
                    groupTitleLabel.text = UiText.ellipsize(
                        value.group.title,
                        groupTitleLabel.getFontMetrics(groupTitleLabel.font),
                        (headerContentWidth - countWidth).coerceAtLeast(JBUI.scale(40)),
                    )
                    groupTitleLabel.foreground = foreground
                    groupSendLabel.isVisible = value.group.sendable
                    groupHeader.background = background
                    groupHeader
                }
                is Row.NoteRow -> {
                    val note = value.note
                    val contentWidth = (totalWidth - actionWidth - JBUI.scale(26)).coerceAtLeast(JBUI.scale(80))

                    // 1) 用户评论在最上面，主色加粗
                    val commentFm = commentLines.getFontMetrics(commentLines.font)
                    val commentRawLines = note.text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
                    val shownCommentLines = commentRawLines.take(MAX_NOTE_LINES).map {
                        UiText.ellipsize(it, commentFm, contentWidth)
                    }.toMutableList()
                    if (commentRawLines.size > MAX_NOTE_LINES) shownCommentLines += "…"
                    commentLines.lines = shownCommentLines
                    commentLines.textColor = foreground

                    // 2) 位置行，弱化显示（路径级批注显示路径列表）
                    locationLabel.text = UiText.ellipsize(
                        CodeNoteText.locationLabel(note),
                        locationLabel.getFontMetrics(locationLabel.font),
                        contentWidth,
                    )
                    locationLabel.foreground = muted

                    // 3) 引用代码在最下面，弱化显示；路径级批注没有引用代码
                    val quotedCode = (note.scope as? CodeNoteScope.Lines)?.quotedCode
                    val quoteRawLines = quotedCode?.trimIndent()
                        ?.replace("\r\n", "\n")
                        ?.replace('\r', '\n')
                        ?.split('\n')
                        .orEmpty()
                    if (quoteRawLines.isEmpty() || quoteRawLines.all { it.isBlank() }) {
                        quoteLines.lines = emptyList()
                    } else {
                        val quoteFm = quoteLines.getFontMetrics(quoteLines.font)
                        val shownQuoteLines = quoteRawLines.take(MAX_QUOTE_LINES).map { line ->
                            UiText.ellipsize(line.replace("\t", "    "), quoteFm, contentWidth)
                        }.toMutableList()
                        if (quoteRawLines.size > MAX_QUOTE_LINES) shownQuoteLines += "…"
                        quoteLines.lines = shownQuoteLines
                        quoteLines.textColor = muted
                    }
                    noteRow.background = background
                    noteRow
                }
            }
        }

        private fun hoverBackground(list: JList<*>): Color {
            val base = list.background
            val alpha = 0.06f
            return Color(
                (base.red + (255 - base.red) * alpha).toInt(),
                (base.green + (255 - base.green) * alpha).toInt(),
                (base.blue + (255 - base.blue) * alpha).toInt(),
            )
        }
    }

    private companion object {
        const val MAX_NOTE_LINES = 3
        const val MAX_QUOTE_LINES = 4
        const val ACTION_COLUMN_WIDTH = 56
        const val POLL_INTERVAL_MS = 100L
        const val NEW_SESSION_READY_TIMEOUT_MS = 20_000L
        const val NEW_SESSION_TUI_SETTLE_MS = 1_500L

    }
}
