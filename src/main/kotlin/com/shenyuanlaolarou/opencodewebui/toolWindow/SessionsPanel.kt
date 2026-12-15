package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.ui.JBSplitter
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.review.CodeNotesSection
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessions
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeTerminals
import com.shenyuanlaolarou.opencodewebui.terminal.TerminalLauncher
import java.awt.BorderLayout
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.event.HierarchyEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.JComponent
import javax.swing.Icon
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.SwingConstants
import javax.swing.Timer

/**
 * OpenCode 工具窗口的首页：**当前项目的全部会话列表**。
 *
 * - 顶部 `New session` 链接 → 开普通 `opencode`；右侧刷新 → 重新拉取
 * - 搜索框按标题/ID 过滤（列表很大时用来快速定位）
 * - 列表显示全部会话（按 updated 倒序），点击一条 → 在本工具窗新开终端 tab
 *   `opencode --session <id>`；每行右侧删除按钮 → `opencode session delete <id>`
 * - 每次列表重新显示时自动后台刷新
 * - 终端 tab 和 Sessions 列表 tab 共用工具窗 ContentManager，终端 tab 可关闭（右上角 X）
 */
internal class SessionsPanel(
    private val project: Project,
    private val toolWindow: ToolWindow,
) {
    private val log = thisLogger()
    private val model = DefaultListModel<OpenCodeSession>()
    private var allSessions: List<OpenCodeSession> = emptyList()

    private val sectionLabel = JBLabel("All sessions").apply {
        foreground = JBUI.CurrentTheme.ContextHelp.FOREGROUND
        font = font.deriveFont(Font.PLAIN, font.size2D - 1f)
    }

    private val searchField = SearchTextField().apply {
        textEditor.emptyText.text = "Search sessions"
        maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
        alignmentX = Component.LEFT_ALIGNMENT
        addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = applyFilter()
            override fun removeUpdate(e: DocumentEvent) = applyFilter()
            override fun changedUpdate(e: DocumentEvent) = applyFilter()
        })
    }

    private val list = object : JBList<OpenCodeSession>(model) {
        /** Cmd/Ctrl+C 复制选中会话时复制与右键菜单一致的会话信息。 */
        override fun itemToText(index: Int, element: OpenCodeSession?): String? =
            element?.let { sessionInfo(it) }

        override fun getToolTipText(event: MouseEvent): String? {
            val index = locationToIndex(event.point)
            if (index < 0) return null
            val bounds = getCellBounds(index, index) ?: return null
            if (!bounds.contains(event.point)) return null
            return if (event.x >= width - DELETE_HIT_WIDTH) "Delete session" else null
        }
    }.apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        emptyText.text = "Loading sessions…"
        border = JBUI.Borders.empty()
        cellRenderer = SessionCellRenderer()
    }

    private val component = JPanel(BorderLayout())

    private var executable: String? = null
    private var loading = false
    private var hoverIndex = -1
    private val deleting = mutableSetOf<String>()
    private val deletedIds = mutableSetOf<String>()

    /** 定时刷新会话列表，用于跟进新会话自动生成的标题。 */
    private val refreshTimer = Timer(REFRESH_INTERVAL_MS) { onTimerTick() }.apply {
        isRepeats = true
    }

    init {
        val newButton = linkLabel("New session") { openTerminal(null) }
        val refreshButton = linkIcon(AllIcons.Actions.Refresh, "Refresh sessions") { refresh() }
        val actionRow = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty(0, 6, 0, 0)
            add(newButton, BorderLayout.WEST)
            add(refreshButton, BorderLayout.EAST)
        }
        val header = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.empty(8, 4, 4, 6)
            isOpaque = false
            add(actionRow)
            add(Box.createVerticalStrut(JBUI.scale(4)))
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                border = JBUI.Borders.empty(0, 6, 0, 6)
                add(searchField, BorderLayout.CENTER)
            })
            add(Box.createVerticalStrut(JBUI.scale(4)))
            add(JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
                isOpaque = false
                add(sectionLabel)
            })
        }
        component.add(header, BorderLayout.NORTH)

        // 会话列表与 Code Notes 之间用可拖动分界线；用户拖过的比例会保留
        var lastProportion = DEFAULT_SPLITTER_PROPORTION
        val splitter = JBSplitter(true, DEFAULT_SPLITTER_PROPORTION).apply {
            setShowDividerIcon(false)
            setShowDividerControls(false)
        }
        val notesSection = CodeNotesSection(
            project = project,
            toolWindow = toolWindow,
            onVisibilityChanged = { visible ->
                if (!visible) {
                    val current = splitter.proportion
                    if (current in MIN_SPLITTER_PROPORTION..MAX_SPLITTER_PROPORTION) {
                        lastProportion = current
                    }
                } else {
                    ApplicationManager.getApplication().invokeLater {
                        if (!project.isDisposed) splitter.proportion = lastProportion
                    }
                }
            },
        )
        val listScroll = JBScrollPane(list).apply {
            border = JBUI.Borders.empty()
            minimumSize = Dimension(0, JBUI.scale(120))
        }
        val notesComponent = notesSection.component().apply {
            minimumSize = Dimension(0, JBUI.scale(100))
        }
        splitter.firstComponent = listScroll
        splitter.secondComponent = notesComponent
        component.add(splitter, BorderLayout.CENTER)

        list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1) return
                val index = list.locationToIndex(e.point)
                if (index < 0) return
                val bounds = list.getCellBounds(index, index) ?: return
                if (!bounds.contains(e.point)) return
                val session = model.getElementAt(index) ?: return
                if (e.x >= list.width - DELETE_HIT_WIDTH) {
                    deleteSession(session)
                } else {
                    openTerminal(session)
                }
            }

            override fun mousePressed(e: MouseEvent) {
                maybeShowSessionContextMenu(e)
            }

            override fun mouseReleased(e: MouseEvent) {
                maybeShowSessionContextMenu(e)
            }

            override fun mouseExited(e: MouseEvent) {
                list.cursor = Cursor.getDefaultCursor()
                if (hoverIndex != -1) {
                    hoverIndex = -1
                    list.repaint()
                }
            }
        })
        list.addMouseMotionListener(object : MouseMotionAdapter() {
            override fun mouseMoved(e: MouseEvent) {
                val index = list.locationToIndex(e.point)
                    .takeIf { list.getCellBounds(it, it)?.contains(e.point) == true }
                    ?: -1
                list.cursor = if (index >= 0 && e.x >= list.width - DELETE_HIT_WIDTH) {
                    Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                } else {
                    Cursor.getDefaultCursor()
                }
                if (index != hoverIndex) {
                    hoverIndex = index
                    list.repaint()
                }
            }
        })
        list.registerKeyboardAction(
            { list.selectedValue?.let { openTerminal(it) } },
            KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
            JComponent.WHEN_FOCUSED,
        )

        component.addHierarchyListener { event ->
            if ((event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong()) != 0L) {
                if (component.isShowing) {
                    refresh()
                    ensureTimerRunning()
                } else if (openTerminalEntries().isEmpty()) {
                    refreshTimer.stop()
                }
            }
        }
        if (component.isShowing) {
            refresh()
            ensureTimerRunning()
        }
    }

    fun component(): JComponent = component

    private fun ensureTimerRunning() {
        if (!refreshTimer.isRunning) refreshTimer.start()
    }

    private fun onTimerTick() {
        if (project.isDisposed) {
            refreshTimer.stop()
            return
        }
        if (!component.isShowing && openTerminalEntries().isEmpty()) {
            refreshTimer.stop()
            return
        }
        refresh()
    }

    private fun refresh() {
        val basePath = project.basePath ?: return
        if (loading) return
        loading = true
        AppExecutorUtil.getAppExecutorService().execute {
            val exe = executable ?: TerminalLauncher.resolveExecutable()
            val sessions = OpenCodeSessions.allSessions(basePath, exe)
            ApplicationManager.getApplication().invokeLater {
                loading = false
                if (project.isDisposed) return@invokeLater
                executable = exe
                allSessions = sessions.filterNot { it.id in deletedIds }
                OpenCodeSessionsStore.getInstance(project).update(exe, allSessions)
                syncTerminalTitles(allSessions)
                applyFilter()
            }
        }
    }

    private fun openTerminalEntries() = OpenCodeTerminals.getInstance(project).all()
        .filter { entry -> toolWindow.contentManager.contents.any { it === entry.tab.content } }

    /** 会话标题变化后同步到已打开的终端 tab；并把 New session 打开的 tab 绑定到新生成的会话。 */
    private fun syncTerminalTitles(sessions: List<OpenCodeSession>) {
        val terminals = OpenCodeTerminals.getInstance(project)
        val entries = openTerminalEntries()
        val byId = sessions.associateBy { it.id }
        val assignedIds = mutableSetOf<String>()

        entries.forEach { entry ->
            val sessionId = entry.sessionId ?: return@forEach
            assignedIds += sessionId
            byId[sessionId]?.let { updateTabTitle(entry.tab, it.title) }
        }

        val unbound = entries.filter { it.sessionId == null }
        if (unbound.isEmpty()) return
        val remaining = sessions.filter { it.id !in assignedIds }.sortedBy { it.updated }.toMutableList()
        unbound.forEach { entry ->
            val index = remaining.indexOfFirst { it.id !in entry.knownSessionIds }
            if (index >= 0) {
                val session = remaining.removeAt(index)
                terminals.bindSession(entry.tab, session.id)
                assignedIds += session.id
                updateTabTitle(entry.tab, session.title)
            }
        }
    }

    private fun updateTabTitle(tab: TerminalToolWindowTab, title: String) {
        val name = title.trim().take(TAB_TITLE_CHARS).ifBlank { "New session" }
        if (tab.content.displayName != name) tab.content.displayName = name
    }

    /** 按搜索框内容过滤并刷新计数/空状态。 */
    private fun applyFilter() {
        val query = searchField.text.trim()
        val visible = OpenCodeSessions.filter(allSessions, query)
        model.clear()
        visible.forEach { model.addElement(it) }
        sectionLabel.text = if (query.isEmpty()) {
            "All sessions (${allSessions.size})"
        } else {
            "${visible.size} of ${allSessions.size} sessions"
        }
        list.emptyText.text = if (query.isNotEmpty()) "No matching sessions" else "No sessions in this project yet"
        list.revalidate()
        list.repaint()
    }

    /** 右键 session 行：复制 session 信息（id + title）。 */
    private fun maybeShowSessionContextMenu(e: MouseEvent) {
        if (!e.isPopupTrigger) return
        val index = list.locationToIndex(e.point)
            .takeIf { list.getCellBounds(it, it)?.contains(e.point) == true }
            ?: return
        val session = model.getElementAt(index) ?: return
        list.selectedIndex = index
        e.consume()

        val group = DefaultActionGroup()
        group.add(object : AnAction("Copy Session Info") {
            override fun actionPerformed(e: AnActionEvent) {
                copyToClipboard(sessionInfo(session))
            }
        })
        val popupMenu = ActionManager.getInstance().createActionPopupMenu("OpenCodeSessions", group)
        popupMenu.component.show(list, e.x, e.y)
    }

    private fun sessionInfo(session: OpenCodeSession): String =
        "id: ${session.id}\ntitle: ${session.title}"

    private fun copyToClipboard(text: String) {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }

    private fun deleteSession(session: OpenCodeSession) {
        val basePath = project.basePath ?: return
        if (!deleting.add(session.id)) return
        val exe = executable
        AppExecutorUtil.getAppExecutorService().execute {
            val ok = OpenCodeSessions.deleteSession(basePath, exe, session.id)
            ApplicationManager.getApplication().invokeLater {
                deleting.remove(session.id)
                if (project.isDisposed) return@invokeLater
                if (ok) {
                    deletedIds.add(session.id)
                    allSessions = allSessions.filterNot { it.id == session.id }
                    OpenCodeSessionsStore.getInstance(project).update(executable, allSessions)
                    applyFilter()
                } else {
                    NotificationGroupManager.getInstance()
                        .getNotificationGroup("OpenCode")
                        .createNotification(
                            "OpenCode",
                            "Failed to delete session: ${session.title}",
                            NotificationType.ERROR,
                        )
                        .notify(project)
                }
            }
        }
    }

    private fun openTerminal(session: OpenCodeSession?): TerminalToolWindowTab? {
        val basePath = project.basePath ?: return null
        val tabName = session?.title?.take(TAB_TITLE_CHARS)?.takeIf { it.isNotBlank() } ?: "New session"
        return try {
            val tab = TerminalLauncher.createTab(
                project = project,
                workingDirectory = basePath,
                contentManager = toolWindow.contentManager,
                executable = executable,
                sessionId = session?.id,
                tabName = tabName,
            )
            val knownSessionIds = if (session == null) allSessions.map { it.id }.toSet() else emptySet()
            OpenCodeTerminals.getInstance(project).register(tab, session?.id, knownSessionIds)
            ensureTimerRunning()
            tab.content.isCloseable = true
            toolWindow.contentManager.setSelectedContent(tab.content, true)
            tab
        } catch (e: Throwable) {
            log.warn("[SessionsPanel] failed to open terminal: ${e.message}", e)
            null
        }
    }

    /** 链接文本样式（无边框、无焦点框、hover 变色）。 */
    private fun linkLabel(text: String, onClick: () -> Unit): JBLabel {
        val normal = JBUI.CurrentTheme.Link.Foreground.ENABLED
        val hover = JBUI.CurrentTheme.Link.Foreground.HOVERED
        return object : JBLabel(text) {
            init {
                cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                border = JBUI.Borders.empty(4, 6)
                foreground = normal
                addMouseListener(object : MouseAdapter() {
                    override fun mouseClicked(e: MouseEvent) {
                        if (e.button == MouseEvent.BUTTON1) onClick()
                    }

                    override fun mouseEntered(e: MouseEvent) {
                        foreground = hover
                    }

                    override fun mouseExited(e: MouseEvent) {
                        foreground = normal
                    }
                })
            }
        }
    }

    /** 图标链接（无边框、无焦点框、hover 变色）。 */
    private fun linkIcon(icon: Icon, tooltip: String, onClick: () -> Unit): JBLabel {
        val normal = JBUI.CurrentTheme.ContextHelp.FOREGROUND
        val hover = JBUI.CurrentTheme.Link.Foreground.HOVERED
        return object : JBLabel(icon) {
            init {
                cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                border = JBUI.Borders.empty(4)
                toolTipText = tooltip
                addMouseListener(object : MouseAdapter() {
                    override fun mouseClicked(e: MouseEvent) {
                        if (e.button == MouseEvent.BUTTON1) onClick()
                    }

                    override fun mouseEntered(e: MouseEvent) {
                        foreground = hover
                    }

                    override fun mouseExited(e: MouseEvent) {
                        foreground = normal
                    }
                })
            }
        }
    }

    private fun formatTime(millis: Long): String =
        runCatching {
            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)
        }.getOrDefault("")

    /** 两行布局：标题 + 次级灰色时间；选中/悬停有背景。 */
    private inner class SessionCellRenderer : JPanel(BorderLayout()), ListCellRenderer<OpenCodeSession> {
        private val titleLabel = JBLabel()
        private val timeLabel = JBLabel()
        private val deleteLabel = JBLabel(AllIcons.General.Delete).apply {
            horizontalAlignment = SwingConstants.CENTER
            border = JBUI.Borders.empty(4, 10, 4, 12)
        }

        init {
            isOpaque = true
            border = JBUI.Borders.empty(8, 12, 8, 0)
            val textColumn = JPanel(BorderLayout(0, JBUI.scale(2))).apply {
                isOpaque = false
                add(titleLabel, BorderLayout.NORTH)
                add(timeLabel, BorderLayout.SOUTH)
            }
            add(textColumn, BorderLayout.CENTER)
            add(deleteLabel, BorderLayout.EAST)
        }

        override fun getListCellRendererComponent(
            list: JList<out OpenCodeSession>,
            value: OpenCodeSession,
            index: Int,
            isSelected: Boolean,
            cellHasFocus: Boolean,
        ): Component {
            titleLabel.text = value.title
            val time = formatTime(value.updated)
            timeLabel.text = time
            timeLabel.isVisible = time.isNotEmpty()

            background = when {
                isSelected -> list.selectionBackground
                index == hoverIndex -> hoverBackground(list)
                else -> list.background
            }
            titleLabel.foreground = if (isSelected) list.selectionForeground else list.foreground
            timeLabel.foreground = if (isSelected) list.selectionForeground else JBUI.CurrentTheme.ContextHelp.FOREGROUND
            return this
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
        const val TAB_TITLE_CHARS = 20
        const val DELETE_HIT_WIDTH = 40
        const val REFRESH_INTERVAL_MS = 3000
        const val DEFAULT_SPLITTER_PROPORTION = 0.68f
        const val MIN_SPLITTER_PROPORTION = 0.15f
        const val MAX_SPLITTER_PROPORTION = 0.85f
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    }
}
