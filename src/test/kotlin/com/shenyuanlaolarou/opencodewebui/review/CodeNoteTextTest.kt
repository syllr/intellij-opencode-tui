package com.shenyuanlaolarou.opencodewebui.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 代码批注的行号计算与 location/content 文本渲染（纯函数）。 */
class CodeNoteTextTest {

    @Test
    fun `lineRange returns 1-based inclusive lines for a multiline selection`() {
        val text = "line1\nline2\nline3\nline4"
        val start = text.indexOf("line2")
        val end = text.indexOf("line4")

        assertEquals(2 to 3, CodeNoteText.lineRange(text, start, end))
    }

    @Test
    fun `lineRange treats a selection including trailing newline as the previous line`() {
        val text = "a\nb\nc\n"
        val start = 0
        val end = text.indexOf("c")

        assertEquals(1 to 2, CodeNoteText.lineRange(text, start, end))
    }

    @Test
    fun `render uses location comment and content fields`() {
        val notes = listOf(
            note("src/a.kt", 10, 10, "val x = 1", "why this?"),
            note("src/b.kt", 2, 4, "foo()\nbar()", "rename this"),
        )

        val rendered = CodeNoteText.render(notes)

        assertTrue(
            rendered.contains(
                "comment: why this?\nlocation:src/a.kt:10\ncontent:\n```\nval x = 1\n```",
            ),
        )
        assertTrue(
            rendered.contains(
                "comment: rename this\nlocation:src/b.kt:2-4\ncontent:\n```\nfoo()\nbar()\n```",
            ),
        )
        assertTrue(rendered.indexOf("location:src/a.kt:10") < rendered.indexOf("location:src/b.kt:2-4"))
    }

    @Test
    fun `render indents multiline comments continuation lines`() {
        val notes = listOf(note("a.txt", 1, 1, "code", "line1\nline2"))

        val rendered = CodeNoteText.render(notes)

        assertTrue(rendered.contains("comment: line1\n         line2"))
    }

    @Test
    fun `render dedents quoted code so all lines keep relative indentation`() {
        val notes = listOf(
            note(
                "src/a.xml",
                1,
                4,
                "        <activation />\n        </task>\n        <projects_view>\n          <tree_state>",
                "check",
            ),
        )

        val rendered = CodeNoteText.render(notes)

        assertTrue(
            rendered.contains(
                "content:\n```\n<activation />\n</task>\n<projects_view>\n  <tree_state>\n```",
            ),
        )
    }

    @Test
    fun `render uses a longer fence when the quoted code contains backticks`() {
        val notes = listOf(note("a.md", 1, 1, "```kotlin\nval x = 1\n```", "check"))

        val rendered = CodeNoteText.render(notes)

        assertTrue(rendered.contains("````\n```kotlin\nval x = 1\n```\n````"))
    }

    private fun note(file: String, start: Int, end: Int, quote: String, text: String) =
        CodeNote("id-$file-$start", file, start, end, quote, text)
}
