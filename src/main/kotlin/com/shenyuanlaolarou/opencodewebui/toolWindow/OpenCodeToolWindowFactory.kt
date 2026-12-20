package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

/**
 * 右侧 OpenCode 工具窗口：首页是当前项目全部会话的列表（带搜索），点击后在同一个工具窗里开 TUI 终端。
 * 编辑器里添加的代码批注显示在 Sessions 页底部的 Code Notes 区域（和 Air 一样不另开标签页）。
 *
 * 不内嵌 Web UI、不读 `service.json`、不做端口探测；会话列表和终端启动都由 `opencode` CLI 自己完成。
 */
class OpenCodeToolWindowFactory : ToolWindowFactory, DumbAware {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        // 工具窗头部不显示文字标题（header 里的 idLabel 用的是 stripeTitle），
        // 只保留右侧 stripe 上的 OpenCode 图标，节省横向空间。
        toolWindow.setTitle("")
        toolWindow.setStripeTitle("")

        val panel = SessionsPanel(project, toolWindow)
        val content = ContentFactory.getInstance().createContent(panel.component(), "Sessions", false)
        content.isCloseable = false
        content.setDisposer(panel)
        toolWindow.contentManager.addContent(content)
    }

    private companion object {
        const val TITLE = "OpenCode"
    }
}
