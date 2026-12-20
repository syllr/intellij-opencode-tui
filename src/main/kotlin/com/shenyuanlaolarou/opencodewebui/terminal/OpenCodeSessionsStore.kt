package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import com.shenyuanlaolarou.opencodewebui.projectServiceOrCreate
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.Timer

/**
 * 项目级 OpenCode 会话列表数据源。
 *
 * 项目打开后由 [OpenCodeSessionsStartupActivity] 提前创建，并从这里持续定时刷新（不依赖工具窗是否创建/显示/激活）；
 * Sessions 列表和 Code Notes 的目标菜单都读取同一份数据，保证两处的会话（标题、顺序、删除状态）完全一致。
 */
@Service(Service.Level.PROJECT)
internal class OpenCodeSessionsStore(private val project: Project) : Disposable {

    @Volatile
    private var sessionsList: List<OpenCodeSession> = emptyList()

    @Volatile
    private var executablePath: String? = null

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var deletedIds = mutableSetOf<String>()
    private var loading = false
    private var disposed = false

    /** 定时刷新会话列表（在 EDT 触发），跟进新会话和自动生成的标题。 */
    private val refreshTimer = Timer(REFRESH_INTERVAL_MS) { refreshNow() }.apply {
        isRepeats = true
    }

    init {
        if (ApplicationManager.getApplication().isDispatchThread) {
            startPolling()
        } else {
            ApplicationManager.getApplication().invokeLater { startPolling() }
        }
    }

    private fun startPolling() {
        if (disposed || project.isDisposed) return
        if (!refreshTimer.isRunning) refreshTimer.start()
        refreshNow()
    }

    fun sessions(): List<OpenCodeSession> = sessionsList

    fun executable(): String? = executablePath

    /** 立即在后台刷新一次会话列表。 */
    fun refreshNow() {
        if (disposed || project.isDisposed || loading) return
        val basePath = project.basePath ?: return
        loading = true
        AppExecutorUtil.getAppExecutorService().execute {
            val exe = executablePath ?: TerminalLauncher.resolveExecutable()
            val sessions = OpenCodeSessions.allSessions(basePath, exe)
            ApplicationManager.getApplication().invokeLater {
                loading = false
                if (disposed || project.isDisposed) return@invokeLater
                updateLocked(exe, sessions.filterNot { it.id in deletedIds })
            }
        }
    }

    /** 设置会话列表（在 EDT 调用）；列表或可执行路径变化时通知监听器。 */
    fun update(executable: String?, sessions: List<OpenCodeSession>) {
        if (disposed) return
        updateLocked(executable, sessions.filterNot { it.id in deletedIds })
    }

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
        refreshTimer.stop()
        listeners.clear()
        deletedIds.clear()
        sessionsList = emptyList()
        executablePath = null
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 3_000
        private val FALLBACK_KEY = Key.create<OpenCodeSessionsStore>("opencode.sessionsStore.fallback")

        fun getInstance(project: Project): OpenCodeSessionsStore =
            projectServiceOrCreate(project, FALLBACK_KEY) { OpenCodeSessionsStore(project) }
    }
}
