package com.shenyuanlaolarou.opencodewebui.toolWindow

import com.intellij.openapi.diagnostic.thisLogger
import java.awt.Component
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.KeyStroke

/**
 * 把 `ESC` 从 IDE 手里抢回来交给内嵌页面。
 *
 * 问题：内嵌 Web UI 的输入框按 `ESC` 时，IntelliJ 的 `WHEN_IN_FOCUSED_WINDOW` inputMap 会先吃掉它，
 * 焦点随后离开 JCEF 组件，之后所有按键都进不了页面（v1 JCEF 时代实测，v2 同样存在）。
 *
 * 做法：在 JCEF 组件上注册一个空的 `ESC` 动作，把按键"消耗"掉，页面就能正常收到它（关弹层等）。
 *
 * **只处理 ESC**。`Cmd+K` / `Cmd+,` 不拦：opencode v2 的 Web UI 自己把 `mod+k` 绑成了命令面板
 * （`packages/app/src/shell/commands/command.tsx` 的 `DEFAULT_PALETTE_KEYBIND = "mod+k,mod+shift+p"`），
 * 拦掉等于砸掉它。
 */
internal object JcefKeyboardInterceptor {

    private val emptyAction = object : AbstractAction() {
        override fun actionPerformed(e: java.awt.event.ActionEvent?) {}
    }

    /** 在 [component] 上消耗 `ESC`（非 `JComponent` 时静默跳过）。 */
    fun interceptKeys(component: Component) {
        if (component !is JComponent) {
            thisLogger().debug("[JcefKeyboardInterceptor] component is not JComponent, ESC interception skipped")
            return
        }

        component.focusTraversalKeysEnabled = false
        component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), BLOCK_ACTION)
        component.actionMap.put(BLOCK_ACTION, emptyAction)
    }

    private const val BLOCK_ACTION = "opencode-web-ui.block-escape"
}
