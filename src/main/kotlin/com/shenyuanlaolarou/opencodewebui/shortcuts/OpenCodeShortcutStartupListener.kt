package com.shenyuanlaolarou.opencodewebui.shortcuts

import com.intellij.ide.AppLifecycleListener
import com.intellij.openapi.application.ApplicationManager

/** IDE 启动完成后触发一次快捷键接管检查（与 Air 的 `appStarted` 一致）。 */
class OpenCodeShortcutStartupListener : AppLifecycleListener {
    override fun appStarted() {
        ApplicationManager.getApplication().getService(OpenCodeShortcutTakeover::class.java).onStarted()
    }
}
