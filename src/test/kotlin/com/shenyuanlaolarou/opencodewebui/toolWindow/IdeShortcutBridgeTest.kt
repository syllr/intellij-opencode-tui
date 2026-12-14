package com.shenyuanlaolarou.opencodewebui.toolWindow

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.JPanel

/**
 * [IdeShortcutBridge] 的键位判定：只认"恰好 Settings 修饰键 + 逗号"。
 *
 * 现场：`Cmd+Shift+,` 在 opencode 里是"在新窗口打开设置"，`Cmd+K` 是命令面板，
 * 都不能被这条桥接抢走。
 */
class IdeShortcutBridgeTest {

    private val owner = JPanel()

    private fun key(
        keyCode: Int = KeyEvent.VK_COMMA,
        meta: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        id: Int = KeyEvent.KEY_PRESSED,
    ): KeyEvent {
        var modifiers = 0
        if (meta) modifiers = modifiers or InputEvent.META_DOWN_MASK
        if (ctrl) modifiers = modifiers or InputEvent.CTRL_DOWN_MASK
        if (alt) modifiers = modifiers or InputEvent.ALT_DOWN_MASK
        if (shift) modifiers = modifiers or InputEvent.SHIFT_DOWN_MASK
        return KeyEvent(owner, id, System.currentTimeMillis(), modifiers, keyCode, KeyEvent.CHAR_UNDEFINED)
    }

    @Test
    fun `accepts the platform settings combination only`() {
        val isMac = System.getProperty("os.name").lowercase().contains("mac")
        val settings = if (isMac) key(meta = true) else key(ctrl = true)

        assertTrue("settings combo must be accepted: ${settings.modifiersEx}", IdeShortcutBridge.isSettingsCombo(settings))
    }

    @Test
    fun `rejects extra modifiers`() {
        assertFalse("shift+comma is opencode's open-in-new-window", IdeShortcutBridge.isSettingsCombo(key(meta = true, shift = true)))
        assertFalse(IdeShortcutBridge.isSettingsCombo(key(ctrl = true, shift = true)))
        assertFalse(IdeShortcutBridge.isSettingsCombo(key(meta = true, alt = true)))
    }

    @Test
    fun `rejects plain comma and other keys`() {
        assertFalse("plain comma is typing", IdeShortcutBridge.isSettingsCombo(key()))
        assertFalse(IdeShortcutBridge.isSettingsCombo(key(meta = true, keyCode = KeyEvent.VK_K)))
        assertFalse(IdeShortcutBridge.isSettingsCombo(key(ctrl = true, keyCode = KeyEvent.VK_K)))
    }

    @Test
    fun `rejects key release and typed events`() {
        assertFalse(IdeShortcutBridge.isSettingsCombo(key(meta = true, id = KeyEvent.KEY_RELEASED)))
        assertFalse(IdeShortcutBridge.isSettingsCombo(key(ctrl = true, id = KeyEvent.KEY_RELEASED)))
    }
}
