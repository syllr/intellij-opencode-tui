package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.content.Content
import com.intellij.ui.content.ContentFactory
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.service.ServiceLocator
import com.shenyuanlaolarou.opencodewebui.terminal.TerminalLauncher
import java.awt.BorderLayout
import java.awt.event.HierarchyEvent
import javax.swing.JPanel
import javax.swing.SwingConstants

/**
 * 右侧 OpenCode 工具窗口：**里面直接是一个 opencode TUI 终端**。
 *
 * 工具窗第一次真正显示时才干活：
 * 1. 后台读 `service.json` + 查一次本项目最新会话
 * 2. 服务就绪 → 用 Terminal 插件的 Reworked Terminal API 在**本工具窗的 ContentManager** 里
 *    建一个终端 tab（`opencode --session <id>`），并移除占位提示
 * 3. 服务没起 → 只显示提示；下次窗口重新显示时自动重试
 *
 * 终端命令默认连后台服务，**不传 `--standalone`**，不会另起 server。
 */
class OpenCodeToolWindowFactory : ToolWindowFactory, DumbAware {

    private val log = thisLogger()

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = JPanel(BorderLayout())
        val label = JBLabel("Starting OpenCode…").apply { horizontalAlignment = SwingConstants.CENTER }
        panel.add(JPanel(java.awt.GridBagLayout()).apply { add(label) }, BorderLayout.CENTER)

        val placeholder = ContentFactory.getInstance().createContent(panel, null, false)
        toolWindow.contentManager.addContent(placeholder)

        val starter = Starter(project, toolWindow, placeholder, label)
        panel.addHierarchyListener { event ->
            if ((event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong()) != 0L && panel.isShowing) {
                starter.onShown()
            }
        }
        if (panel.isShowing) starter.onShown()
    }

    /** 一次只允许一个启动流程；成功后不再重复创建终端。 */
    private inner class Starter(
        private val project: Project,
        private val toolWindow: ToolWindow,
        private val placeholder: Content,
        private val label: JBLabel,
    ) {
        private var started = false
        private var busy = false

        fun onShown() {
            if (started || busy) return
            val basePath = project.basePath ?: return
            busy = true
            label.text = "Starting OpenCode…"

            AppExecutorUtil.getAppExecutorService().execute {
                val outcome = runCatching { ServiceLocator.resolve(basePath) }
                    .getOrElse { error ->
                        log.warn("[ToolWindow] service lookup failed: ${error.message}", error)
                        ServiceLocator.Outcome.Failed("OpenCode lookup failed", error.message)
                    }
                ApplicationManager.getApplication().invokeLater {
                    busy = false
                    if (project.isDisposed) return@invokeLater
                    when (outcome) {
                        is ServiceLocator.Outcome.Ready -> startTerminal(basePath, outcome.latestSessionId)
                        is ServiceLocator.Outcome.Failed -> showFailure(outcome.title, outcome.hint)
                    }
                }
            }
        }

        private fun startTerminal(basePath: String, sessionId: String?) {
            try {
                val tab = TerminalLauncher.createTab(
                    project = project,
                    workingDirectory = basePath,
                    sessionId = sessionId,
                    contentManager = toolWindow.contentManager,
                    focus = false,
                )
                toolWindow.contentManager.removeContent(placeholder, true)
                toolWindow.contentManager.setSelectedContent(tab.content, true)
                started = true
            } catch (e: Throwable) {
                log.warn("[ToolWindow] failed to create terminal: ${e.message}", e)
                showFailure("Could not open the OpenCode terminal", e.message)
            }
        }

        private fun showFailure(title: String, hint: String?) {
            val text = buildString {
                append("<html><div style='text-align:center'>")
                append("<b>").append(escapeHtml(title)).append("</b>")
                if (!hint.isNullOrBlank()) {
                    append("<br><span style='color:gray'>").append(escapeHtml(hint)).append("</span>")
                }
                append("</div></html>")
            }
            label.text = text
        }

        private fun escapeHtml(value: String): String = value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

        init {
            // 占位提示用固定宽度，避免长句撑破工具窗
            label.border = JBUI.Borders.empty(12)
        }
    }
}
