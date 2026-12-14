package com.shenyuanlaolarou.opencodewebui.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [ServiceLocator] 的发现逻辑：读 `service.json`、解析、缺失处理。
 *
 * 不触网：只验证"读文件"这一半；探活部分由 [ServiceLocator.resolve] 的返回值约定覆盖。
 */
class ServiceLocatorTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `reads registration written by opencode`() {
        val dir = temp.newFolder().toPath()
        File(dir.toFile(), "service.json").writeText(
            """{"url":"http://127.0.0.1:5000","password":"pw","pid":42,"version":"2.5.1"}"""
        )

        val endpoint = ServiceLocator.readEndpoint(dir)

        assertNotNull(endpoint)
        assertEquals("http://127.0.0.1:5000", endpoint?.url)
        assertEquals("pw", endpoint?.password)
    }

    @Test
    fun `returns null when registration is missing or invalid`() {
        val dir = temp.newFolder().toPath()
        assertNull(ServiceLocator.readEndpoint(dir))

        File(dir.toFile(), "service.json").writeText("""{"url":"http://127.0.0.1:5000"}""")
        assertNull("password is required", ServiceLocator.readEndpoint(dir))
    }

    @Test
    fun `reports no service when registration file is missing`() {
        val dir = temp.newFolder().toPath()

        val outcome = ServiceLocator.resolve("/tmp/some-project", dir = dir)

        assertTrue(outcome is ServiceLocator.Outcome.Failed)
        assertEquals("OpenCode Desktop is not running", (outcome as ServiceLocator.Outcome.Failed).title)
    }

    @Test
    fun `state dir honours xdg state home`() {
        // 只断言路径形状：环境变量存在时以它为根，否则回落到 ~/.local/state/opencode
        val expectedRoot = System.getenv("XDG_STATE_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.local/state")
        assertEquals("$expectedRoot/opencode", ServiceLocator.stateDir().toString())
    }
}
