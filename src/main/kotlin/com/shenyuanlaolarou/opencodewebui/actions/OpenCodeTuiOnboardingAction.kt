package com.shenyuanlaolarou.opencodewebui.actions

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAware
import com.shenyuanlaolarou.opencodewebui.shortcuts.OpenCodeShortcutTakeover

/**
 * 手动唤出 OpenCode TUI 的 onboarding 提示（Cmd+2 / Alt+2 的 Got It / Revert），方便随时反悔。
 *
 * Air 原生没有这个入口；这是我们的补充：Tools 菜单 / Find Action 搜 "OpenCode TUI Onboard"。
 */
class OpenCodeTuiOnboardingAction : AnAction(), DumbAware {
    override fun actionPerformed(e: AnActionEvent) {
        ApplicationManager.getApplication().getService(OpenCodeShortcutTakeover::class.java).showNotice()
    }
}
