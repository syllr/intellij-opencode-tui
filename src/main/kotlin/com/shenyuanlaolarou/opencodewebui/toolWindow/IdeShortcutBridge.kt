package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.keymap.KeymapManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfoRt
import java.awt.Component
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.KeyStroke
import javax.swing.SwingUtilities

/**
 * 把**少数属于 IDE 的**快捷键从内嵌页面手里要回来，交给 IDEA。
 *
 * 问题：JCEF 组件有焦点时，按键会被页面消费，IDEA 的 keymap 拿不到 `Cmd+,`，
 * 于是"打开 Settings"在内嵌窗口里失效。
 *
 * 做法：和 [EmacsKeyHandler] 同构的 `KeyEventDispatcher`——焦点落在内嵌浏览器里、且按键命中
 * **允许表**（当前只有 Settings 键）时，按活动 keymap 找到绑定到该键位的 action 并执行；
 * 找不到就直接执行平台的 `ShowSettings` action。返回 `true` 吃掉事件，页面不再响应。
 *
 * **允许表刻意只有 Settings**：opencode v2 自己绑了 `mod+k`（命令面板）、`mod+w`（关标签）等，
 * 放行多了就会砸掉页面自己的键位。IDE 的 dispatcher 先跑；它若已经处理，这里不会触发。
 */
internal object IdeShortcutBridge {

    private val rootToProject: ConcurrentHashMap<Component, Project> = ConcurrentHashMap()

    private val dispatcher: KeyEventDispatcher = KeyEventDispatcher { e -> handleKeyEvent(e) }

    private val dispatcherInstalled = AtomicBoolean(false)

    /** 平台 Settings action 的 id（keymap 里没有绑定时兜底用）。 */
    private const val SHOW_SETTINGS_ACTION = "ShowSettings"

    /** [rootComponent] 是内嵌浏览器的根组件；焦点落在它内部时才生效。 */
    fun install(rootComponent: Component, project: Project) {
        rootToProject[rootComponent] = project
        if (dispatcherInstalled.compareAndSet(false, true)) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher)
        }
    }

    fun uninstall(rootComponent: Component) {
        rootToProject.remove(rootComponent)
        if (rootToProject.isEmpty() && dispatcherInstalled.compareAndSet(true, false)) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(dispatcher)
        }
    }

    private fun handleKeyEvent(e: KeyEvent): Boolean {
        if (!isSettingsCombo(e)) return false

        val project = projectForFocusOwner(KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner)
            ?: return false

        if (!invokeKeymapAction(e)) {
            thisLogger().debug("[IdeShortcutBridge] no keymap action bound to the Settings key, invoking $SHOW_SETTINGS_ACTION")
            ActionManager.getInstance().getAction(SHOW_SETTINGS_ACTION)?.let {
                ActionUtil.invokeAction(it, e.component, ActionPlaces.UNKNOWN, e) {}
            }
        }
        return true
    }

    /**
     * Settings 键：mac 上是 `Cmd+,`，其它平台是 `Ctrl+,`。
     *
     * 必须**恰好**只有这个修饰键：`Cmd+Shift+,` 在 opencode 里是"在新窗口打开设置"，
     * 带 `Alt` 之类也不要抢。
     */
    internal fun isSettingsCombo(e: KeyEvent): Boolean {
        if (e.id != KeyEvent.KEY_PRESSED) return false
        val required = if (SystemInfoRt.isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK
        val modifiers = InputEvent.META_DOWN_MASK or InputEvent.CTRL_DOWN_MASK or
            InputEvent.ALT_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK
        return e.keyCode == KeyEvent.VK_COMMA && (e.modifiersEx and modifiers) == required
    }

    /** 按活动 keymap 找到绑定到这个键位的 action 并执行；没有绑定返回 false。 */
    private fun invokeKeymapAction(e: KeyEvent): Boolean {
        val shortcut = KeyboardShortcut(KeyStroke.getKeyStrokeForEvent(e), null)
        val action = KeymapManager.getInstance().activeKeymap
            .getActionIdList(shortcut)
            .asSequence()
            .mapNotNull { ActionManager.getInstance().getAction(it) }
            .firstOrNull()
            ?: return false

        ActionUtil.invokeAction(action, e.component, ActionPlaces.UNKNOWN, e) {}
        return true
    }

    private fun projectForFocusOwner(focusOwner: Component?): Project? {
        if (focusOwner == null) return null
        return rootToProject.entries
            .firstOrNull { (root, _) -> SwingUtilities.isDescendingFrom(focusOwner, root) }
            ?.value
    }
}
