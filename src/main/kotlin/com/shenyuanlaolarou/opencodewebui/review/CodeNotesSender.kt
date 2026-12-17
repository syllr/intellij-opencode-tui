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

/** Code Notes 发送到 OpenCode TUI 的共用实现（批量 Send 与弹窗里的 Send TUI 共用）。 */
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
        runWhenToolWindowVisible(project, toolWindow) {
            startSend(project, toolWindow, notes, session)
        }
    }

    /**
     * Send TUI 必须激活工具窗再操作终端：第一次显示时 `show()` 是异步的，不能紧接着创建 tab / 等待 Running，
     * 否则 UI 还没真正挂载，终端会被延迟启动或直接发送失败。
     */
    private fun runWhenToolWindowVisible(project: Project, toolWindow: ToolWindow, action: () -> Unit) {
        if (toolWindow.isVisible) {
            toolWindow.activate({ if (!project.isDisposed) action() }, true)
            return
        }
        log.info("[CodeNotesSender] tool window hidden, showing it before sending")
        toolWindow.show {
            if (project.isDisposed) return@show
            toolWindow.activate({ if (!project.isDisposed) action() }, true)
        }
    }

    private fun startSend(
        project: Project,
        toolWindow: ToolWindow,
        notes: List<CodeNote>,
        session: OpenCodeSession?,
    ) {
        if (session != null) {
            val existing = findOpenTab(project, toolWindow, session.id)
            if (existing != null) {
                log.info("[CodeNotesSender] reusing open terminal for ${session.id}")
                focusTab(project, toolWindow, existing)
                waitForSessionReadyAndSend(project, existing, notes, waitForTui = false)
                return
            }
        }

        val store = OpenCodeSessionsStore.getInstance(project)
        val executable = store.executable()
        if (executable != null) {
            openTabAndSend(project, toolWindow, notes, session, executable)
            return
        }

        // 首次启动 / 工具窗从未打开时 SessionsPanel 还没刷新过，store 里可能没有可执行文件路径
        log.info("[CodeNotesSender] executable not resolved yet, resolving in background")
        AppExecutorUtil.getAppExecutorService().execute {
            val resolved = TerminalLauncher.resolveExecutable()
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                if (session != null) {
                    val existing = findOpenTab(project, toolWindow, session.id)
                    if (existing != null) {
                        focusTab(project, toolWindow, existing)
                        waitForSessionReadyAndSend(project, existing, notes, waitForTui = false)
                        return@invokeLater
                    }
                }
                openTabAndSend(project, toolWindow, notes, session, resolved)
            }
        }
    }

    private fun openTabAndSend(
        project: Project,
        toolWindow: ToolWindow,
        notes: List<CodeNote>,
        session: OpenCodeSession?,
        executable: String?,
    ) {
        val tab = openTab(project, toolWindow, session, executable)
        if (tab == null) {
            notify(project, "Failed to open an OpenCode terminal for this note.", NotificationType.ERROR)
            return
        }
        focusTab(project, toolWindow, tab)
        waitForSessionReadyAndSend(project, tab, notes, waitForTui = true)
    }

    /** 等待终端会话 Running；新开的 TUI 再多等一点初始化时间，避免第一段输入被吞。 */
    private fun waitForSessionReadyAndSend(
        project: Project,
        tab: TerminalToolWindowTab,
        notes: List<CodeNote>,
        waitForTui: Boolean,
    ) {
        AppExecutorUtil.getAppExecutorService().execute {
            val timeout = if (waitForTui) NEW_SESSION_READY_TIMEOUT_MS else EXISTING_TAB_READY_TIMEOUT_MS
            val deadline = System.currentTimeMillis() + timeout
            while (System.currentTimeMillis() < deadline &&
                tab.view.sessionState.value !is TerminalViewSessionState.Running
            ) {
                Thread.sleep(POLL_INTERVAL_MS)
            }
            if (waitForTui) {
                // 给 opencode TUI 一点初始化时间
                Thread.sleep(NEW_SESSION_TUI_SETTLE_MS)
            }
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) deliver(project, tab, notes)
            }
        }
    }

    private fun deliver(project: Project, tab: TerminalToolWindowTab, notes: List<CodeNote>, attempt: Int = 0) {
        if (project.isDisposed) return
        val name = tab.content.displayName?.takeIf { it.isNotBlank() } ?: "OpenCode session"
        if (tab.view.sessionState.value !is TerminalViewSessionState.Running) {
            if (attempt < MAX_SEND_ATTEMPTS) {
                scheduleRetry(project, tab, notes, attempt + 1)
                return
            }
            notify(project, "OpenCode terminal \"$name\" is not ready yet. Wait for the session to start and try again.", NotificationType.WARNING)
            return
        }
        val markdown = CodeNoteText.render(notes)
        val sent = tab.view.createSendTextBuilder()
            .useBracketedPasteMode()
            .shouldExecute()
            .trySend(markdown)
        if (sent) {
            log.info("[CodeNotesSender] sent ${notes.size} note(s) to terminal \"$name\"")
            // 只移除发送成功的批注；等待新会话期间新加的批注保留
            CodeNotesService.getInstance(project).removeAll(notes.map { it.id })
        } else if (attempt < MAX_SEND_ATTEMPTS) {
            scheduleRetry(project, tab, notes, attempt + 1)
        } else {
            notify(project, "Failed to send code notes to \"$name\". Make sure the OpenCode session is running.", NotificationType.ERROR)
        }
    }

    private fun scheduleRetry(project: Project, tab: TerminalToolWindowTab, notes: List<CodeNote>, attempt: Int) {
        AppExecutorUtil.getAppExecutorService().execute {
            Thread.sleep(SEND_RETRY_DELAY_MS)
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) deliver(project, tab, notes, attempt)
            }
        }
    }

    private fun openTab(
        project: Project,
        toolWindow: ToolWindow,
        session: OpenCodeSession?,
        executable: String?,
    ): TerminalToolWindowTab? {
        val basePath = project.basePath ?: return null
        val store = OpenCodeSessionsStore.getInstance(project)
        val tabName = session?.title?.take(TAB_TITLE_CHARS)?.takeIf { it.isNotBlank() } ?: "New session"
        return try {
            val tab = TerminalLauncher.createTab(
                project = project,
                workingDirectory = basePath,
                contentManager = toolWindow.contentManager,
                executable = executable,
                sessionId = session?.id,
                tabName = tabName,
            )
            val knownSessionIds = if (session == null) store.sessions().map { it.id }.toSet() else emptySet()
            OpenCodeTerminals.getInstance(project).register(tab, session?.id, knownSessionIds)
            tab.content.isCloseable = true
            toolWindow.contentManager.setSelectedContent(tab.content, true)
            log.info("[CodeNotesSender] opened terminal tab for session=${session?.id ?: "new"}")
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

    /** 把对应终端 tab 切到前台并聚焦，避免用户还要手动找会话。 */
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
    private const val EXISTING_TAB_READY_TIMEOUT_MS = 3_000L
    private const val NEW_SESSION_TUI_SETTLE_MS = 1_500L
    private const val SEND_RETRY_DELAY_MS = 200L
    private const val MAX_SEND_ATTEMPTS = 15
}
