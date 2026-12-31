package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import com.shenyuanlaolarou.opencodewebui.projectServiceOrCreate
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 项目级 OpenCode 会话列表数据源。
 *
 * 不自动轮询：由真正需要列表的两个入口触发刷新，并共用这一份内存数据：
 * - Sessions 列表页在前台时立刻刷新一次并每 3s 定时刷新；
 * - 打开 Add Note for Agent 弹窗时刷新一次。
 *
 * Sessions 列表和 Code Notes 的目标菜单都读取同一份数据，保证两处的会话（标题、顺序、删除状态）完全一致。
 */
@Service(Service.Level.PROJECT)
internal class OpenCodeSessionsStore(private val project: Project) : Disposable {

    @Volatile
    private var sessionsList: List<OpenCodeSession> = emptyList()

    @Volatile
    private var executablePath: String? = null

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val deletedIds = mutableSetOf<String>()
    private val pendingCallbacks = mutableListOf<() -> Unit>()
    private var loading = false
    private var disposed = false

    fun sessions(): List<OpenCodeSession> = sessionsList

    fun executable(): String? = executablePath

    /**
     * 后台刷新一次会话列表（在 EDT 调用）。
     *
     * 同一时间只跑一次刷新：刷新进行中再次调用时，[onReady] 挂到这次刷新完成之后；
     * 刷新结束并更新完内存列表后，[onReady] 在 EDT 回调。
     */
    fun refreshNow(onReady: (() -> Unit)? = null) {
        if (disposed || project.isDisposed) return
        if (onReady != null) pendingCallbacks += onReady
        if (loading) return
        val basePath = project.basePath
        if (basePath == null) {
            flushCallbacks()
            return
        }
        loading = true
        AppExecutorUtil.getAppExecutorService().execute {
            val exe = executablePath ?: TerminalLauncher.resolveExecutable()
            val sessions = OpenCodeSessions.allSessions(basePath, exe)
            ApplicationManager.getApplication().invokeLater {
                loading = false
                if (disposed || project.isDisposed) {
                    pendingCallbacks.clear()
                    return@invokeLater
                }
                // 拉取失败/超时保留旧列表，避免把已有会话刷空
                if (sessions != null) {
                    updateLocked(exe, sessions.filterNot { it.id in deletedIds })
                }
                flushCallbacks()
            }
        }
    }

    private fun flushCallbacks() {
        if (pendingCallbacks.isEmpty()) return
        val callbacks = pendingCallbacks.toList()
        pendingCallbacks.clear()
        callbacks.forEach { it() }
    }

    /** 设置会话列表（在 EDT 调用）；列表或可执行路径变化时通知监听器。 */
    private fun updateLocked(executable: String?, sessions: List<OpenCodeSession>) {
        if (executablePath == executable && sessionsList == sessions) return
        executablePath = executable
        sessionsList = sessions
        listeners.forEach { it() }
    }

    /** 删除成功后从列表移除并记下 id，避免下一次轮询短暂把它带回来。 */
    fun removeSession(sessionId: String) {
        if (disposed) return
        deletedIds += sessionId
        updateLocked(executablePath, sessionsList.filterNot { it.id == sessionId })
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        pendingCallbacks.clear()
        listeners.clear()
        deletedIds.clear()
        sessionsList = emptyList()
        executablePath = null
    }

    companion object {
        private val FALLBACK_KEY = Key.create<OpenCodeSessionsStore>("opencode.sessionsStore.fallback")

        fun getInstance(project: Project): OpenCodeSessionsStore =
            projectServiceOrCreate(project, FALLBACK_KEY) { OpenCodeSessionsStore(project) }
    }
}
