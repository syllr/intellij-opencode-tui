package com.shenyuanlaolarou.opencodewebui.review

/**
 * 代码批注的纯文本处理：行号计算与渲染成发送给 agent 的提示文本。
 *
 * 发送格式参考 OpenCode 的 location/content 风格，comment 放在最上面，location/content 保持相邻：
 * ```
 * comment: <批注正文>
 * location:.env:15
 * content:
 * ```
 * <引用的代码>
 * ```
 * ```
 * 代码块不加语言标识（location 里已经有文件路径）。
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
        return notes.joinToString("\n\n") { note -> renderNote(note) } + "\n"
    }

    internal fun renderNote(note: CodeNote): String {
        val out = StringBuilder()
        val lineSpec = if (note.startLine == note.endLine) {
            "${note.startLine}"
        } else {
            "${note.startLine}-${note.endLine}"
        }
        out.append("comment: ").append(note.text.trim().replace("\n", "\n         ")).append('\n')
        out.append("location:").append(note.filePath).append(':').append(lineSpec).append('\n')
        out.append("content:\n")
        // 去掉选区共同的缩进，避免首行被 trim 掉缩进而后续行保留，导致代码块看起来错位
        appendFencedCode(out, note.quotedCode.trimIndent())
        return out.toString().trimEnd()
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
