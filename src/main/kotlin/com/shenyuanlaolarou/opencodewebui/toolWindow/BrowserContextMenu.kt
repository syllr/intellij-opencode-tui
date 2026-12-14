package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.diagnostic.thisLogger
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefContextMenuParams
import org.cef.callback.CefMenuModel
import org.cef.handler.CefContextMenuHandlerAdapter
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI

/**
 * 内嵌页面的右键菜单。
 *
 * CEF 在 IDE 里默认不弹菜单，所以要自己给：先 `clear()` 再放我们自己的项，
 * 避免出现 CEF 自带的 Print / Save page / View source 这类对 Web UI 没意义的条目。
 *
 * 菜单里**没有任何服务生命周期操作**（v1 有过 "Shutdown Server"，v2 明确删除）：
 * 这里只有页面自己的操作。
 *
 * Reload **不能**直接调 `browser.reload()`：Web UI 启动后会把 `?auth_token=` 从地址栏抹掉，
 * 直接刷会掉回 "Connect to a server"。所以交给宿主用补过 token 的地址重新导航。
 */
internal class BrowserContextMenu(
    private val onReload: () -> Unit,
) : CefContextMenuHandlerAdapter() {

    override fun onBeforeContextMenu(
        browser: CefBrowser,
        frame: CefFrame,
        params: CefContextMenuParams,
        model: CefMenuModel,
    ) {
        model.clear()

        model.addItem(RELOAD, "Reload")
        model.addItem(BACK, "Back")
        model.setEnabled(BACK, browser.canGoBack())
        model.addItem(FORWARD, "Forward")
        model.setEnabled(FORWARD, browser.canGoForward())

        model.addSeparator()

        model.addItem(COPY, "Copy")
        model.setEnabled(COPY, !params.selectionText.isNullOrBlank())

        val link = params.linkUrl
        if (!link.isNullOrBlank()) {
            model.addSeparator()
            model.addItem(OPEN_LINK, "Open Link in Browser")
            model.addItem(COPY_LINK, "Copy Link")
        }
    }

    override fun onContextMenuCommand(
        browser: CefBrowser,
        frame: CefFrame,
        params: CefContextMenuParams,
        commandId: Int,
        eventFlags: Int,
    ): Boolean {
        return when (commandId) {
            RELOAD -> {
                onReload()
                true
            }
            BACK -> {
                browser.goBack()
                true
            }
            FORWARD -> {
                browser.goForward()
                true
            }
            COPY -> {
                // 页面是 Web UI，用 DOM 的复制命令，保留富文本/选区行为
                browser.executeJavaScript("document.execCommand('copy')", browser.url, 0)
                true
            }
            OPEN_LINK -> {
                params.linkUrl?.takeIf { it.isNotBlank() }?.let { openExternally(it) }
                true
            }
            COPY_LINK -> {
                params.linkUrl?.takeIf { it.isNotBlank() }?.let { copyToClipboard(it) }
                true
            }
            else -> false
        }
    }

    private fun openExternally(url: String) {
        runCatching { BrowserUtil.browse(URI(url)) }
            .onFailure { thisLogger().warn("[BrowserContextMenu] failed to open $url: ${it.message}") }
    }

    private fun copyToClipboard(text: String) {
        val selection = StringSelection(text)
        Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
    }

    private companion object {
        const val RELOAD = 26500
        const val BACK = 26501
        const val FORWARD = 26502
        const val COPY = 26503
        const val OPEN_LINK = 26504
        const val COPY_LINK = 26505
    }
}
