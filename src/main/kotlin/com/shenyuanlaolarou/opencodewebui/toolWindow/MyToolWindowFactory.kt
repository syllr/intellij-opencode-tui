package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

/**
 * 注册右侧 OpenCode 工具窗口。
 *
 * 注意这里**没有任何应用生命周期监听**：v2 的服务归 opencode desktop，
 * IDE 退出时不能去 stop/restart 它（否则会把桌面版正在用的 49374 一起带走）。
 */
class MyToolWindowFactory : ToolWindowFactory, DumbAware {
    private val log = thisLogger()

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        log.info("[Lifecycle] creating OpenCode tool window for project=${project.name}")
        val instance = MyToolWindow(project)
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val content = ContentFactory.getInstance().createContent(instance.getContent(), null, false)
            content.setDisposer(instance)
            toolWindow.contentManager.addContent(content)
        }
    }

    companion object {
        /** 与 `plugin.xml` 里 `<toolWindow id="…">` 保持一致。 */
        internal const val TOOL_WINDOW_ID = "OpenCodeWeb"
    }
}
