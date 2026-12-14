package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.ui.SearchTextField
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessions
import com.shenyuanlaolarou.opencodewebui.terminal.TerminalLauncher
import java.awt.BorderLayout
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
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel

/**
 * OpenCode 工具窗口的首页：**当前项目的全部会话列表**。
 *
 * - 顶部 `New session` 链接 → 开普通 `opencode`；右侧刷新 → 重新拉取
 * - 搜索框按标题/ID 过滤（列表很大时用来快速定位）
 * - 列表显示全部会话（按 updated 倒序），点击一条 → 在本工具窗新开终端 tab
 *   `opencode --session <id>`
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

    private val list = JBList(model).apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        emptyText.text = "Loading sessions…"
        border = JBUI.Borders.empty()
        cellRenderer = SessionCellRenderer()
    }

    private val component = JPanel(BorderLayout())

    @Volatile
    private var executable: String? = null
    private var loading = false
    private var hoverIndex = -1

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
        component.add(JBScrollPane(list).apply {
            border = JBUI.Borders.empty()
        }, BorderLayout.CENTER)

        list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1) return
                val index = list.locationToIndex(e.point)
                if (index < 0) return
                val bounds = list.getCellBounds(index, index) ?: return
                if (!bounds.contains(e.point)) return
                model.getElementAt(index)?.let { openTerminal(it) }
            }
        })
        list.addMouseMotionListener(object : MouseMotionAdapter() {
            override fun mouseMoved(e: MouseEvent) {
                val index = list.locationToIndex(e.point)
                    .takeIf { list.getCellBounds(it, it)?.contains(e.point) == true }
                    ?: -1
                if (index != hoverIndex) {
                    hoverIndex = index
                    list.repaint()
                }
            }
        })
        list.addMouseListener(object : MouseAdapter() {
            override fun mouseExited(e: MouseEvent) {
                if (hoverIndex != -1) {
                    hoverIndex = -1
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
            if ((event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong()) != 0L && component.isShowing) {
                refresh()
            }
        }
        if (component.isShowing) refresh()
    }

    fun component(): JComponent = component

    private fun refresh() {
        val basePath = project.basePath ?: return
        if (loading) return
        loading = true
        AppExecutorUtil.getAppExecutorService().execute {
            val exe = TerminalLauncher.resolveExecutable(project)
            val sessions = OpenCodeSessions.allSessions(basePath, exe)
            ApplicationManager.getApplication().invokeLater {
                loading = false
                if (project.isDisposed) return@invokeLater
                executable = exe
                allSessions = sessions
                applyFilter()
            }
        }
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

    private fun openTerminal(session: OpenCodeSession?) {
        val basePath = project.basePath ?: return
        val tabName = session?.title?.take(TAB_TITLE_CHARS)?.takeIf { it.isNotBlank() } ?: "New session"
        try {
            val tab = TerminalLauncher.createTab(
                project = project,
                workingDirectory = basePath,
                contentManager = toolWindow.contentManager,
                focus = false,
                executable = executable,
                sessionId = session?.id,
                tabName = tabName,
            )
            tab.content.isCloseable = true
            toolWindow.contentManager.setSelectedContent(tab.content, true)
        } catch (e: Throwable) {
            log.warn("[SessionsPanel] failed to open terminal: ${e.message}", e)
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
    private fun linkIcon(icon: javax.swing.Icon, tooltip: String, onClick: () -> Unit): JBLabel {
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

        init {
            isOpaque = true
            border = JBUI.Borders.empty(8, 12)
            val textColumn = JPanel(BorderLayout(0, JBUI.scale(2))).apply {
                isOpaque = false
                add(titleLabel, BorderLayout.NORTH)
                add(timeLabel, BorderLayout.SOUTH)
            }
            add(textColumn, BorderLayout.CENTER)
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

        private fun hoverBackground(list: JList<*>): java.awt.Color {
            val base = list.background
            val alpha = 0.06f
            return java.awt.Color(
                (base.red + (255 - base.red) * alpha).toInt(),
                (base.green + (255 - base.green) * alpha).toInt(),
                (base.blue + (255 - base.blue) * alpha).toInt(),
            )
        }
    }

    private companion object {
        const val TAB_TITLE_CHARS = 20
        val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    }
}
