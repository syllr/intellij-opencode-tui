package com.shenyuanlaolarou.opencodewebui.review

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Font
import java.awt.image.BufferedImage

/** UI 文本截断（按钮里的长 session 名称等）。 */
class UiTextTest {

    private fun fontMetrics(): java.awt.FontMetrics {
        val image = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        return graphics.getFontMetrics(Font("Dialog", Font.PLAIN, 12))
    }

    @Test
    fun `short text stays unchanged`() {
        val fm = fontMetrics()
        assertEquals("问候", UiText.ellipsize("问候", fm, 120))
    }

    @Test
    fun `long session name is truncated to fit the width with ellipsis`() {
        val fm = fontMetrics()
        val longName = "A very very very very very very long OpenCode session title"
        val maxWidth = 120

        val result = UiText.ellipsize(longName, fm, maxWidth)

        assertTrue(result.endsWith("…"))
        assertTrue("width must fit: ${fm.stringWidth(result)} <= $maxWidth", fm.stringWidth(result) <= maxWidth)
        assertTrue(longName.startsWith(result.dropLast(1).trimEnd()))
    }

    @Test
    fun `zero width returns ellipsis`() {
        assertEquals("…", UiText.ellipsize("abc", fontMetrics(), 0))
    }
}
