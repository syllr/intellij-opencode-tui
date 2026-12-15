package com.shenyuanlaolarou.opencodewebui.review

/**
 * 代码批注的纯文本处理：行号计算与渲染成发送给 agent 的提示文本。
 *
 * 每条批注用 `# User Request N` 作为一级标题，用户写的正文直接跟在标题下面；内部各段使用二级标题：
 * ```
 * # User Request 1
 *
 * why this?
 *
 * ## File
 *
 * src/Foo.kt
 *
 * ## Lines
 *
 * 10-20
 *
 * ## Quoted code
 *
 * ```
 * <引用的代码>
 * ```
 * ```
 *
 * 路径级批注只列路径，不带引用代码：
 * ```
 * # User Request 1
 *
 * nihao
 *
 * ## Paths
 *
 * - `src/main/kotlin/`
 * - `README.md`
 * ```
 */
internal object CodeNoteText {

    /** 计算选区 [startOffset, endOffset) 覆盖的 1-based 起止行号（包含选中内容的首尾行）。 */
    fun lineRange(documentText: String, startOffset: Int, endOffset: Int): Pair<Int, Int> {
        require(startOffset >= 0 && endOffset >= startOffset && endOffset <= documentText.length) {
            "invalid selection: $startOffset..$endOffset (length=${documentText.length})"
        }
        val start = startOffset.coerceAtMost(documentText.length)
        val end = endOffset.coerceAtMost(documentText.length)
        val startLine = countNewlinesBefore(documentText, start) + 1
        // 选区结束位置是排他的：如果正好落在行首（选中了上一行的换行符），结束行应算上一行
        val lastOffset = if (end > start) end - 1 else start
        val endLine = countNewlinesBefore(documentText, lastOffset) + 1
        return startLine to endLine.coerceAtLeast(startLine)
    }

    private fun countNewlinesBefore(text: String, offset: Int): Int {
        var count = 0
        for (i in 0 until offset.coerceAtMost(text.length)) {
            if (text[i] == '\n') count++
        }
        return count
    }

    /** 渲染待发送给 agent 的文本。 */
    fun render(notes: List<CodeNote>): String {
        if (notes.isEmpty()) return ""
        var noteNumber = 0
        return notes.joinToString("\n\n") { note -> renderNote(note, ++noteNumber) } + "\n"
    }

    internal fun renderNote(note: CodeNote, noteNumber: Int = 1): String {
        val out = StringBuilder()
        out.append("# User Request ").append(noteNumber).append("\n\n")
        out.append(note.text.trim())
        when (val scope = note.scope) {
            is CodeNoteScope.Lines -> {
                out.append("\n\n## File\n\n").append(scope.filePath).append("\n")
                val lineSpec = if (scope.startLine == scope.endLine) {
                    "${scope.startLine}"
                } else {
                    "${scope.startLine}-${scope.endLine}"
                }
                out.append("\n## Lines\n\n").append(lineSpec).append("\n")
                out.append("\n## Quoted code\n\n")
                // 去掉选区共同的缩进，避免首行被 trim 掉缩进而后续行保留，导致代码块看起来错位
                appendFencedCode(out, scope.quotedCode.trimIndent())
            }
            is CodeNoteScope.Paths -> {
                // 路径级批注只发送路径，不带引用代码；目录路径已统一以 `/` 结尾
                out.append("\n\n## Paths\n\n")
                scope.paths.forEach { path ->
                    out.append("- `").append(path).append("`\n")
                }
            }
        }
        return out.toString().trimEnd()
    }

    /** Code Notes 面板/卡片里显示的位置摘要。 */
    fun locationLabel(note: CodeNote): String = when (val scope = note.scope) {
        is CodeNoteScope.Lines -> {
            val lines = if (scope.startLine == scope.endLine) {
                "line ${scope.startLine}"
            } else {
                "lines ${scope.startLine}-${scope.endLine}"
            }
            "${scope.filePath}: $lines"
        }
        is CodeNoteScope.Paths -> scope.paths.joinToString(", ")
    }

    /** 用足够长的反引号围栏包住引用代码，避免代码里自带 ``` 时提前结束代码块。 */
    private fun appendFencedCode(out: StringBuilder, code: String) {
        var longestRun = 0
        var currentRun = 0
        for (ch in code) {
            if (ch == '`') {
                currentRun++
                if (currentRun > longestRun) longestRun = currentRun
            } else {
                currentRun = 0
            }
        }
        val fence = "`".repeat(maxOf(3, longestRun + 1))
        out.append(fence).append('\n')
        out.append(code.replace("\r\n", "\n").replace('\r', '\n'))
        if (!code.endsWith("\n")) out.append('\n')
        out.append(fence)
    }
}
