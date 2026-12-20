package com.shenyuanlaolarou.opencodewebui.shortcuts

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.Shortcut
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.keymap.Keymap
import com.intellij.openapi.keymap.KeymapManagerListener
import com.intellij.openapi.keymap.ex.KeymapManagerEx
import com.intellij.openapi.util.SystemInfoRt
import com.shenyuanlaolarou.opencodewebui.BOOKMARKS_ACTION_ID
import com.shenyuanlaolarou.opencodewebui.OPENCODE_ACTION_ID
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.KeyStroke

/**
 * 接管 Cmd+2（Mac）/ Alt+2（其它平台）这一个快捷键，keymap 层面只和 Bookmarks 竞争：
 *
 * 1. 启动（以及切换 keymap）时，如果当前 keymap 里本插件 action 和 `Bookmarks` 都绑定了这一个快捷键：
 *    - 把当前 keymap 变成可编辑（内置 scheme 会派生成 `<name> copy`）
 *    - 只把这一个快捷键从 `ActivateBookmarksToolWindow` 上删掉（Bookmarks 的其它快捷键不动）
 * 2. 首次接管时弹通知（Got It / Revert）：
 *    - Got It → 保留 keymap 改动，记录 answered
 *    - Revert → 只删掉本插件 action 上的这一个快捷键、把快捷键还给 Bookmarks，并持久记录 `reverted`；
 *      之后切换 keymap 或重启 IDE 都不会再自动接管（切到别的 keymap 时也会清掉本插件这个键）
 *
 * keymap 接管不碰 Air 或任何其他 action 的快捷键（Air 的冲突只在 ActionPromoter 层压制）。
 * 和 Air 一样，Got It 会修改用户 keymap 文件；卸载插件后需要在 Settings | Keymap 里手动把
 * "Activate Bookmarks Tool Window" 的快捷键恢复回来。
 */
class OpenCodeShortcutTakeover : Disposable {

    private val log = thisLogger()
    private var applying = false
    private val connection = ApplicationManager.getApplication().messageBus.connect()

    init {
        connection.subscribe(
            KeymapManagerListener.TOPIC,
            object : KeymapManagerListener {
                override fun activeKeymapChanged(keymap: Keymap?) {
                    ApplicationManager.getApplication().invokeLater { applyTakeover() }
                }
            },
        )
    }

    override fun dispose() {
        connection.disconnect()
    }

    fun onStarted() {
        ApplicationManager.getApplication().invokeLater { applyTakeover() }
    }

    /**
     * 手动唤出快捷键选择提示（Tools 菜单 action / Find Action 调用）。
     * 无论之前是否回答过、通知是否弹过，都会重新弹出，用户可以重新选择 Got It / Revert。
     */
    fun showNotice() {
        maybeShowNotice(force = true)
    }

    private fun settings(): OpenCodeShortcutSettings =
        ApplicationManager.getApplication().getService(OpenCodeShortcutSettings::class.java)

    private fun applyTakeover() {
        if (applying) return
        val active = KeymapManagerEx.getInstanceEx().activeKeymap
        val shortcut = takeoverShortcut()
        if (settings().state.reverted) {
            // Revert 后切换 keymap 时，本插件默认快捷键会重新出现；把本插件这一个键清掉，Bookmarks 不动。
            if (shortcut !in active.getShortcuts(OPENCODE_ACTION_ID)) return
            applying = true
            try {
                val editable = editableActiveKeymap()
                removeOwnShortcut(editable, shortcut)
                log.info("[ShortcutTakeover] kept reverted: removed ${shortcutLabel()} from OpenCode in keymap=${editable.presentableName}")
            } catch (e: Exception) {
                log.warn("[ShortcutTakeover] reverted cleanup failed: ${e.message}", e)
            } finally {
                applying = false
            }
            return
        }
        if (shortcut !in active.getShortcuts(OPENCODE_ACTION_ID)) return
        if (shortcut !in active.getShortcuts(BOOKMARKS_ACTION_ID)) return

        applying = true
        try {
            val editable = editableActiveKeymap()
            removeTakeoverShortcutFromBookmarks(editable, shortcut)
            log.info("[ShortcutTakeover] took over ${shortcutLabel()} from Bookmarks in keymap=${editable.presentableName}")
            maybeShowNotice()
        } catch (e: Exception) {
            log.warn("[ShortcutTakeover] failed to take over shortcut: ${e.message}", e)
        } finally {
            applying = false
        }
    }

    private fun maybeShowNotice(force: Boolean = false) {
        val settings = settings()
        if (!force && (settings.state.answered || settings.state.noticeShown)) return
        settings.state.noticeShown = true

        val shortcutLabel = shortcutLabel()
        val notification = NotificationGroupManager.getInstance()
            .getNotificationGroup("OpenCode")
            .createNotification(
                "OpenCode shortcut",
                "OpenCode now opens with $shortcutLabel instead of Bookmarks.",
                NotificationType.INFORMATION,
            )
        notification.addAction(NotificationAction.createSimple("Got It") {
            accept()
            notification.expire()
        })
        notification.addAction(NotificationAction.createSimple("Revert") {
            revert()
            notification.expire()
        })
        notification.notify(null)
        log.info("[ShortcutTakeover] notice shown (force=$force)")
    }

    /** Got It：确保这一个快捷键归本插件（只从 Bookmarks 移除它；如果之前 Revert 过也重新加上）。 */
    private fun accept() {
        try {
            ensureTakeoverShortcut(editableActiveKeymap(), takeoverShortcut())
            settings().state.reverted = false
            settings().state.answered = true
            log.info("[ShortcutTakeover] accepted; answered=true reverted=false")
        } catch (e: Exception) {
            log.warn("[ShortcutTakeover] accept failed: ${e.message}", e)
        }
    }

    private fun takeoverShortcut(): Shortcut {
        val modifiers = if (SystemInfoRt.isMac) InputEvent.META_DOWN_MASK else InputEvent.ALT_DOWN_MASK
        return KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_2, modifiers), null)
    }

    private fun shortcutLabel(): String = if (SystemInfoRt.isMac) "⌘2" else "Alt+2"

    /**
     * 完全 Revert：
     * - 只删掉本插件 action 上的这一个快捷键（用户绑的其他快捷键不动）
     * - 只把这一个快捷键还给 Bookmarks
     * - 持久记录 reverted，之后切换 keymap / 重启不再自动接管
     */
    private fun revert() {
        try {
            restoreShortcutToBookmarks(editableActiveKeymap(), takeoverShortcut())
            settings().state.reverted = true
            settings().state.answered = true
            log.info("[ShortcutTakeover] reverted; answered=true reverted=true")
        } catch (e: Exception) {
            log.warn("[ShortcutTakeover] revert failed: ${e.message}", e)
        }
    }

    private fun editableActiveKeymap(): Keymap {
        val manager = KeymapManagerEx.getInstanceEx()
        val active = manager.activeKeymap
        if (active.canModify()) return active
        val baseName = "${active.presentableName} copy"
        val existingNames = manager.allKeymaps.mapTo(HashSet()) { it.presentableName }
        var name = baseName
        var suffix = 2
        while (name in existingNames) {
            name = "$baseName $suffix"
            suffix++
        }
        val copy = active.deriveKeymap(name)
        manager.schemeManager.addScheme(copy)
        manager.setActiveKeymap(copy)
        return copy
    }

    internal companion object {
        /** 只从 Bookmarks 移除这一个快捷键，不碰 Bookmarks 的其他快捷键或其他 action。 */
        internal fun removeTakeoverShortcutFromBookmarks(keymap: Keymap, shortcut: Shortcut) {
            if (shortcut in keymap.getShortcuts(BOOKMARKS_ACTION_ID)) {
                keymap.removeShortcut(BOOKMARKS_ACTION_ID, shortcut)
            }
        }

        /** Got It：确保只有这一个快捷键归本插件，且只从 Bookmarks 移除它。 */
        internal fun ensureTakeoverShortcut(keymap: Keymap, shortcut: Shortcut) {
            removeTakeoverShortcutFromBookmarks(keymap, shortcut)
            if (shortcut !in keymap.getShortcuts(OPENCODE_ACTION_ID)) {
                keymap.addShortcut(OPENCODE_ACTION_ID, shortcut)
            }
        }

        /** 只移除本插件 action 的这一个快捷键。 */
        internal fun removeOwnShortcut(keymap: Keymap, shortcut: Shortcut) {
            if (shortcut in keymap.getShortcuts(OPENCODE_ACTION_ID)) {
                keymap.removeShortcut(OPENCODE_ACTION_ID, shortcut)
            }
        }

        /** Revert：只移除本插件 action 的这一个快捷键，并把这一个快捷键还给 Bookmarks。 */
        internal fun restoreShortcutToBookmarks(keymap: Keymap, shortcut: Shortcut) {
            removeOwnShortcut(keymap, shortcut)
            if (shortcut !in keymap.getShortcuts(BOOKMARKS_ACTION_ID)) {
                keymap.addShortcut(BOOKMARKS_ACTION_ID, shortcut)
            }
        }
    }
}
