package com.shenyuanlaolarou.opencodewebui.actions

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.wm.ToolWindowManager
import com.shenyuanlaolarou.opencodewebui.toolWindow.MyToolWindowFactory

/**
 * 打开（或聚焦）OpenCodeWeb 工具窗口。
 *
 * **不绑定任何默认快捷键**：键位留给用户自己在 `Settings | Keymap` 里搜索 "Open OpenCode Web UI" 绑定，
 * 避免和用户已有的 keymap、以及其它插件抢 `Ctrl+\` 之类的常用键。
 */
class OpenToolWindowAction : AnAction(), DumbAware {

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val toolWindow = ToolWindowManager.getInstance(project)
            .getToolWindow(MyToolWindowFactory.OPCODE_WEB_TOOL_WINDOW_ID)
            ?: return
        toolWindow.activate(null, true)
    }
}
