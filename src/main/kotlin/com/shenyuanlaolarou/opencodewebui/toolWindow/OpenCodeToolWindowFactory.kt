package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

/**
 * 右侧 OpenCode 工具窗口：首页是当前项目全部会话的列表（带搜索），点击后在同一个工具窗里开 TUI 终端。
 *
 * 不内嵌 Web UI、不读 `service.json`、不做端口探测；会话列表和终端启动都由 `opencode` CLI 自己完成。
 */
class OpenCodeToolWindowFactory : ToolWindowFactory, DumbAware {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        // plugin.xml 的 displayName 对第三方工具窗不生效；标题在代码里设
        toolWindow.setTitle(TITLE)
        toolWindow.setStripeTitle(TITLE)

        val panel = SessionsPanel(project, toolWindow)
        val content = ContentFactory.getInstance().createContent(panel.component(), "Sessions", false)
        content.isCloseable = false
        toolWindow.contentManager.addContent(content)
    }

    private companion object {
        const val TITLE = "OpenCode"
    }
}
