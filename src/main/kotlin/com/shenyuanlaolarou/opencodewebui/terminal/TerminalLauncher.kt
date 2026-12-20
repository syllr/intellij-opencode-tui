package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfoRt
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTabsManager
import com.intellij.ui.content.ContentManager
import java.io.File
import java.util.concurrent.TimeUnit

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

    private const val AGENT_KEY = "opencode"

    /** 通过 CLI 配置层关掉 TUI 自带的会话 tab 条（外层工具窗已经有 tab，不需要二级 tab）。 */
    internal const val TUI_CONFIG_ENV = "OPENCODE_CLI_CONFIG_CONTENT"
    internal const val TUI_CONFIG_JSON = """{"tabs":{"mode":"off"}}"""

    internal const val RESOLVE_START = "__OPENCODE_BIN__"
    internal const val RESOLVE_END = "__END__"
    private const val RESOLVE_TIMEOUT_SECONDS = 5L

    /** opencode 命令：有会话就 `--session <id>`，没有就开新的。 */
    internal fun opencodeCommand(executable: String, sessionId: String?): String {
        val exe = quoteIfNeeded(executable.ifBlank { "opencode" })
        return if (sessionId != null) "$exe --session $sessionId" else exe
    }

    /**
     * 终端启动参数：非 Windows 用 `$SHELL -lc "exec env OPENCODE_CLI_CONFIG_CONTENT='…' <opencode> [--session id]"`，
     * Windows 用 `cmd.exe /c "set OPENCODE_CLI_CONFIG_CONTENT=… && <opencode> [--session id]"`。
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
     * 解析 opencode 可执行文件：先问登录 shell（GUI 启动的 IDE PATH 很短，登录 shell 的 PATH 更完整），
     * 失败再查常见安装目录。**阻塞**，必须在后台线程调用；解析失败返回 null（调用方会退回 `opencode`）。
     */
    fun resolveExecutable(): String? {
        val fromShell = resolveFromLoginShell()
        if (fromShell != null && isExecutable(fromShell)) return fromShell
        return fallbackCandidates().firstOrNull(::isExecutable)
    }

    private fun resolveFromLoginShell(): String? = runCatching {
        val process = if (SystemInfoRt.isWindows) {
            ProcessBuilder("cmd.exe", "/c", "where $AGENT_KEY")
                .redirectErrorStream(true)
                .start()
        } else {
            val shell = System.getenv("SHELL")?.takeIf { it.isNotBlank() } ?: "/bin/sh"
            val script = "printf '$RESOLVE_START%s$RESOLVE_END\\n' \"\$(command -v $AGENT_KEY 2>/dev/null)\""
            ProcessBuilder(shell, "-lc", script)
                .redirectErrorStream(true)
                .start()
        }
        try {
            val finished = process.waitFor(RESOLVE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                thisLogger().debug("[TerminalLauncher] resolve opencode via shell timed out")
                return null
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (SystemInfoRt.isWindows) parseWhereOutput(output) else parseShellOutput(output)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }.onFailure { thisLogger().debug("[TerminalLauncher] resolve opencode failed: ${it.message}") }.getOrNull()

    /** 从登录 shell 的带标记输出里提取绝对路径（忽略 profile 的其它输出）。 */
    internal fun parseShellOutput(output: String): String? {
        val start = output.indexOf(RESOLVE_START)
        if (start < 0) return null
        val valueStart = start + RESOLVE_START.length
        val end = output.indexOf(RESOLVE_END, valueStart)
        if (end < 0) return null
        val path = output.substring(valueStart, end).trim()
        return path.takeIf { it.isNotBlank() && it.startsWith("/") }
    }

    /** 从 Windows `where opencode` 输出里取第一行路径。 */
    internal fun parseWhereOutput(output: String): String? =
        output.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }

    private fun fallbackCandidates(): List<String> {
        val home = System.getProperty("user.home")?.takeIf { it.isNotBlank() } ?: return emptyList()
        return if (SystemInfoRt.isWindows) {
            listOf(
                "$home\\.opencode\\bin\\opencode.exe",
                "$home\\.opencode\\bin\\opencode.cmd",
                "$home\\.local\\bin\\opencode.exe",
                "$home\\.local\\bin\\opencode.cmd",
            )
        } else {
            listOf(
                "$home/.opencode/bin/opencode",
                "$home/.local/bin/opencode",
                "/usr/local/bin/opencode",
                "/opt/homebrew/bin/opencode",
                "/usr/bin/opencode",
            )
        }
    }

    private fun isExecutable(path: String): Boolean {
        val file = File(path)
        return file.isFile && (SystemInfoRt.isWindows || file.canExecute())
    }

    private fun quoteIfNeeded(path: String): String =
        if (path.any { it.isWhitespace() }) "'" + path.replace("'", "'\\''") + "'" else path

    /**
     * 在本工具窗的 `ContentManager` 里创建一个 OpenCode 终端 tab。
     *
     * `requestFocus = false` 必须保持：否则 Terminal 插件会去激活它自己的工具窗。
     */
    fun createTab(
        project: Project,
        workingDirectory: String,
        contentManager: ContentManager,
        executable: String?,
        sessionId: String?,
        tabName: String,
    ): TerminalToolWindowTab {
        val builder = TerminalToolWindowTabsManager.getInstance(project)
            .createTabBuilder()
            .workingDirectory(workingDirectory)
            .shellCommand(command(executable ?: "opencode", sessionId))
            .tabName(tabName)
            .requestFocus(false)
            // 必须等终端组件真正显示并完成布局后才启动 PTY：
            // 提前启动会用默认 80x20 尺寸，opencode TUI 只渲染在工具窗一部分，开关一次窗口才恢复
            .deferSessionStartUntilUiShown(true)
            .closeOnProcessTermination(true)
            .restoreOnProjectReopen(false)
        builder.contentManager(contentManager)
        return builder.createTab()
    }
}
