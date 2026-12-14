package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.util.IconLoader
import org.jetbrains.plugins.terminal.agent.TerminalAgent
import org.jetbrains.plugins.terminal.agent.TerminalAgentProvider
import javax.swing.Icon

/**
 * 把 opencode 注册成 Terminal 插件的 **terminal agent**。
 *
 * 这是平台自带的扩展点 `org.jetbrains.plugins.terminal.terminalAgentProvider`
 * （内置的 Claude Code / Codex / Junie 也走它）。注册后 Terminal 的"新建会话"下拉里会出现
 * OpenCode，点击即在项目目录里启动 `opencode` TUI（CLI 自己连后台服务）。
 */
internal class OpenCodeTerminalAgentProvider : TerminalAgentProvider {
    override fun getTerminalAgents(): List<TerminalAgent> = listOf(OpenCodeTerminalAgent)
}

internal object OpenCodeTerminalAgent : TerminalAgent {
    override val agentKey: TerminalAgent.AgentKey = TerminalAgent.AgentKey("opencode")
    override val displayName: String = "OpenCode"
    override val binaryName: String = "opencode"
    override val posixKnownLocationCandidates: List<String> = listOf(
        "\$HOME/.opencode/bin",
        "\$HOME/.local/bin",
        "/usr/local/bin",
        "/opt/homebrew/bin",
    )
    override val windowsKnownLocationCandidates: List<String> = listOf(
        "\$HOME\\.opencode\\bin",
        "\$HOME\\.local\\bin",
    )
    override val icon: Icon = IconLoader.getIcon("/icons/ocw.svg", OpenCodeTerminalAgent::class.java)
}
