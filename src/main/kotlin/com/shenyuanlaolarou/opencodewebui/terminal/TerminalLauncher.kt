package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTabsManager
import com.intellij.ui.content.ContentManager

/**
 * 在 IDE 终端里启动 opencode TUI。
 *
 * 用用户登录 shell（`-lc`）执行，保证 PATH 里的 `opencode`（如 `~/.opencode/bin`）能被找到；
 * 不传 `--standalone`，CLI 默认连 `service.json` 里的后台服务，不会另起 server。
 */
internal object TerminalLauncher {

    internal const val TAB_NAME = "OpenCode"

    /** opencode 命令：有会话就续上，没有就开新的。 */
    internal fun opencodeCommand(sessionId: String?): String =
        if (sessionId != null) "opencode --session $sessionId" else "opencode"

    /** 终端启动参数（`zsh -lc 'exec opencode …'`；Windows 用 `cmd /c`）。 */
    internal fun command(sessionId: String?): List<String> {
        val opencode = opencodeCommand(sessionId)
        return if (SystemInfoRt.isWindows) {
            listOf("cmd.exe", "/c", opencode)
        } else {
            val shell = System.getenv("SHELL")?.takeIf { it.isNotBlank() } ?: "/bin/sh"
            listOf(shell, "-lc", "exec $opencode")
        }
    }

    /**
     * 在 Terminal 工具窗里新开一个 OpenCode tab。
     */
    fun open(project: Project, workingDirectory: String, sessionId: String?) {
        createTab(project, workingDirectory, sessionId, contentManager = null, focus = true)
    }

    /**
     * 创建一个 OpenCode 终端 tab。
     *
     * @param contentManager 为 null 时加到 Terminal 工具窗；传自定义 `ContentManager` 时加到那个工具窗里
     *                       （此时必须 `focus = false`，否则 Terminal 插件会去激活它自己的工具窗）
     */
    fun createTab(
        project: Project,
        workingDirectory: String,
        sessionId: String?,
        contentManager: ContentManager?,
        focus: Boolean,
    ): TerminalToolWindowTab {
        val builder = TerminalToolWindowTabsManager.getInstance(project)
            .createTabBuilder()
            .workingDirectory(workingDirectory)
            .shellCommand(command(sessionId))
            .tabName(TAB_NAME)
            .requestFocus(focus)
            .closeOnProcessTermination(true)
            .restoreOnProjectReopen(false)
        if (contentManager != null) builder.contentManager(contentManager)
        return builder.createTab()
    }
}
