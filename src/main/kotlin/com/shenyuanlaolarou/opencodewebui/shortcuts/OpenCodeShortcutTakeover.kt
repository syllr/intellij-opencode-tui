package com.shenyuanlaolarou.opencodewebui.shortcuts

import com.intellij.application.options.schemes.SchemeNameGenerator
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.Shortcut
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.keymap.KeyMapBundle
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
 * 照 Air 的做法接管 Cmd+2（Mac）/ Alt+2（其它平台）：
 *
 * 1. 启动（以及切换 keymap）时，如果当前 keymap 里本插件 action 的快捷键和 `Bookmarks` 冲突：
 *    - 把当前 keymap 变成可编辑（内置 scheme 会派生成 `<name> copy`）
 *    - 把该快捷键从 `ActivateBookmarksToolWindow` 上删掉（写空绑定）
 * 2. 首次接管时弹通知（Got It / Revert）：
 *    - Got It → 记录 answered，保留 keymap 改动
 *    - Revert → 把快捷键还给 Bookmarks，并给本插件 action 写空绑定（之后重启也不再抢），记录 answered
 *
 * 和 Air 一样，这会修改用户 keymap 文件；卸载插件后需要在 Settings | Keymap 里手动把
 * "Activate Bookmarks Tool Window" 的快捷键恢复回来。
 */
class OpenCodeShortcutTakeover {

    private val log = thisLogger()
    private var applying = false

    init {
        ApplicationManager.getApplication().messageBus.connect().subscribe(
            KeymapManagerListener.TOPIC,
            object : KeymapManagerListener {
                override fun activeKeymapChanged(keymap: Keymap?) {
                    ApplicationManager.getApplication().invokeLater { applyTakeover() }
                }
            },
        )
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
        val ourShortcuts = active.getShortcuts(OPENCODE_ACTION_ID).toSet()
        val prevShortcuts = active.getShortcuts(BOOKMARKS_ACTION_ID).toSet()
        val shared = ourShortcuts.intersect(prevShortcuts)
        if (ourShortcuts.isEmpty() || shared.isEmpty()) return

        applying = true
        try {
            val editable = editableActiveKeymap()
            for (shortcut in shared) {
                editable.removeShortcut(BOOKMARKS_ACTION_ID, shortcut)
            }
            log.info("[ShortcutTakeover] took over ${shared.size} shortcut(s) in keymap=${editable.presentableName}")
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

        val shortcutLabel = if (SystemInfoRt.isMac) "⌘2" else "Alt+2"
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

    /** Got It：确保 Cmd+2 归本插件（从 Bookmarks 移除；如果之前 Revert 过也重新加上）。 */
    private fun accept() {
        try {
            val editable = editableActiveKeymap()
            val shortcut = takeoverShortcut()
            if (shortcut in editable.getShortcuts(BOOKMARKS_ACTION_ID)) {
                editable.removeShortcut(BOOKMARKS_ACTION_ID, shortcut)
            }
            if (shortcut !in editable.getShortcuts(OPENCODE_ACTION_ID)) {
                editable.addShortcut(OPENCODE_ACTION_ID, shortcut)
            }
        } catch (e: Exception) {
            log.warn("[ShortcutTakeover] accept failed: ${e.message}", e)
        } finally {
            settings().state.answered = true
            log.info("[ShortcutTakeover] accepted; answered=true")
        }
    }

    private fun takeoverShortcut(): Shortcut {
        val modifiers = if (SystemInfoRt.isMac) InputEvent.META_DOWN_MASK else InputEvent.ALT_DOWN_MASK
        return KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_2, modifiers), null)
    }

    /** Revert：把快捷键还给 Bookmarks，并给本插件 action 写空绑定（禁用它）。*/
    private fun revert() {
        try {
            val editable = editableActiveKeymap()
            val ourShortcuts = editable.getShortcuts(OPENCODE_ACTION_ID)
            for (shortcut in ourShortcuts) {
                editable.removeShortcut(OPENCODE_ACTION_ID, shortcut)
            }
            val shortcut = takeoverShortcut()
            if (shortcut !in editable.getShortcuts(BOOKMARKS_ACTION_ID)) {
                editable.addShortcut(BOOKMARKS_ACTION_ID, shortcut)
            }
        } catch (e: Exception) {
            log.warn("[ShortcutTakeover] revert failed: ${e.message}", e)
        } finally {
            settings().state.answered = true
            log.info("[ShortcutTakeover] reverted; answered=true")
        }
    }

    private fun editableActiveKeymap(): Keymap {
        val manager = KeymapManagerEx.getInstanceEx()
        val active = manager.activeKeymap
        if (active.canModify()) return active
        val baseName = KeyMapBundle.message("new.keymap.name", active.presentableName)
        val name = SchemeNameGenerator.getUniqueName(baseName) { candidate ->
            manager.allKeymaps.any { it.presentableName == candidate }
        }
        val copy = active.deriveKeymap(name)
        manager.schemeManager.addScheme(copy)
        manager.setActiveKeymap(copy)
        return copy
    }
}
