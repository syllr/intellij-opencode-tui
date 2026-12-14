package com.shenyuanlaolarou.opencodewebui

/** 工具窗口 id（与 plugin.xml 的 `<toolWindow id="…">` 一致）。 */
internal const val OPENCODE_TOOL_WINDOW_ID = "OpenCodeWeb"

/** 工具窗口激活/开关 action 的 id（平台约定：`Activate<toolWindowId>ToolWindow`）。 */
internal const val OPENCODE_ACTION_ID = "ActivateOpenCodeWebToolWindow"

/** 平台 Bookmarks 工具窗的激活 action id（默认占用 Cmd+2）。 */
internal const val BOOKMARKS_ACTION_ID = "ActivateBookmarksToolWindow"
