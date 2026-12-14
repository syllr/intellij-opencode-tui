package com.shenyuanlaolarou.opencodewebui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 终端启动命令拼接（纯函数，不启动终端）。 */
class TerminalLauncherTest {

    @Test
    fun `plain opencode when the project has no session yet`() {
        assertEquals("opencode", TerminalLauncher.opencodeCommand(null))
    }

    @Test
    fun `resumes the latest session when there is one`() {
        assertEquals("opencode --session ses_abc", TerminalLauncher.opencodeCommand("ses_abc"))
    }

    @Test
    fun `command attaches to the background service without --standalone`() {
        val command = TerminalLauncher.command("ses_abc")

        val joined = command.joinToString(" ")
        assertTrue("must run opencode with the session id: $joined", joined.contains("opencode --session ses_abc"))
        assertTrue("must not start a private server: $joined", "--standalone" !in joined)
    }

    @Test
    fun `command without a session still runs opencode`() {
        val joined = TerminalLauncher.command(null).joinToString(" ")

        assertTrue("must end with plain opencode: $joined", joined.endsWith("opencode"))
    }
}
