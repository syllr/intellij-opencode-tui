package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBuilder
import com.shenyuanlaolarou.opencodewebui.service.ServiceEndpoint
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefAuthCallback
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.network.CefRequest
import javax.swing.JComponent

/**
 * 把 opencode Web UI 嵌进 IDE 的 JCEF 宿主。
 *
 * ## 认证
 * opencode 提供了正式的"把凭据交给 Web UI"的入口：`?auth_token=<base64("opencode:<password>")>`。
 * 服务端（`packages/server/src/middleware/authorization.ts` 的 `AUTH_TOKEN_QUERY`）认这个参数，
 * Web UI 启动时读出来转成该服务器的密码，之后自己发 Basic（`packages/app/src/entry.tsx`）。
 *
 * 所以插件只做一件事：**加载带 token 的地址**（[ServiceEndpoint.webUiUrl] /
 * [ServiceEndpoint.sessionUrl]）。不写 cookie、不注 JS、不改请求头——CEF 子进程何时就绪都不影响。
 *
 * 兜底：`getAuthCredentials` 对本次服务的 host:port 回 Basic，覆盖 token 之外的 401 挑战。
 *
 * ## 键盘
 * 分工（见 [JcefKeyboardInterceptor] / [EmacsKeyHandler] / [IdeShortcutBridge]）：
 * - `ESC` 交给页面
 * - `Ctrl+N/P/E/A/B/F/W` 走 Emacs 映射
 * - `Cmd+K` 等 opencode 自己的键位留在页面（它用 `mod+k` 做命令面板）
 * - `Cmd+,`（Settings）交回 IDEA（[IdeShortcutBridge]）
 *
 * ## 生命周期
 * 只建浏览器，不碰服务进程：不 start / stop / restart opencode。
 */
class WebUiBrowser(
    private val project: Project,
    private val endpoint: ServiceEndpoint,
    private val targetUrl: String,
) : Disposable {

    private val log = thisLogger()
    private val browser: JBCefBrowser
    private val requestHandler: CefRequestHandlerAdapter
    private val contextMenu = BrowserContextMenu(onReload = ::reload)

    /** Emacs 映射的"焦点祖先"：焦点落在它内部时才拦截按键。 */
    private val keyboardRoot: JComponent

    init {
        browser = JBCefBrowserBuilder()
            .setCreateImmediately(true)
            .build()
        keyboardRoot = browser.component
        installKeyboard()

        requestHandler = object : CefRequestHandlerAdapter() {
            override fun getAuthCredentials(
                browser: CefBrowser?,
                originUrl: String?,
                isProxy: Boolean,
                host: String?,
                port: Int,
                realm: String?,
                scheme: String?,
                callback: CefAuthCallback?,
            ): Boolean {
                // 只给本次服务回凭据，避免把密码交给同主机上的其它端口
                if (isProxy || !endpoint.isLoopback) return false
                if (host != endpoint.host || port != endpoint.port) return false
                log.info("[WebUiBrowser] answering Basic auth challenge for $host:$port")
                callback?.Continue(ServiceEndpoint.USERNAME, endpoint.password)
                return true
            }

            override fun onBeforeBrowse(
                browser: CefBrowser?,
                frame: CefFrame?,
                request: CefRequest,
                userGesture: Boolean,
                isRedirect: Boolean,
            ): Boolean {
                val url = request.url ?: return false
                if (url.startsWith(endpoint.baseUrl) || url == "about:blank") return false
                // 外部链接交给系统浏览器，别在 IDE 里变成"点出去就回不来"
                log.info("[WebUiBrowser] opening external url in system browser: $url")
                BrowserUtil.browse(url)
                return true
            }
        }

        browser.jbCefClient.addRequestHandler(requestHandler, browser.cefBrowser)
        browser.jbCefClient.addContextMenuHandler(contextMenu, browser.cefBrowser)
        Disposer.register(this) {
            EmacsKeyHandler.uninstall(keyboardRoot)
            IdeShortcutBridge.uninstall(keyboardRoot)
            runCatching { browser.jbCefClient.removeContextMenuHandler(contextMenu, browser.cefBrowser) }
            runCatching { browser.jbCefClient.removeRequestHandler(requestHandler, browser.cefBrowser) }
            runCatching { browser.dispose() }
        }

        navigateTo(targetUrl)
    }

    /** JCEF 组件（必须加到 Swing 容器里）。 */
    fun component(): JComponent = browser.component

    /**
     * 装键盘行为：
     * - `ESC` 在 JCEF 组件上被消耗，避免 IDE 抢走后焦点飞离页面（[JcefKeyboardInterceptor]）
     * - `Ctrl+N/P/E/A/B/F` → 方向/行首行尾，`Ctrl+W` → 删除上一个单词（[EmacsKeyHandler]）
     * - `Cmd+,` 交回 IDEA 的 Settings（[IdeShortcutBridge]）
     */
    private fun installKeyboard() {
        val osr = runCatching { browser.cefBrowser.uiComponent }.getOrNull()
        osr?.let { JcefKeyboardInterceptor.interceptKeys(it) }
        EmacsKeyHandler.install(keyboardRoot, osr ?: keyboardRoot)
        IdeShortcutBridge.install(keyboardRoot, project)
    }

    /**
     * 刷新当前页面，并**把 token 补回去**。
     *
     * Web UI 启动后会 `clearAuthToken()` 把 token 从地址栏抹掉，直接 `browser.reload()`
     * 会重新变成未登录（"Connect to a server"），所以这里取当前地址、用
     * [ServiceEndpoint.withAuthToken] 补上 token 再导航——还能留在用户当前所在的会话。
     */
    fun reload() {
        val current = runCatching { browser.cefBrowser.url }.getOrNull()
        val target = when {
            current.isNullOrBlank() || current == "about:blank" -> targetUrl
            current.startsWith(endpoint.baseUrl) -> endpoint.withAuthToken(current)
            else -> targetUrl
        }
        navigateTo(target)
    }

    private fun navigateTo(url: String) {
        // 日志里只出现 origin 与目标路径，绝不打印带 token 的完整 URL
        log.info("[WebUiBrowser] loading ${url.substringBefore("?auth_token=")}")
        ApplicationManager.getApplication().invokeLater {
            runCatching { browser.loadURL(url) }
                .onFailure { log.warn("[WebUiBrowser] navigation failed: ${it.message}") }
        }
    }

    override fun dispose() {
        // 清理逻辑在 init 里注册到 Disposer，这里声明意图即可
    }

    companion object {
        /** JCEF 是否可用（无 JCEF 的 IDE 需要降级）。 */
        fun isSupported(): Boolean = JBCefApp.isSupported()
    }
}
