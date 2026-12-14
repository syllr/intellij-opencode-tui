package com.shenyuanlaolarou.opencodewebui.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [ServiceLocator] 的发现逻辑：注册文件优先级、内容解析、缺失处理。
 *
 * 不触网：只验证"读文件"这一半；探活部分由 [ServiceLocator.resolve] 的返回值约定覆盖。
 */
class ServiceLocatorTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `service json comes before channel specific files`() {
        val dir = temp.newFolder().toPath()
        File(dir.toFile(), "service-dev.json").writeText("{}")
        File(dir.toFile(), "service.json").writeText("{}")

        val candidates = ServiceLocator.registrationCandidates(dir)

        assertEquals("service.json", candidates.first().fileName.toString())
        assertEquals(2, candidates.size)
    }

    @Test
    fun `channel files are discovered when stable file is missing`() {
        val dir = temp.newFolder().toPath()
        File(dir.toFile(), "service-dev.json").writeText("{}")
        File(dir.toFile(), "unrelated.json").writeText("{}")

        val candidates = ServiceLocator.registrationCandidates(dir)

        assertEquals(listOf("service.json", "service-dev.json"), candidates.map { it.fileName.toString() })
    }

    @Test
    fun `reads the first parsable registration`() {
        val dir = temp.newFolder().toPath()
        // service.json 存在但内容不完整（写了一半）→ 跳过，继续看通道文件
        File(dir.toFile(), "service.json").writeText("""{"url":"http://127.0.0.1:49374"}""")
        File(dir.toFile(), "service-dev.json").writeText(
            """{"url":"http://127.0.0.1:5000","password":"pw","pid":42,"version":"2.5.1"}"""
        )

        val endpoint = ServiceLocator.readAnyRegistration(dir)

        assertNotNull(endpoint)
        assertEquals(5000, endpoint?.port)
        assertEquals("pw", endpoint?.password)
    }

    @Test
    fun `returns null when no registration exists`() {
        val dir = temp.newFolder().toPath()

        assertNull(ServiceLocator.readAnyRegistration(dir))
    }

    @Test
    fun `state dir honours xdg state home`() {
        // 只断言路径形状：环境变量存在时以它为根，否则回落到 ~/.local/state/opencode
        val expectedRoot = System.getenv("XDG_STATE_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.local/state")
        assertEquals("$expectedRoot/opencode", ServiceLocator.stateDir().toString())
    }
}
