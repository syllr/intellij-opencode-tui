package com.shenyuanlaolarou.opencodewebui.review

/**
 * 一条给 OpenCode TUI 的代码批注（仿 JetBrains Air 的 Code Note）。
 *
 * 批注分为两种范围：
 * - [CodeNoteScope.Lines]：编辑器里的行范围/选区，保存当时选中的代码片段
 * - [CodeNoteScope.Paths]：Project 目录树里选中的文件/目录路径集合，只发送路径，不带文件内容
 *
 * 不保存整文件或整段 diff：agent 本身就在同一个仓库里，收到路径和引用代码后可以自己读取当前内容。
 *
 * @property scope 批注定位的范围
 * @property text 批注正文
 * @property targetSessionId 目标 OpenCode 会话 id；null 表示发送时新建会话（New session）
 * @property targetSessionTitle 目标会话标题的快照，用于会话被删除后仍能显示
 */
internal data class CodeNote(
    val id: String,
    val scope: CodeNoteScope,
    val text: String,
    val targetSessionId: String? = null,
    val targetSessionTitle: String? = null,
)

internal sealed interface CodeNoteScope {

    /**
     * 编辑器行范围/选区。
     *
     * @property filePath 相对项目根目录的路径（统一使用 `/` 分隔；不在项目内时为绝对路径）
     * @property startLine 起始行号（从 1 开始，包含）
     * @property endLine 结束行号（从 1 开始，包含）
     * @property quotedCode 添加批注时选中的代码片段
     */
    data class Lines(
        val filePath: String,
        val startLine: Int,
        val endLine: Int,
        val quotedCode: String,
    ) : CodeNoteScope

    /**
     * Project 目录树选中的路径集合。
     *
     * @property paths 相对项目根目录的路径；目录以 `/` 结尾，文件不带 `/`
     */
    data class Paths(val paths: List<String>) : CodeNoteScope
}
