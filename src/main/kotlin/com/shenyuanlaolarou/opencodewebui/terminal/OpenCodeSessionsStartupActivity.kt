package com.shenyuanlaolarou.opencodewebui.terminal

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** 项目打开后立刻创建会话列表服务并开始定时刷新，不依赖 OpenCode 工具窗是否显示。 */
class OpenCodeSessionsStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        OpenCodeSessionsStore.getInstance(project)
    }
}
