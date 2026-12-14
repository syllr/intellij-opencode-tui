package com.shenyuanlaolarou.opencodewebui.shortcuts

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.Shortcut
import com.intellij.openapi.keymap.Keymap
import com.shenyuanlaolarou.opencodewebui.BOOKMARKS_ACTION_ID
import com.shenyuanlaolarou.opencodewebui.OPENCODE_ACTION_ID
import com.shenyuanlaolarou.opencodewebui.actions.ToggleOpenCodeToolWindowAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.lang.reflect.Proxy
import javax.swing.KeyStroke

/** 快捷键接管/还原只动指定的那一个快捷键，且只涉及 Bookmarks。 */
class OpenCodeShortcutTakeoverTest {

    private val meta2: Shortcut = KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_2, InputEvent.META_DOWN_MASK), null)
    private val alt2: Shortcut = KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_2, InputEvent.ALT_DOWN_MASK), null)
    private val other: Shortcut = KeyboardShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_9, InputEvent.META_DOWN_MASK), null)

    @Test
    fun `takeover only removes the target shortcut from Bookmarks`() {
        val our = mutableListOf(meta2)
        val bookmarks = mutableListOf(meta2, other)
        val keymap = fakeKeymap(our, bookmarks)

        OpenCodeShortcutTakeover.removeTakeoverShortcutFromBookmarks(keymap, meta2)

        assertEquals(listOf<Shortcut>(meta2), our)
        assertEquals(listOf<Shortcut>(other), bookmarks)
    }

    @Test
    fun `got it keeps other shortcuts and only takes the target one`() {
        val our = mutableListOf(other)
        val bookmarks = mutableListOf(meta2, alt2)
        val keymap = fakeKeymap(our, bookmarks)

        OpenCodeShortcutTakeover.ensureTakeoverShortcut(keymap, meta2)

        assertEquals(listOf(other, meta2), our)
        assertEquals(listOf<Shortcut>(alt2), bookmarks)
    }

    @Test
    fun `revert only removes the target shortcut from us and gives it back to Bookmarks`() {
        val our = mutableListOf(meta2, other)
        val bookmarks = mutableListOf<Shortcut>()
        val keymap = fakeKeymap(our, bookmarks)

        OpenCodeShortcutTakeover.restoreShortcutToBookmarks(keymap, meta2)

        assertEquals(listOf<Shortcut>(other), our)
        assertEquals(listOf<Shortcut>(meta2), bookmarks)
    }

    @Test
    fun `reverted cleanup removes only the target shortcut from us and leaves Bookmarks alone`() {
        val our = mutableListOf(meta2, other)
        val bookmarks = mutableListOf<Shortcut>()
        val keymap = fakeKeymap(our, bookmarks)

        OpenCodeShortcutTakeover.removeOwnShortcut(keymap, meta2)

        assertEquals(listOf<Shortcut>(other), our)
        assertEquals(emptyList<Shortcut>(), bookmarks)
    }

    @Test
    fun `revert does not duplicate a shortcut Bookmarks already has`() {
        val our = mutableListOf(meta2)
        val bookmarks = mutableListOf(meta2)
        val keymap = fakeKeymap(our, bookmarks)

        OpenCodeShortcutTakeover.restoreShortcutToBookmarks(keymap, meta2)

        assertEquals(emptyList<Shortcut>(), our)
        assertEquals(listOf<Shortcut>(meta2), bookmarks)
    }

    @Test
    fun `promoter suppresses only Bookmarks and Air when our shortcut conflicts`() {
        val our = newAction()
        val bookmarks = newAction()
        val air = newAction()
        val other = newAction()

        val suppressed = ToggleOpenCodeToolWindowAction.chooseSuppressed(
            ourActions = listOf(our),
            conflictingActions = listOf(bookmarks, air),
            reverted = false,
        )

        assertEquals(listOf(bookmarks, air), suppressed)
        assertTrue(other !in suppressed)
    }

    @Test
    fun `promoter does not touch Bookmarks on another shortcut when our action is absent`() {
        val bookmarks = newAction()

        val suppressed = ToggleOpenCodeToolWindowAction.chooseSuppressed(
            ourActions = emptyList(),
            conflictingActions = listOf(bookmarks),
            reverted = false,
        )

        assertTrue(suppressed.isEmpty())
    }

    @Test
    fun `after revert promoter suppresses our action instead of Bookmarks and Air`() {
        val our = newAction()
        val bookmarks = newAction()
        val air = newAction()

        val suppressed = ToggleOpenCodeToolWindowAction.chooseSuppressed(
            ourActions = listOf(our),
            conflictingActions = listOf(bookmarks, air),
            reverted = true,
        )

        assertEquals(listOf(our), suppressed)
    }

    private fun newAction(): AnAction = object : AnAction() {
        override fun actionPerformed(e: AnActionEvent) {}
    }

    private fun fakeKeymap(our: MutableList<Shortcut>, bookmarks: MutableList<Shortcut>): Keymap {
        val bindings = mutableMapOf(
            OPENCODE_ACTION_ID to our,
            BOOKMARKS_ACTION_ID to bookmarks,
        )
        return Proxy.newProxyInstance(
            Keymap::class.java.classLoader,
            arrayOf(Keymap::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getShortcuts" -> (bindings[args[0] as String] ?: emptyList()).toTypedArray()
                "removeShortcut" -> {
                    bindings.getOrPut(args[0] as String) { mutableListOf() }.remove(args[1] as Shortcut)
                    null
                }
                "addShortcut" -> {
                    bindings.getOrPut(args[0] as String) { mutableListOf() }.add(args[1] as Shortcut)
                    null
                }
                "toString" -> "FakeKeymap"
                else -> error("unexpected Keymap call: ${method.name}")
            }
        } as Keymap
    }
}
