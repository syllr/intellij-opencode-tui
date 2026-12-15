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
                "# User Request 1\n\nwhy this?\n\n## File\n\nsrc/a.kt\n\n## Lines\n\n10\n\n## Quoted code\n\n```\nval x = 1\n```",
            ),
        )
        assertTrue(
            rendered.contains(
                "# User Request 2\n\nrename this\n\n## File\n\nsrc/b.kt\n\n## Lines\n\n2-4\n\n## Quoted code\n\n```\nfoo()\nbar()\n```",
            ),
        )
        assertTrue(rendered.indexOf("src/a.kt") < rendered.indexOf("src/b.kt"))
    }

    @Test
    fun `render keeps multiline note text under the note heading`() {
        val notes = listOf(note("a.txt", 1, 1, "code", "line1\nline2"))

        val rendered = CodeNoteText.render(notes)

        assertTrue(rendered.contains("# User Request 1\n\nline1\nline2\n\n## File"))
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
                "## Quoted code\n\n```\n<activation />\n</task>\n<projects_view>\n  <tree_state>\n```",
            ),
        )
    }

    @Test
    fun `render uses a longer fence when the quoted code contains backticks`() {
        val notes = listOf(note("a.md", 1, 1, "```kotlin\nval x = 1\n```", "check"))

        val rendered = CodeNoteText.render(notes)

        assertTrue(rendered.contains("````\n```kotlin\nval x = 1\n```\n````"))
    }

    @Test
    fun `render path note with multiple locations and no content`() {
        val note = CodeNote(
            id = "paths-1",
            scope = CodeNoteScope.Paths(listOf("src/main/kotlin/", "README.md", "config/")),
            text = "check these",
        )

        val rendered = CodeNoteText.render(listOf(note))

        assertEquals(
            "# User Request 1\n\n" +
                "check these\n\n" +
                "## Paths\n\n" +
                "- `src/main/kotlin/`\n" +
                "- `README.md`\n" +
                "- `config/`\n",
            rendered,
        )
    }

    @Test
    fun `location label distinguishes line and path notes`() {
        val lineNote = note("src/a.kt", 2, 4, "foo", "check")
        val pathNote = CodeNote(
            id = "paths-1",
            scope = CodeNoteScope.Paths(listOf("src/main/kotlin/", "README.md")),
            text = "check",
        )

        assertEquals("src/a.kt: lines 2-4", CodeNoteText.locationLabel(lineNote))
        assertEquals("src/main/kotlin/, README.md", CodeNoteText.locationLabel(pathNote))
    }

    @Test
    fun `normalize path keeps trailing slash for directories only`() {
        assertEquals("src/main/kotlin/", CodeNotesPaths.normalizePath("src/main/kotlin", true))
        assertEquals("src/main/kotlin/", CodeNotesPaths.normalizePath("src/main/kotlin/", true))
        assertEquals("./", CodeNotesPaths.normalizePath("", true))
        assertEquals("src/main/kotlin/Main.kt", CodeNotesPaths.normalizePath("src/main/kotlin/Main.kt", false))
    }

    private fun note(file: String, start: Int, end: Int, quote: String, text: String) =
        CodeNote(
            id = "id-$file-$start",
            scope = CodeNoteScope.Lines(file, start, end, quote),
            text = text,
        )
}
