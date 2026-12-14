package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTabsManager
import com.intellij.ui.content.ContentManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.plugins.terminal.agent.TerminalAgent
import org.jetbrains.plugins.terminal.agent.TerminalAgentResolver

/**
 * 在 IDE 终端里启动 opencode TUI。
 *
 * 插件**不关心服务地址/端口/密码**：`opencode` 默认连本机后台服务（没有就由 CLI 自己拉起一个共享的
 * background server）；我们只负责找到可执行文件、在项目目录里执行 `opencode`。
 * 绝不传 `--standalone`（那会起私有 server）。
 *
 * 注意：**不传 `--continue`**——opencode 2.5.1 的 `--continue` 会让 TUI 用占位 sessionID `"dummy"`
 * 建初始路由，触发 schema 校验 "Expected a string starting with ses"（上游 bug）。
 */
internal object TerminalLauncher {

    internal const val TAB_NAME = "TUI"
    private const val AGENT_KEY = "opencode"

    /** 通过 CLI 配置层关掉 TUI 自带的会话 tab 条（外层工具窗已经有 tab，不需要二级 tab）。 */
    internal const val TUI_CONFIG_ENV = "OPENCODE_CLI_CONFIG_CONTENT"
    internal const val TUI_CONFIG_JSON = """{"tabs":{"mode":"off"}}"""

    /** opencode 命令：有会话就 `--session <id>`，没有就开新的。 */
    internal fun opencodeCommand(executable: String, sessionId: String?): String {
        val exe = quoteIfNeeded(executable.ifBlank { "opencode" })
        return if (sessionId != null) "$exe --session $sessionId" else exe
    }

    /**
     * 终端启动参数：非 Windows 用 `$SHELL -lc 'exec <opencode> [--session id]'`，
     * Windows 用 `cmd.exe /c <opencode> [--session id]`。
     */
    internal fun command(executable: String, sessionId: String? = null): List<String> {
        val opencode = opencodeCommand(executable, sessionId)
        return if (SystemInfoRt.isWindows) {
            listOf("cmd.exe", "/c", "set \"$TUI_CONFIG_ENV=$TUI_CONFIG_JSON\" && $opencode")
        } else {
            val shell = System.getenv("SHELL")?.takeIf { it.isNotBlank() } ?: "/bin/sh"
            listOf(shell, "-lc", "exec env $TUI_CONFIG_ENV='$TUI_CONFIG_JSON' $opencode")
        }
    }

    /**
     * 用平台 [TerminalAgentResolver] 解析 opencode 可执行文件（与 Terminal 插件/Air 同一套：
     * 已知安装目录 + 登录 shell 的 PATH）。**阻塞**，必须在后台线程调用；解析失败返回 null。
     */
    fun resolveExecutable(project: Project): String? = runBlocking(Dispatchers.IO) {
        runCatching {
            TerminalAgentResolver.resolveLaunchSpec(project, TerminalAgent.AgentKey(AGENT_KEY))
                ?.command
                ?.firstOrNull()
        }.onFailure { thisLogger().debug("[TerminalLauncher] resolve opencode failed: ${it.message}") }
            .getOrNull()
    }

    private fun quoteIfNeeded(path: String): String =
        if (path.any { it.isWhitespace() }) "'" + path.replace("'", "'\\''") + "'" else path

    /**
     * 创建一个 OpenCode 终端 tab。
     *
     * @param contentManager 为 null 时加到 Terminal 工具窗；传自定义 `ContentManager` 时加到那个工具窗里
     *                       （此时必须 `focus = false`，否则 Terminal 插件会去激活它自己的工具窗）
     */
    fun createTab(
        project: Project,
        workingDirectory: String,
        contentManager: ContentManager?,
        focus: Boolean,
        executable: String?,
        sessionId: String?,
        tabName: String = TAB_NAME,
    ): TerminalToolWindowTab {
        val builder = TerminalToolWindowTabsManager.getInstance(project)
            .createTabBuilder()
            .workingDirectory(workingDirectory)
            .shellCommand(command(executable ?: "opencode", sessionId))
            .tabName(tabName)
            .requestFocus(focus)
            .closeOnProcessTermination(true)
            .restoreOnProjectReopen(false)
        if (contentManager != null) builder.contentManager(contentManager)
        return builder.createTab()
    }
}
