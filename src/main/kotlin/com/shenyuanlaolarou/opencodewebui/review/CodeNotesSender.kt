package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.terminal.frontend.view.TerminalViewSessionState
import com.intellij.util.concurrency.AppExecutorUtil
import com.shenyuanlaolarou.opencodewebui.OPENCODE_TOOL_WINDOW_ID
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSessionsStore
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeTerminals
import com.shenyuanlaolarou.opencodewebui.terminal.TerminalLauncher

/** Code Notes 发送到 OpenCode TUI 的共用实现（批量 Send 与弹窗里的 Send to TUI 共用）。 */
internal object CodeNotesSender {

    private val log = thisLogger()

    fun send(project: Project, notes: List<CodeNote>, session: OpenCodeSession?) {
        if (notes.isEmpty()) return
        if (project.isDisposed) return
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(OPENCODE_TOOL_WINDOW_ID)
        if (toolWindow == null) {
            notify(project, "OpenCode tool window is not available.", NotificationType.ERROR)
            return
        }
        send(project, toolWindow, notes, session)
    }

    private fun send(
        project: Project,
        toolWindow: ToolWindow,
        notes: List<CodeNote>,
        session: OpenCodeSession?,
    ) {
        // 直接发送时工具窗可能还没显示过；先让它创建内容，再复用/新开终端 tab
        if (!toolWindow.isVisible) toolWindow.show()
        if (session != null) {
            val existing = findOpenTab(project, toolWindow, session.id)
            if (existing != null) {
                focusTab(project, toolWindow, existing)
                deliver(project, existing, notes)
                return
            }
        }

        val tab = openTab(project, toolWindow, session)
        if (tab == null) {
            notify(project, "Failed to open an OpenCode terminal for this note.", NotificationType.ERROR)
            return
        }
        focusTab(project, toolWindow, tab)
        waitForSessionReadyAndSend(project, tab, notes)
    }

    /** 等待新打开/新建的终端完成启动后再输入，避免文本被 shell 吞掉。 */
    private fun waitForSessionReadyAndSend(project: Project, tab: TerminalToolWindowTab, notes: List<CodeNote>) {
        AppExecutorUtil.getAppExecutorService().execute {
            val deadline = System.currentTimeMillis() + NEW_SESSION_READY_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline &&
                tab.view.sessionState.value !is TerminalViewSessionState.Running
            ) {
                Thread.sleep(POLL_INTERVAL_MS)
            }
            // 给 opencode TUI 一点初始化时间
            Thread.sleep(NEW_SESSION_TUI_SETTLE_MS)
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) deliver(project, tab, notes)
            }
        }
    }

    private fun deliver(project: Project, tab: TerminalToolWindowTab, notes: List<CodeNote>) {
        val name = tab.content.displayName?.takeIf { it.isNotBlank() } ?: "OpenCode session"
        if (tab.view.sessionState.value !is TerminalViewSessionState.Running) {
            notify(project, "OpenCode terminal \"$name\" is not ready yet. Wait for the session to start and try again.", NotificationType.WARNING)
            return
        }
        val markdown = CodeNoteText.render(notes)
        val sent = tab.view.createSendTextBuilder()
            .useBracketedPasteMode()
            .shouldExecute()
            .trySend(markdown)
        if (sent) {
            // 只移除发送成功的批注；等待新会话期间新加的批注保留
            CodeNotesService.getInstance(project).removeAll(notes.map { it.id })
        } else {
            notify(project, "Failed to send code notes to \"$name\". Make sure the OpenCode session is running.", NotificationType.ERROR)
        }
    }

    private fun openTab(
        project: Project,
        toolWindow: ToolWindow,
        session: OpenCodeSession?,
    ): TerminalToolWindowTab? {
        val basePath = project.basePath ?: return null
        val store = OpenCodeSessionsStore.getInstance(project)
        val tabName = session?.title?.take(TAB_TITLE_CHARS)?.takeIf { it.isNotBlank() } ?: "New session"
        return try {
            val tab = TerminalLauncher.createTab(
                project = project,
                workingDirectory = basePath,
                contentManager = toolWindow.contentManager,
                executable = store.executable(),
                sessionId = session?.id,
                tabName = tabName,
            )
            val knownSessionIds = if (session == null) store.sessions().map { it.id }.toSet() else emptySet()
            OpenCodeTerminals.getInstance(project).register(tab, session?.id, knownSessionIds)
            tab.content.isCloseable = true
            toolWindow.contentManager.setSelectedContent(tab.content, true)
            tab
        } catch (e: Throwable) {
            log.warn("[CodeNotesSender] failed to open terminal: ${e.message}", e)
            null
        }
    }

    private fun findOpenTab(project: Project, toolWindow: ToolWindow, sessionId: String): TerminalToolWindowTab? {
        val contents = toolWindow.contentManager.contents
        return OpenCodeTerminals.getInstance(project)
            .all()
            .filter { entry -> contents.any { it === entry.tab.content } }
            .firstOrNull { it.sessionId == sessionId }
            ?.tab
    }

    /** 发送后把对应终端 tab 切到前台并聚焦，避免用户还要手动找会话。 */
    private fun focusTab(project: Project, toolWindow: ToolWindow, tab: TerminalToolWindowTab) {
        toolWindow.contentManager.setSelectedContent(tab.content, true)
        if (!toolWindow.isVisible) toolWindow.show()
        toolWindow.activate(null, true)
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) tab.view.preferredFocusableComponent.requestFocusInWindow()
        }
    }

    private fun notify(project: Project, message: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("OpenCode")
            .createNotification("OpenCode", message, type)
            .notify(project)
    }

    private const val TAB_TITLE_CHARS = 20
    private const val POLL_INTERVAL_MS = 100L
    private const val NEW_SESSION_READY_TIMEOUT_MS = 20_000L
    private const val NEW_SESSION_TUI_SETTLE_MS = 1_500L
}
