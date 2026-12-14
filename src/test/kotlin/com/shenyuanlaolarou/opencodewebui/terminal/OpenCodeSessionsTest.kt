package com.shenyuanlaolarou.opencodewebui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `opencode session list --format json` 的解析与过滤（纯函数）。 */
class OpenCodeSessionsTest {

    @Test
    fun `parses sessions newest first with fallbacks`() {
        val json = """[
          {"id":"ses_old","title":"旧会话","updated":100,"created":1},
          {"id":"ses_new","updated":200,"created":1},
          {"id":"dummy","title":"invalid","updated":300}
        ]"""

        val sessions = OpenCodeSessions.parseSessions(json)

        assertEquals(listOf("ses_new", "ses_old"), sessions.map { it.id })
        assertEquals("(untitled)", sessions.first().title)
        assertEquals("旧会话", sessions.last().title)
    }

    @Test
    fun `empty session list means no session`() {
        assertTrue(OpenCodeSessions.parseSessions("[]").isEmpty())
        assertTrue(OpenCodeSessions.parseSessions("not json").isEmpty())
    }

    @Test
    fun `filters sessions by title or id case-insensitively`() {
        val sessions = (1..100).map { i ->
            OpenCodeSession(
                id = "ses_test_$i",
                title = if (i % 2 == 0) "Greeting $i" else "会话 $i",
                updated = i.toLong(),
            )
        }

        assertEquals(100, OpenCodeSessions.filter(sessions, "  ").size)
        assertEquals(listOf("ses_test_50"), OpenCodeSessions.filter(sessions, "Greeting 50").map { it.id })
        assertEquals(50, OpenCodeSessions.filter(sessions, "greeting").size)
        assertEquals(listOf("ses_test_77"), OpenCodeSessions.filter(sessions, "ses_test_77").map { it.id })
        assertTrue(OpenCodeSessions.filter(sessions, "不存在").isEmpty())
    }

    @Test
    fun `all sessions are returned without a ten item cap`() {
        val json = (1..15).joinToString(prefix = "[", postfix = "]") { i ->
            """{"id":"ses_$i","title":"t$i","updated":$i}"""
        }

        val sessions = OpenCodeSessions.parseSessions(json)

        assertEquals(15, sessions.size)
        assertEquals("ses_15", sessions.first().id)
        assertEquals("ses_1", sessions.last().id)
    }
}
