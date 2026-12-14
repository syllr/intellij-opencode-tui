package com.shenyuanlaolarou.opencodewebui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 终端启动命令拼接（纯函数，不启动终端）。 */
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
    fun `parseShellOutput extracts the absolute path between markers ignoring profile noise`() {
        val marker = "__OPENCODE_BIN__"
        val end = "__END__"
        val output = "welcome to shell\n${marker}/Users/me/.opencode/bin/opencode$end\ntrailing\n"

        assertEquals("/Users/me/.opencode/bin/opencode", TerminalLauncher.parseShellOutput(output))
    }

    @Test
    fun `parseShellOutput ignores empty or relative results`() {
        val marker = "__OPENCODE_BIN__"
        val end = "__END__"

        assertNull(TerminalLauncher.parseShellOutput("${marker}${end}\n"))
        assertNull(TerminalLauncher.parseShellOutput("${marker}opencode$end\n"))
        assertNull(TerminalLauncher.parseShellOutput("no marker"))
    }

    @Test
    fun `parseWhereOutput picks the first non-blank path`() {
        assertEquals(
            "C:\\Users\\me\\.opencode\\bin\\opencode.exe",
            TerminalLauncher.parseWhereOutput("\nC:\\Users\\me\\.opencode\\bin\\opencode.exe\nC:\\other\\opencode.cmd\n"),
        )
    }

    @Test
    fun `executable path with spaces is quoted`() {
        val joined = TerminalLauncher.command("/Applications/Open Code/bin/opencode").joinToString(" ")

        assertTrue("must quote the path: $joined", joined.contains("'/Applications/Open Code/bin/opencode'"))
    }
}
