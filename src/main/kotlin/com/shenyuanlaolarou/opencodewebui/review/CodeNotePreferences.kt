package com.shenyuanlaolarou.opencodewebui.review

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.shenyuanlaolarou.opencodewebui.projectServiceOrCreate
import com.shenyuanlaolarou.opencodewebui.terminal.OpenCodeSession

/**
 * 记住上次添加 note 时选择的目标（某个 session 或 New session），按项目持久化。
 *
 * - 上次选中的 session 已从列表消失时丢弃记录
 * - New session 始终有效
 */
@Service(Service.Level.PROJECT)
internal class CodeNotePreferences(private val project: Project) {

    private val properties: PropertiesComponent
        get() = PropertiesComponent.getInstance(project)

    fun lastTarget(sessions: List<OpenCodeSession>): AddCodeNoteDialog.TargetChoice? {
        val saved = properties.getValue(LAST_TARGET_KEY) ?: return null
        if (saved == NEW_SESSION_VALUE) return AddCodeNoteDialog.TargetChoice.NewSession
        if (saved.startsWith(SESSION_PREFIX)) {
            val sessionId = saved.removePrefix(SESSION_PREFIX)
            val session = sessions.firstOrNull { it.id == sessionId }
            if (session != null) return AddCodeNoteDialog.TargetChoice.Session(session)
            // 列表还没加载（空）时不要误删记录；确实有列表但找不到才清掉
            if (sessions.isNotEmpty()) properties.unsetValue(LAST_TARGET_KEY)
        }
        return null
    }

    fun remember(choice: AddCodeNoteDialog.TargetChoice) {
        val value = when (choice) {
            is AddCodeNoteDialog.TargetChoice.Session -> "$SESSION_PREFIX${choice.session.id}"
            AddCodeNoteDialog.TargetChoice.NewSession -> NEW_SESSION_VALUE
        }
        properties.setValue(LAST_TARGET_KEY, value)
    }

    companion object {
        private const val LAST_TARGET_KEY = "OpenCodeWeb.lastCodeNoteTarget"
        private const val SESSION_PREFIX = "session:"
        private const val NEW_SESSION_VALUE = "new-session"

        private val FALLBACK_KEY = Key.create<CodeNotePreferences>("opencode.codeNotePreferences.fallback")

        fun getInstance(project: Project): CodeNotePreferences =
            projectServiceOrCreate(project, FALLBACK_KEY) { CodeNotePreferences(project) }
    }
}
