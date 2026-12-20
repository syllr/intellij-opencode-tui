package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab
import com.intellij.ui.content.Content
import com.shenyuanlaolarou.opencodewebui.projectServiceOrCreate
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 记录本插件在 OpenCode 工具窗里创建的终端 tab（以及它对应的 opencode session id）。
 *
 * 注意：`TerminalToolWindowTabsManager.tabs` 只会扫描 Terminal 插件自己的工具窗 ContentManager，
 * 看不到我们挂在 `OpenCodeWeb` 工具窗里的终端 tab，所以必须自己登记。
 */
@Service(Service.Level.PROJECT)
internal class OpenCodeTerminals : Disposable {

    class Entry(
        val tab: TerminalToolWindowTab,
        var sessionId: String?,
        /** 该 tab 创建时列表里已有的 session id，用于识别通过 New session 创建的新会话。 */
        val knownSessionIds: Set<String>,
    )

    private val entries = CopyOnWriteArrayList<Entry>()

    fun register(tab: TerminalToolWindowTab, sessionId: String?, knownSessionIds: Set<String> = emptySet()) {
        if (entries.none { it.tab.content === tab.content }) {
            entries.add(Entry(tab, sessionId, knownSessionIds))
        }
    }

    fun all(): List<Entry> = entries.toList()

    fun findByContent(content: Content?): Entry? =
        if (content == null) null else entries.firstOrNull { it.tab.content === content }

    fun bindSession(tab: TerminalToolWindowTab, sessionId: String) {
        entries.firstOrNull { it.tab.content === tab.content }?.sessionId = sessionId
    }

    override fun dispose() {
        entries.clear()
    }

    companion object {
        private val FALLBACK_KEY = Key.create<OpenCodeTerminals>("opencode.terminals.fallback")

        fun getInstance(project: Project): OpenCodeTerminals =
            projectServiceOrCreate(project, FALLBACK_KEY) { OpenCodeTerminals() }
    }
}
