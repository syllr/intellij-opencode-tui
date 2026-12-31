package com.shenyuanlaolarou.opencodewebui.actions

import com.intellij.ide.actions.ActivateToolWindowAction
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPromoter
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.application.ApplicationManager
import com.shenyuanlaolarou.opencodewebui.OPENCODE_ACTION_ID
import com.shenyuanlaolarou.opencodewebui.OPENCODE_TOOL_WINDOW_ID
import com.shenyuanlaolarou.opencodewebui.shortcuts.OpenCodeShortcutSettings

/**
 * Cmd+2 / Alt+2：打开或关闭 OpenCode 工具窗口（里面是 TUI 终端）。
 *
 * - 继承平台 [ActivateToolWindowAction]：当前激活的是本工具窗就隐藏，否则激活
 * - 实现 [ActionPromoter]：只有当本次按键的候选 action 里同时有本工具窗 action 和同样占用这个键的
 *   Bookmarks / Air `air.threads` 时，才在接管生效时压掉它们；Revert 后反过来让 Bookmarks/Air 获胜
 *   （如果用户给本插件手工绑了不冲突的其它键，不受影响）。Bookmarks 的其他快捷键及其他 action 都不碰
 * 对应快捷键在 `plugin.xml` 中声明（Mac 上是 `meta 2`）。
 */
class ToggleOpenCodeToolWindowAction :
    ActivateToolWindowAction(OPENCODE_TOOL_WINDOW_ID),
    ActionPromoter {

    init {
        // 平台构建菜单时要求 action 有默认文本，不能只靠 update() 动态填充
        templatePresentation.text = "OpenCode"
    }

    override fun suppress(actions: List<AnAction>, context: DataContext): List<AnAction> {
        val actionManager = ActionManager.getInstance()
        val ourActions = actions.filter { actionManager.getId(ActionUtil.getDelegateChainRootAction(it)) == OPENCODE_ACTION_ID }
        if (ourActions.isEmpty()) return emptyList()
        val conflicting = actions.filter { action ->
            val root = ActionUtil.getDelegateChainRootAction(action)
            root is ActivateToolWindowAction && root.toolWindowId in SUPPRESSED_TOOL_WINDOWS
        }
        if (conflicting.isEmpty()) return emptyList()
        val reverted = ApplicationManager.getApplication()
            .getService(OpenCodeShortcutSettings::class.java)
            .state.reverted
        return chooseSuppressed(ourActions, conflicting, reverted)
    }

    internal companion object {
        /** Cmd+2 原来归 Bookmarks；Air 的 Agent Sessions（air.threads）也绑了同一个键。 */
        val SUPPRESSED_TOOL_WINDOWS = setOf("Bookmarks", "air.threads")

        /**
         * 只有在我们的 action 和 Bookmarks/Air 同时竞争同一个按键时才处理：
         * - 接管生效时压掉 Bookmarks/Air
         * - Revert 后压掉我们自己，让 Bookmarks/Air 按原样竞争（不额外干预）
         * - 没有冲突（比如 Bookmarks 的其他快捷键）不碰任何 action
         */
        internal fun chooseSuppressed(
            ourActions: List<AnAction>,
            conflictingActions: List<AnAction>,
            reverted: Boolean,
        ): List<AnAction> {
            if (ourActions.isEmpty() || conflictingActions.isEmpty()) return emptyList()
            return if (reverted) ourActions else conflictingActions
        }
    }
}
