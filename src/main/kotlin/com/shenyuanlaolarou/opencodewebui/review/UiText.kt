package com.shenyuanlaolarou.opencodewebui.review

import java.awt.FontMetrics

/** UI 文本截断工具。 */
internal object UiText {

    /** 按字体测量结果在末尾加省略号，保证不超过给定宽度。 */
    fun ellipsize(text: String, fm: FontMetrics, maxWidth: Int): String {
        if (maxWidth <= 0) return "…"
        if (fm.stringWidth(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 0 && fm.stringWidth(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        if (end <= 0) return ellipsis
        return text.substring(0, end).trimEnd() + ellipsis
    }
}
