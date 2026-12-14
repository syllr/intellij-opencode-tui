package com.shenyuanlaolarou.opencodewebui.shortcuts

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

/**
 * 快捷键接管的状态（对应 Air 的 `airOnboarding.xml`）：
 * - `answered`：用户点过 Got It / Revert
 * - `noticeShown`：通知是否已经弹过（只弹一次）
 * - `reverted`：用户点了 Revert（完整还原快捷键并停止自动接管，重启/切 keymap 后仍保持）
 */
@State(name = "OpenCodeShortcutTakeover", storages = [Storage("opencodeTui.xml")])
class OpenCodeShortcutSettings : PersistentStateComponent<OpenCodeShortcutSettings.State> {

    class State {
        var answered: Boolean = false
        var noticeShown: Boolean = false
        var reverted: Boolean = false
    }

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }
}
