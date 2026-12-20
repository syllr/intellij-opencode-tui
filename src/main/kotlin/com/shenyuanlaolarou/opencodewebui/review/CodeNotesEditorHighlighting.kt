package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.JBPopupListener
import com.intellij.openapi.ui.popup.LightweightWindowEvent
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.EditorMouseEvent
import com.intellij.openapi.editor.event.EditorMouseEventArea
import com.intellij.openapi.editor.event.EditorMouseListener
import com.intellij.openapi.editor.event.EditorMouseMotionListener
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.ui.JBColor
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.projectServiceOrCreate
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Point
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * 编辑器里的代码批注视觉与交互：
 *
 * - 未发送的批注：覆盖行范围背景高亮 + 行号旁图标（tooltip 显示批注内容）
 * - 任意文件里鼠标悬停在 gutter 区域时：该行显示一个 OpenCode 图标，点击即可给这一行添加 note（不需要先选中文本）
 * - 批注增删或发送后自动刷新所有打开的编辑器
 */
@Service(Service.Level.PROJECT)
internal class CodeNotesEditorHighlighting(private val project: Project) : Disposable {

    private val service = CodeNotesService.getInstance(project)
    private val highlighters = HashMap<Editor, MutableList<RangeHighlighter>>()
    private val hoverHighlighters = HashMap<Editor, RangeHighlighter>()
    private val hoverLines = HashMap<Editor, Int>()
    private val trackedEditors = HashSet<Editor>()
    private val mouseMotionListeners = HashMap<Editor, EditorMouseMotionListener>()
    private val mouseListeners = HashMap<Editor, EditorMouseListener>()
    private var disposed = false

    private val notesListener: () -> Unit = {
        ApplicationManager.getApplication().invokeLater {
            if (!disposed && !project.isDisposed) refreshAllEditors()
        }
    }

    private data class ActiveCard(val key: String, val popup: JBPopup)
    private var activeCard: ActiveCard? = null
    private var lastClosedCardKey: String? = null
    private var lastClosedCardAt = 0L

    init {
        service.addListener(notesListener)
        ApplicationManager.getApplication().invokeLater {
            if (!disposed && !project.isDisposed) refreshAllEditors()
        }
    }

    fun refreshAllEditors() {
        val openEditors = EditorFactory.getInstance().allEditors.filter { it.project == project }.toSet()
        highlighters.keys.retainAll(openEditors)
        openEditors.forEach { refreshEditor(it) }
    }

    fun refreshEditor(editor: Editor) {
        ensureMouseTracking(editor)
        highlighters.remove(editor)?.forEach { highlighter ->
            runCatching { editor.markupModel.removeHighlighter(highlighter) }
        }
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return
        val filePath = CodeNotesPaths.projectRelativePath(project, file)
        val notes = service.all().mapNotNull { note ->
            val scope = note.scope as? CodeNoteScope.Lines ?: return@mapNotNull null
            if (scope.filePath == filePath) note to scope else null
        }
        if (notes.isEmpty()) return

        val document = editor.document
        if (document.lineCount == 0) return

        val created = mutableListOf<RangeHighlighter>()
        notes.forEach { (note, scope) ->
            val startLine = (scope.startLine - 1).coerceIn(0, document.lineCount - 1)
            val endLine = (scope.endLine - 1).coerceIn(startLine, document.lineCount - 1)
            val startOffset = document.getLineStartOffset(startLine)
            val endOffset = document.getLineEndOffset(endLine)
            val attributes = TextAttributes().apply { backgroundColor = HIGHLIGHT_BACKGROUND }
            val highlighter = editor.markupModel.addRangeHighlighter(
                startOffset,
                endOffset,
                HighlighterLayer.SELECTION - 1,
                attributes,
                HighlighterTargetArea.EXACT_RANGE,
            )
            highlighter.gutterIconRenderer = CodeNoteGutterRenderer(editor, note)
            highlighter.errorStripeTooltip = note.text
            created.add(highlighter)
        }
        highlighters[editor] = created
    }

    fun forgetEditor(editor: Editor) {
        removeEditorMouseListeners(editor)
        clearHover(editor)
        highlighters.remove(editor)
        trackedEditors.remove(editor)
    }

    /** 每个编辑器挂一次鼠标监听：悬停 gutter 显示添加 note 的图标，移出 gutter 清除。 */
    private fun ensureMouseTracking(editor: Editor) {
        if (!trackedEditors.add(editor)) return
        val motionListener = object : EditorMouseMotionListener {
            override fun mouseMoved(event: EditorMouseEvent) {
                onMouseMoved(editor, event)
            }
        }
        val mouseListener = object : EditorMouseListener {
            override fun mouseExited(event: EditorMouseEvent) {
                clearHover(editor)
            }
        }
        mouseMotionListeners[editor] = motionListener
        mouseListeners[editor] = mouseListener
        editor.addEditorMouseMotionListener(motionListener)
        editor.addEditorMouseListener(mouseListener)
    }

    private fun removeEditorMouseListeners(editor: Editor) {
        mouseMotionListeners.remove(editor)?.let { listener ->
            runCatching { editor.removeEditorMouseMotionListener(listener) }
        }
        mouseListeners.remove(editor)?.let { listener ->
            runCatching { editor.removeEditorMouseListener(listener) }
        }
    }

    private fun onMouseMoved(editor: Editor, event: EditorMouseEvent) {
        if (disposed || project.isDisposed) return
        val area = event.area
        val isGutter = area == EditorMouseEventArea.LINE_NUMBERS_AREA ||
            area == EditorMouseEventArea.ANNOTATIONS_AREA ||
            area == EditorMouseEventArea.LINE_MARKERS_AREA
        if (!isGutter) {
            clearHover(editor)
            return
        }
        val document = editor.document
        val line = event.logicalPosition.line
        if (line < 0 || line >= document.lineCount) {
            clearHover(editor)
            return
        }
        // 这一行已经在某条待发送批注的范围内，就不再显示额外的添加入口
        if (hasNoteAtLine(editor, line)) {
            clearHover(editor)
            return
        }
        if (hoverLines[editor] == line && hoverHighlighters.containsKey(editor)) return

        clearHover(editor)
        val start = document.getLineStartOffset(line)
        val end = document.getLineEndOffset(line)
        val highlighter = editor.markupModel.addRangeHighlighter(
            start,
            end,
            HighlighterLayer.SELECTION - 2,
            TextAttributes(),
            HighlighterTargetArea.EXACT_RANGE,
        )
        highlighter.gutterIconRenderer = HoverAddGutterRenderer(editor, line)
        hoverHighlighters[editor] = highlighter
        hoverLines[editor] = line
    }

    private fun hasNoteAtLine(editor: Editor, line: Int): Boolean {
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return false
        val filePath = CodeNotesPaths.projectRelativePath(project, file)
        val lineNumber = line + 1
        return service.all().any { note ->
            val scope = note.scope as? CodeNoteScope.Lines ?: return@any false
            scope.filePath == filePath && lineNumber in scope.startLine..scope.endLine
        }
    }

    private fun clearHover(editor: Editor) {
        hoverLines.remove(editor)
        hoverHighlighters.remove(editor)?.let { highlighter ->
            runCatching { editor.markupModel.removeHighlighter(highlighter) }
        }
    }

    /** 悬停 gutter 时出现的“添加 note”图标：点击打开 Add Note 弹窗，整行作为引用代码。 */
    private inner class HoverAddGutterRenderer(
        private val editor: Editor,
        private val line: Int,
    ) : GutterIconRenderer() {
        override fun getIcon(): Icon =
            IconLoader.getIcon("/icons/ocw.svg", HoverAddGutterRenderer::class.java)

        override fun getTooltipText(): String = "Add Note for Agent"

        override fun getClickAction(): AnAction = object : AnAction("Add Note for Agent") {
            override fun actionPerformed(e: AnActionEvent) {
                addNoteForLine(editor, line)
            }
        }

        override fun equals(other: Any?): Boolean =
            other is HoverAddGutterRenderer && other.editor === editor && other.line == line

        override fun hashCode(): Int = 31 * System.identityHashCode(editor) + line
    }

    private fun addNoteForLine(editor: Editor, line: Int) {
        if (project.isDisposed) return
        val document = editor.document
        if (line < 0 || line >= document.lineCount) return
        val file = FileDocumentManager.getInstance().getFile(document) ?: return
        val filePath = CodeNotesPaths.projectRelativePath(project, file)
        clearHover(editor)

        val lineNumber = line + 1

        // 只有当鼠标悬停的 gutter 行本身就在当前选区内时，才使用整个选区；
        // 悬停在选区之外的行则只针对那一行，避免图标位置和 note 的 location 不一致
        val selectionModel = editor.selectionModel
        if (selectionModel.hasSelection()) {
            val selectionStart = selectionModel.selectionStart
            val selectionEnd = selectionModel.selectionEnd
            val (startLine, endLine) = CodeNoteText.lineRange(document.text, selectionStart, selectionEnd)
            if (lineNumber in startLine..endLine) {
                val selectedText = document.getText(TextRange(selectionStart, selectionEnd))
                if (selectedText.isNotBlank()) {
                    CodeNoteCreator.createNote(project, filePath, startLine, endLine, selectedText)
                    return
                }
            }
        }
        val lineText = document.getText(
            TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)),
        )
        CodeNoteCreator.createNote(project, filePath, lineNumber, lineNumber, lineText)
    }

    /**
     * 已有批注的 gutter 图标：只响应点击，在图标正下方弹出小卡片
     * （评论 / 位置 / 目标 session / 引用代码 / Delete）；再点一次图标关闭卡片。
     */
    private inner class CodeNoteGutterRenderer(
        private val editor: Editor,
        private val note: CodeNote,
    ) : GutterIconRenderer() {
        override fun getIcon(): Icon =
            IconLoader.getIcon("/icons/ocw.svg", CodeNoteGutterRenderer::class.java)

        override fun getClickAction(): AnAction = object : AnAction("Show Code Note") {
            override fun actionPerformed(e: AnActionEvent) {
                showNoteCard(editor, note, e.inputEvent)
            }
        }

        override fun equals(other: Any?): Boolean =
            other is CodeNoteGutterRenderer && other.editor === editor &&
                other.note.id == note.id && other.note.text == note.text

        override fun hashCode(): Int =
            31 * (31 * System.identityHashCode(editor) + note.id.hashCode()) + note.text.hashCode()
    }

    /** 点击已有批注图标时弹出的内容卡片；只保留 Delete 操作。 */
    private fun showNoteCard(editor: Editor, note: CodeNote, inputEvent: InputEvent?) {
        val key = "${System.identityHashCode(editor)}:${note.id}"
        val now = System.nanoTime()
        // popup 可能因为这次点击先失焦关闭了，短时间内同一图标的点击视为“关闭”，不要立刻重新打开
        if (lastClosedCardKey == key && now - lastClosedCardAt < CARD_CLOSE_SUPPRESS_NANOS) {
            lastClosedCardKey = null
            return
        }
        val currentActive = activeCard
        if (currentActive != null && currentActive.key == key) {
            activeCard = null
            lastClosedCardKey = key
            lastClosedCardAt = now
            currentActive.popup.cancel()
            return
        }
        activeCard?.popup?.cancel()
        activeCard = null

        val popupRef = arrayOfNulls<JBPopup>(1)
        val deleteButton = JButton("Delete").apply {
            addActionListener {
                val popup = popupRef[0]
                popup?.cancel()
                if (activeCard?.key == key) activeCard = null
                service.remove(note.id)
            }
        }

        val contentWidth = JBUI.scale(330)
        val muted = JBUI.CurrentTheme.ContextHelp.FOREGROUND

        val commentLength = note.text.length.coerceAtLeast(1)
        val estimatedRows = (commentLength / 36 + 1).coerceIn(1, 8)
        val commentArea = JBTextArea(note.text.trim()).apply {
            isEditable = false
            isOpaque = false
            isFocusable = false
            lineWrap = true
            wrapStyleWord = true
            columns = 38
            rows = estimatedRows
            border = JBUI.Borders.empty()
            font = font.deriveFont(Font.BOLD)
        }

        val scope = note.scope as? CodeNoteScope.Lines ?: return
        val lineSpec = if (scope.startLine == scope.endLine) {
            "line ${scope.startLine}"
        } else {
            "lines ${scope.startLine}-${scope.endLine}"
        }
        val locationLabel = JBLabel("${scope.filePath}: $lineSpec").apply {
            foreground = muted
            font = font.deriveFont(Font.PLAIN, font.size2D - 1f)
            alignmentX = Component.LEFT_ALIGNMENT
        }
        val targetLabel = JBLabel("→ ${noteTargetLabel(note)}").apply {
            foreground = muted
            font = font.deriveFont(Font.PLAIN, font.size2D - 1f)
            alignmentX = Component.LEFT_ALIGNMENT
        }
        locationLabel.alignmentX = Component.LEFT_ALIGNMENT
        commentArea.alignmentX = Component.LEFT_ALIGNMENT

        val body = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(commentArea)
            add(Box.createVerticalStrut(JBUI.scale(6)))
            add(locationLabel)
            add(Box.createVerticalStrut(JBUI.scale(2)))
            add(targetLabel)
            val quoted = scope.quotedCode.trimIndent()
            if (quoted.isNotBlank()) {
                add(Box.createVerticalStrut(JBUI.scale(8)))
                add(buildQuoteComponent(quoted, contentWidth, muted))
            }
        }
        val footer = JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
            isOpaque = false
            add(deleteButton)
        }
        val card = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
            border = JBUI.Borders.empty(10, 12, 8, 12)
            add(body, BorderLayout.CENTER)
            add(footer, BorderLayout.SOUTH)
        }
        val popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(card, null)
            .setResizable(false)
            .setMovable(false)
            .setFocusable(true)
            .setRequestFocus(true)
            .setCancelKeyEnabled(true)
            .setCancelOnClickOutside(true)
            .createPopup()
        popupRef[0] = popup
        activeCard = ActiveCard(key, popup)
        popup.addListener(object : JBPopupListener {
            override fun onClosed(event: LightweightWindowEvent) {
                if (activeCard?.popup === popup) activeCard = null
                lastClosedCardKey = key
                lastClosedCardAt = System.nanoTime()
            }
        })

        val mouse = inputEvent as? MouseEvent
        val component = mouse?.component
        if (mouse != null && component != null) {
            // 卡片左上角对齐图标下方，完全不覆盖图标，保证图标仍可点击
            val iconSize = JBUI.scale(16)
            val x = (mouse.x - iconSize / 2).coerceAtLeast(0)
            val y = mouse.y + iconSize + JBUI.scale(2)
            popup.show(RelativePoint(component, Point(x, y)))
        } else {
            popup.showInBestPositionFor(editor)
        }
    }

    private fun buildQuoteComponent(quoted: String, width: Int, color: Color): JComponent {
        val quoteArea = JBTextArea(quoted).apply {
            isEditable = false
            isOpaque = false
            isFocusable = false
            foreground = color
            font = font.deriveFont(Font.PLAIN, font.size2D - 1f)
            border = JBUI.Borders.empty(4)
        }
        val visibleLines = quoted.lines().size.coerceIn(1, 8)
        val lineHeight = quoteArea.getFontMetrics(quoteArea.font).height
        val scroll = JBScrollPane(quoteArea).apply {
            border = JBUI.Borders.empty()
            preferredSize = Dimension(width, JBUI.scale(lineHeight * visibleLines + 8))
            horizontalScrollBarPolicy = javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED
            verticalScrollBarPolicy = javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
        }
        return scroll
    }

    private fun noteTargetLabel(note: CodeNote): String {
        val sessionId = note.targetSessionId ?: return "New session"
        val session = OpenCodeSessionsStore.getInstance(project).sessions().firstOrNull { it.id == sessionId }
        val title = session?.title?.takeIf { it.isNotBlank() }
            ?: note.targetSessionTitle?.takeIf { it.isNotBlank() }
            ?: sessionId
        return if (session == null) "$title (session removed)" else title
    }

    override fun dispose() {
        disposed = true
        service.removeListener(notesListener)
        activeCard?.popup?.cancel()
        activeCard = null
        trackedEditors.toList().forEach { editor ->
            removeEditorMouseListeners(editor)
            clearHover(editor)
            highlighters.remove(editor)?.forEach { highlighter ->
                runCatching { editor.markupModel.removeHighlighter(highlighter) }
            }
        }
        trackedEditors.clear()
        highlighters.clear()
        hoverHighlighters.clear()
        hoverLines.clear()
    }

    companion object {
        private val HIGHLIGHT_BACKGROUND = JBColor(Color(255, 245, 200), Color(77, 66, 34))
        private const val CARD_CLOSE_SUPPRESS_NANOS = 150_000_000L
        private val FALLBACK_KEY = Key.create<CodeNotesEditorHighlighting>("opencode.codeNotesHighlighting.fallback")

        fun getInstance(project: Project): CodeNotesEditorHighlighting =
            projectServiceOrCreate(project, FALLBACK_KEY) { CodeNotesEditorHighlighting(project) }
    }
}
