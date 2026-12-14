package com.shenyuanlaolarou.opencodewebui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 终端启动命令拼接与 session list 解析（纯函数，不启动终端）。 */
class TerminalLauncherTest {

    @Test
    fun `command runs plain opencode when the project has no session`() {
        val joined = TerminalLauncher.command("opencode").joinToString(" ")

        assertTrue("must run opencode: $joined", joined.contains("opencode"))
        assertTrue("must not pass --standalone: $joined", "--standalone" !in joined)
        assertTrue("must not pass --continue (broken in opencode 2.5.1): $joined", "--continue" !in joined)
    }

    @Test
    fun `command resumes the chosen session`() {
        val joined = TerminalLauncher.command("opencode", "ses_d8bd0cf96ffeJ3m3Wbg44061pJ").joinToString(" ")

        assertTrue("must pass --session: $joined", joined.contains("opencode --session ses_d8bd0cf96ffeJ3m3Wbg44061pJ"))
    }

    @Test
    fun `command disables the TUI inner tab strip`() {
        val joined = TerminalLauncher.command("opencode").joinToString(" ")

        assertTrue(
            "must turn off TUI session tabs: $joined",
            joined.contains("${TerminalLauncher.TUI_CONFIG_ENV}='${TerminalLauncher.TUI_CONFIG_JSON}'"),
        )
    }

    @Test
    fun `command uses the resolved absolute executable`() {
        val joined = TerminalLauncher.command("/opt/opencode/bin/opencode").joinToString(" ")

        assertTrue("must run the absolute executable: $joined", joined.contains("/opt/opencode/bin/opencode"))
    }

    @Test
    fun `blank executable falls back to opencode`() {
        val joined = TerminalLauncher.command("   ").joinToString(" ")

        assertTrue("must fall back to plain opencode: $joined", joined.endsWith("opencode"))
    }

    @Test
    fun `executable path with spaces is quoted`() {
        val joined = TerminalLauncher.command("/Applications/Open Code/bin/opencode").joinToString(" ")

        assertTrue("must quote the path: $joined", joined.contains("'/Applications/Open Code/bin/opencode'"))
    }

    @Test
    fun `parses recent sessions newest first with fallbacks`() {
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
