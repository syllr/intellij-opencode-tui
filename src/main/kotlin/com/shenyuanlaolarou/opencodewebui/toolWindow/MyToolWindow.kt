package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBLabel
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import com.shenyuanlaolarou.opencodewebui.SERVICE_STATUS_POLL_INTERVAL_MS
import com.shenyuanlaolarou.opencodewebui.service.ServiceEndpoint
import com.shenyuanlaolarou.opencodewebui.service.ServiceLocator
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Font
import java.awt.GridBagLayout
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingConstants
import javax.swing.UIManager

/**
 * OpenCode 工具窗口：**整块就是 opencode 自己的 Web UI**。
 *
 * 没有状态条、没有按钮、没有自建会话列表。插件是纯客户端，逻辑只有三步：
 *
 * 1. 读 opencode 的注册文件（`service.json`）拿到服务地址与密码
 * 2. 用「查本项目最近一条会话」当探活：`GET /api/session?directory=<项目>&limit=1&order=desc`
 * 3. 查到了就打开那个会话，查不到（项目还没有会话）就打开 Web UI 根地址；
 *    请求失败就提示用户去打开 opencode desktop，并每 5s 自动重试
 *
 * 任何情况下都不启动/停止/重启服务。
 */
class MyToolWindow(private val project: Project) : Disposable {

    private val log = thisLogger()

    private val root = JPanel(BorderLayout())
    private val container = JPanel(BorderLayout())

    private val reconciling = AtomicBoolean(false)
    @Volatile
    private var disposed = false

    private var browser: WebUiBrowser? = null
    private var browserEndpoint: ServiceEndpoint? = null
    private var wasReady = false
    private var tickFuture: ScheduledFuture<*>? = null

    /** 已经展示过的占位文案；内容不变就不重建 label（避免每 5s 刷新闪烁）。 */
    private var shownMessage: String? = null

    /** 已经记过日志的失败原因；同一种失败只记一次，别每 5s 刷屏。 */
    private var loggedFailure: String? = null

    /** 由 [MyToolWindowFactory] 调用，只在 EDT 上执行。 */
    fun getContent(): JComponent {
        root.add(container, BorderLayout.CENTER)
        showMessage("Connecting to OpenCode…")
        reconcile()
        tickFuture = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(
            { reconcile() },
            SERVICE_STATUS_POLL_INTERVAL_MS,
            SERVICE_STATUS_POLL_INTERVAL_MS,
            TimeUnit.MILLISECONDS,
        )
        Disposer.register(this) { tickFuture?.cancel(false) }
        return root
    }

    /**
     * 周期性核对：服务能不能查、地址变没变、该不该（重）建浏览器。
     *
     * 全部在后台线程执行（含一次本地回环 HTTP 查询），只在改 UI 时回 EDT。
     * [reconciling] 防止上一轮没结束就叠下一轮（服务挂住时最多占 1.5s）。
     */
    private fun reconcile() {
        if (disposed || !reconciling.compareAndSet(false, true)) return
        AppExecutorUtil.getAppExecutorService().execute {
            try {
                if (disposed) return@execute
                when (val outcome = ServiceLocator.resolve(project.basePath)) {
                    is ServiceLocator.Outcome.Ready -> onReady(outcome.endpoint, outcome.latestSessionId)
                    is ServiceLocator.Outcome.Failed -> onFailed(outcome)
                }
            } catch (e: Exception) {
                log.warn("[ToolWindow] reconcile failed: ${e.message}", e)
            } finally {
                reconciling.set(false)
            }
        }
    }

    private fun onReady(endpoint: ServiceEndpoint, latestSessionId: String?) {
        ApplicationManager.getApplication().invokeLater {
            if (disposed) return@invokeLater
            // 浏览器相关字段只在 EDT 上读写，所以判断也放在这里
            val current = browser
            val cameBack = !wasReady
            wasReady = true
            val endpointChanged = browserEndpoint != null && browserEndpoint != endpoint

            if (current != null && !endpointChanged) {
                // 同一个服务：只在"掉线后恢复"时重载一次，避免打断正在进行的对话
                if (cameBack) {
                    log.info("[ToolWindow] service back, reloading Web UI")
                    current.reload()
                }
                return@invokeLater
            }

            if (!WebUiBrowser.isSupported()) {
                showMessage(
                    "No embedded browser available",
                    "Use an IntelliJ IDEA distribution that bundles JCEF to use this window.",
                )
                return@invokeLater
            }

            if (endpointChanged) {
                log.info("[ToolWindow] service address changed to ${endpoint.baseUrl}, rebuilding browser")
            }

            // 只在「新建浏览器」时决定落到哪个会话：之后用户在 Web UI 里自己导航，插件不抢
            val target = if (latestSessionId != null) endpoint.sessionUrl(latestSessionId) else endpoint.webUiUrl()
            log.info("[ToolWindow] opening ${target.substringBefore("?auth_token=")}")

            current?.let { Disposer.dispose(it) }
            val created = WebUiBrowser(project, endpoint, target)
            Disposer.register(this, created)
            browser = created
            browserEndpoint = endpoint
            shownMessage = null
            container.removeAll()
            container.add(created.component(), BorderLayout.CENTER)
            container.revalidate()
            container.repaint()
        }
    }

    private fun onFailed(failure: ServiceLocator.Outcome.Failed) {
        val logLine = "${failure.title}${failure.hint?.let { " — $it" } ?: ""}"
        ApplicationManager.getApplication().invokeLater {
            if (disposed) return@invokeLater
            wasReady = false
            // 先比较再赋值：同一种失败只记一次日志（每 5s 一轮，否则会刷屏）
            val firstTime = loggedFailure != logLine
            loggedFailure = logLine
            if (browser == null) {
                // 还没连上过：展示原因，保持每 5s 重试（用户打开 desktop 后会自动连上）
                showMessage(failure.title, failure.hint)
            } else if (firstTime) {
                // 已经显示着 Web UI：让它维持现状（Web UI 自己会提示断线），不销毁不重载
                log.info("[ToolWindow] service unreachable (page kept as-is): ${failure.title}")
            }
        }
    }

    /**
     * 空状态/错误提示：居中显示"一句话标题 + 可选的一行说明"，用 IDE 常规字体与次要色。
     *
     * 不用整块红字——服务没起是常见状态，不是错误。
     */
    private fun showMessage(title: String, hint: String? = null) {
        val key = "$title\u0000${hint.orEmpty()}"
        if (shownMessage == key) return
        shownMessage = key

        val baseFont = UIManager.getFont("Label.font") ?: JBLabel().font
        val titleLabel = JBLabel(title).apply {
            font = baseFont.deriveFont(Font.BOLD, baseFont.size2D + 1f)
            horizontalAlignment = SwingConstants.CENTER
            alignmentX = Component.CENTER_ALIGNMENT
        }
        val text = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(titleLabel)
            hint?.takeIf { it.isNotBlank() }?.let {
                add(Box.createVerticalStrut(JBUI.scale(6)))
                add(
                    JBLabel(
                        "<html><div style='width:${JBUI.scale(300)}px;text-align:center'>${toHtml(it)}</div></html>",
                    ).apply {
                        foreground = JBUI.CurrentTheme.ContextHelp.FOREGROUND
                        horizontalAlignment = SwingConstants.CENTER
                        alignmentX = Component.CENTER_ALIGNMENT
                    },
                )
            }
            alignmentX = Component.CENTER_ALIGNMENT
        }

        container.removeAll()
        container.add(
            JPanel(GridBagLayout()).apply {
                isOpaque = false
                add(text)
            },
            BorderLayout.CENTER,
        )
        container.revalidate()
        container.repaint()
    }

    private fun toHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\n\n", "<br><br>")
        .replace("\n", "<br>")

    override fun dispose() {
        disposed = true
        tickFuture?.cancel(false)
        tickFuture = null
        browser?.let { Disposer.dispose(it) }
        browser = null
        browserEndpoint = null
    }
}
