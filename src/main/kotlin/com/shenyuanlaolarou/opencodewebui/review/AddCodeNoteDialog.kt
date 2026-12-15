package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Insets
import java.awt.event.ActionEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.text.DefaultEditorKit

/**
 * 添加代码批注的弹窗。
 *
 * - 多行 note 输入框
 * - 主按钮 `Add Note to <上次目标>` + 下拉箭头：
 *   - 主按钮 / Enter：有上次目标时直接保存到上次目标；没有时弹出目标菜单
 *   - 下拉箭头：弹出目标菜单重新选择（保持 Sessions 列表顺序，末尾 New session；上次选中项带 ✓）
 * - 选择过的目标会记住（按项目持久化）
 * - 快捷键：Enter 保存/打开菜单、Shift+Enter 换行、Esc 取消
 */
internal class AddCodeNoteDialog(
    private val project: Project,
    private val locationLabel: String,
    private val locationTooltip: String,
    private val sessions: List<OpenCodeSession>,
) : DialogWrapper(project, true) {

    sealed interface TargetChoice {
        data class Session(val session: OpenCodeSession) : TargetChoice
        data object NewSession : TargetChoice
    }

    private val noteArea = JBTextArea().apply {
        lineWrap = true
        wrapStyleWord = true
        rows = 8
        columns = 42
        emptyText.text = "Write your note for the OpenCode agent..."
    }

    private val preferences = CodeNotePreferences.getInstance(project)
    private var lastChoice: TargetChoice? = preferences.lastTarget(sessions)
    private var selectedChoice: TargetChoice? = null

    init {
        title = "Add Note for Agent"
        setOKButtonText("Add to...")
        installShortcuts()
        init()
        updatePrimaryButtonText()
        attachDropdownButton()
    }

    override fun createCenterPanel(): JComponent {
        val header = JBLabel("Add a note for the OpenCode agent — $locationLabel").apply {
            toolTipText = locationTooltip
            border = JBUI.Borders.emptyBottom(8)
        }
        val scroll = JBScrollPane(noteArea).apply {
            preferredSize = Dimension(JBUI.scale(460), JBUI.scale(170))
            border = JBUI.Borders.empty()
        }
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.empty(4, 0, 0, 0)
            add(header, BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
        }
    }

    override fun getPreferredFocusedComponent(): JComponent = noteArea

    override fun doValidate(): ValidationInfo? {
        if (noteArea.text.isBlank()) {
            return ValidationInfo("Note text cannot be empty", noteArea)
        }
        return null
    }

    /**
     * 主按钮 / Enter：有上次选中的目标就直接保存到它；没有则弹出目标菜单。
     */
    override fun doOKAction() {
        if (noteArea.text.isBlank()) {
            noteArea.requestFocusInWindow()
            return
        }
        val remembered = lastChoice
        if (remembered != null) {
            selectedChoice = remembered
            preferences.remember(remembered)
            super.doOKAction()
            return
        }
        val anchor: Component = getButton(getOKAction()) ?: noteArea
        showTargetMenu(anchor)
    }

    fun noteText(): String = noteArea.text

    fun selectedChoice(): TargetChoice = selectedChoice ?: TargetChoice.NewSession

    private fun attachDropdownButton() {
        val okButton = getButton(getOKAction()) ?: return
        val parent = okButton.parent ?: return
        val arrow = JButton("▾").apply {
            toolTipText = "Choose another session"
            isFocusable = false
            margin = Insets(0, 6, 0, 6)
            addActionListener { showTargetMenu(this) }
        }
        val height = okButton.preferredSize.height
        val width = JBUI.scale(26)
        arrow.preferredSize = Dimension(width, height)
        arrow.minimumSize = Dimension(width, height)
        arrow.maximumSize = Dimension(width, height)
        arrow.alignmentY = okButton.alignmentY
        val index = parent.components.indexOf(okButton)
        if (index >= 0) parent.add(arrow, index + 1) else parent.add(arrow)
        parent.revalidate()
        parent.repaint()
    }

    private fun updatePrimaryButtonText() {
        val choice = lastChoice
        val button = getButton(getOKAction())
        val text = if (choice == null) {
            "Add to..."
        } else {
            val name = targetLabel(choice)
            val fm = button?.getFontMetrics(button.font)
            val shown = if (fm != null) {
                UiText.ellipsize(name, fm, JBUI.scale(MAX_BUTTON_NAME_WIDTH))
            } else {
                name
            }
            "Add to $shown"
        }
        setOKButtonText(text)
        // 某些主题下 setOKButtonText 不会立即刷新已创建按钮的文本，这里同步一下
        button?.text = text
        button?.parent?.revalidate()
        button?.parent?.repaint()
    }

    private fun targetLabel(choice: TargetChoice): String = when (choice) {
        is TargetChoice.Session -> choice.session.title.ifBlank { choice.session.id }
        TargetChoice.NewSession -> "New session"
    }

    private fun isLastChoice(choice: TargetChoice): Boolean = when (choice) {
        is TargetChoice.Session -> (lastChoice as? TargetChoice.Session)?.session?.id == choice.session.id
        TargetChoice.NewSession -> lastChoice is TargetChoice.NewSession
    }

    /** 用 IntelliJ 原生 ActionGroupPopup 展示目标菜单（支持直接打字过滤）。 */
    private fun showTargetMenu(anchor: Component) {
        val group = DefaultActionGroup()
        val usedNames = mutableMapOf<String, Int>()
        sessions.forEach { session ->
            val baseName = session.title.ifBlank { session.id }
            val count = (usedNames[baseName] ?: 0) + 1
            usedNames[baseName] = count
            val label = if (count == 1) baseName else "$baseName ($count)"
            val choice = TargetChoice.Session(session)
            val action = object : AnAction(label) {
                override fun actionPerformed(e: AnActionEvent) {
                    chooseTarget(choice)
                }
            }
            if (isLastChoice(choice)) action.templatePresentation.icon = AllIcons.Actions.Checked
            group.add(action)
        }
        if (sessions.isNotEmpty()) group.addSeparator()
        val newChoice = TargetChoice.NewSession
        val newAction = object : AnAction("New session") {
            override fun actionPerformed(e: AnActionEvent) {
                chooseTarget(newChoice)
            }
        }
        newAction.templatePresentation.icon = if (isLastChoice(newChoice)) {
            AllIcons.Actions.Checked
        } else {
            AllIcons.General.Add
        }
        group.add(newAction)

        val popup = JBPopupFactory.getInstance().createActionGroupPopup(
            "Select Session",
            group,
            SimpleDataContext.getProjectContext(project),
            JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
            true,
        )
        popup.showUnderneathOf(anchor)
    }

    /**
     * 菜单里选中只更新目标和主按钮文字，不立刻添加 note，也不持久化；
     * 由主按钮/Enter 最终提交时才写入“上次选中”。
     */
    private fun chooseTarget(choice: TargetChoice) {
        lastChoice = choice
        updatePrimaryButtonText()
    }

    private fun installShortcuts() {
        val inputMap = noteArea.inputMap
        val actionMap = noteArea.actionMap

        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "opencode-submit-note")
        actionMap.put("opencode-submit-note", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent) {
                if (noteArea.text.isNotBlank()) doOKAction()
            }
        })

        inputMap.put(
            KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK),
            "opencode-insert-newline",
        )
        actionMap.put("opencode-insert-newline", DefaultEditorKit.InsertBreakAction())

        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "opencode-cancel-note")
        actionMap.put("opencode-cancel-note", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent) {
                doCancelAction()
            }
        })
    }

    private companion object {
        /** 按钮里 session 名称的最大像素宽度（超出用 … 截断，避免按钮被长标题撑开）。 */
        const val MAX_BUTTON_NAME_WIDTH = 120
    }
}
