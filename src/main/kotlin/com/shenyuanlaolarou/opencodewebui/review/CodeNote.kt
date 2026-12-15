package com.shenyuanlaolarou.opencodewebui.review

/**
 * 一条给 OpenCode TUI 的代码批注（仿 JetBrains Air 的 Code Note）。
 *
 * 只保存定位信息和当时选中的代码片段，不保存整文件/整段 diff：
 * agent 本身就在同一个仓库里，收到文件路径、行号和引用代码后可以自己读取当前内容。
 *
 * @property filePath 相对项目根目录的路径（统一使用 `/` 分隔；不在项目内时为绝对路径）
 * @property startLine 起始行号（从 1 开始，包含）
 * @property endLine 结束行号（从 1 开始，包含）
 * @property quotedCode 添加批注时选中的代码片段
 * @property text 批注正文
 * @property targetSessionId 目标 OpenCode 会话 id；null 表示发送时新建会话（New session）
 * @property targetSessionTitle 目标会话标题的快照，用于会话被删除后仍能显示
 */
internal data class CodeNote(
    val id: String,
    val filePath: String,
    val startLine: Int,
    val endLine: Int,
    val quotedCode: String,
    val text: String,
    val targetSessionId: String? = null,
    val targetSessionTitle: String? = null,
)
