package com.shenyuanlaolarou.opencodewebui.actions

import com.intellij.ide.actions.ActivateToolWindowAction
import com.intellij.openapi.actionSystem.ActionPromoter
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.shenyuanlaolarou.opencodewebui.BOOKMARKS_ACTION_ID
import com.shenyuanlaolarou.opencodewebui.OPENCODE_TOOL_WINDOW_ID

/**
 * Cmd+2 / Alt+2：打开或关闭 OpenCode 工具窗口（里面是 TUI 终端）。
 *
 * 照 Air 的做法：
 * - 继承平台 [ActivateToolWindowAction]：当前激活的是本工具窗就隐藏，否则激活
 * - 实现 [ActionPromoter]：把这个快捷键上竞争的 Bookmarks 激活 action 压掉
 * 对应快捷键在 `plugin.xml` 中声明（Mac 上是 `meta 2` + `replace-all`）。
 */
class ToggleOpenCodeToolWindowAction :
    ActivateToolWindowAction(OPENCODE_TOOL_WINDOW_ID),
    ActionPromoter {

    override fun suppress(actions: List<AnAction>, context: DataContext): List<AnAction> =
        actions.filter { action ->
            val root = ActionUtil.getDelegateChainRootAction(action)
            root is ActivateToolWindowAction && root.toolWindowId in SUPPRESSED_TOOL_WINDOWS
        }

    private companion object {
        /** Cmd+2 原来归 Bookmarks；Air 的 Agent Sessions 也用同一个键。 */
        val SUPPRESSED_TOOL_WINDOWS = setOf("Bookmarks", "air.threads")
    }
}
