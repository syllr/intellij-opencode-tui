package com.shenyuanlaolarou.opencodewebui.shortcuts

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** 项目启动完成后触发一次快捷键接管检查（替代已标记 internal 的 AppLifecycleListener.appStarted）。 */
class OpenCodeShortcutStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        ApplicationManager.getApplication().getService(OpenCodeShortcutTakeover::class.java).onStarted()
    }
}
