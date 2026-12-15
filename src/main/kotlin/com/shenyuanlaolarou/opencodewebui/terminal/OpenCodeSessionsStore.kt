package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 项目级 OpenCode 会话列表数据源。
 *
 * Sessions 列表刷新后写入这里，Code Notes 的发送目标菜单读取同一份数据，
 * 保证两处的会话（标题、顺序、删除状态）完全一致。
 */
@Service(Service.Level.PROJECT)
internal class OpenCodeSessionsStore {

    @Volatile
    private var sessionsList: List<OpenCodeSession> = emptyList()

    @Volatile
    private var executablePath: String? = null

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun sessions(): List<OpenCodeSession> = sessionsList

    fun executable(): String? = executablePath

    fun update(executable: String?, sessions: List<OpenCodeSession>) {
        if (executablePath == executable && sessionsList == sessions) return
        executablePath = executable
        sessionsList = sessions
        listeners.forEach { it() }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    companion object {
        fun getInstance(project: Project): OpenCodeSessionsStore =
            project.getService(OpenCodeSessionsStore::class.java)
    }
}
