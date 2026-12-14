package com.shenyuanlaolarou.opencodewebui.actions

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import com.shenyuanlaolarou.opencodewebui.service.ServiceLocator
import com.shenyuanlaolarou.opencodewebui.terminal.TerminalLauncher

/**
 * 在 IDE 终端里打开 OpenCode TUI，并直接续上**本项目最近的会话**。
 *
 * 流程：后台读 `service.json` + 查一次 `/api/session` → 服务就绪就开一个终端 tab，
 * 执行 `opencode --session <id>`（没有会话就 `opencode`）。服务没起就只弹通知，不替用户启动服务。
 *
 * **不绑定默认快捷键**：留给用户在 `Settings | Keymap` 里自己绑。
 */
class OpenInTerminalAction : AnAction(), DumbAware {

    private val log = thisLogger()

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val basePath = project.basePath ?: return

        AppExecutorUtil.getAppExecutorService().execute {
            val outcome = runCatching { ServiceLocator.resolve(basePath) }
                .getOrElse { error ->
                    log.warn("[OpenInTerminal] service lookup failed: ${error.message}", error)
                    ServiceLocator.Outcome.Failed("OpenCode lookup failed", error.message)
                }
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                when (outcome) {
                    is ServiceLocator.Outcome.Ready ->
                        TerminalLauncher.open(project, basePath, outcome.latestSessionId)
                    is ServiceLocator.Outcome.Failed ->
                        notify(project, outcome.title, outcome.hint)
                }
            }
        }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.basePath != null
    }

    private fun notify(project: Project, title: String, hint: String?) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("OpenCode")
            .createNotification(title, hint.orEmpty(), NotificationType.WARNING)
            .notify(project)
    }
}
