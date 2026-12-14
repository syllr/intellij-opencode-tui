package com.shenyuanlaolarou.opencodewebui.service

import com.shenyuanlaolarou.opencodewebui.utils.OpenCodeApi
import com.shenyuanlaolarou.opencodewebui.utils.OpenCodeApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 真实服务冒烟测试：**本机没有运行中的 opencode 时自动跳过**。
 *
 * 锁住插件真正依赖的两条事实（全部只读）：
 * 1. 注册文件能读出来
 * 2. 「查项目会话」这个请求能成功，并拿到最新会话（终端启动时用它拼 `--session`）
 */
class LiveServiceSmokeTest {

    private val projectDirectory = File("").absolutePath

    private fun liveEndpoint(): ServiceEndpoint? {
        val endpoint = ServiceLocator.readEndpoint() ?: return null
        return endpoint.takeIf { OpenCodeApi.latestSession(it, projectDirectory) !is OpenCodeApiResult.Unavailable }
    }

    @Test
    fun `discovers the running service and can list sessions`() {
        val endpoint = liveEndpoint()
        assumeTrue("no running opencode service, skipping live smoke test", endpoint != null)

        val result = OpenCodeApi.latestSession(endpoint!!, projectDirectory)

        assertTrue("session query must succeed against the live service: $result", result is OpenCodeApiResult.Success)
        assertTrue(
            "port must come from the registration file: ${endpoint.baseUrl}",
            java.net.URI.create(endpoint.baseUrl).port > 0,
        )
    }

    @Test
    fun `session query is scoped by project directory`() {
        val endpoint = liveEndpoint()
        assumeTrue("no running opencode service, skipping live smoke test", endpoint != null)

        val result = OpenCodeApi.latestSession(endpoint!!, "/tmp/definitely-not-an-opencode-project")

        assertTrue("unknown directory must still answer (empty list), not fail: $result", result is OpenCodeApiResult.Success)
        assertEquals(null, (result as OpenCodeApiResult.Success).data)
    }

    @Test
    fun `resolve reports the project's latest session`() {
        assumeTrue(
            "no running opencode service, skipping live smoke test",
            ServiceLocator.readEndpoint() != null,
        )

        val outcome = ServiceLocator.resolve(projectDirectory)

        assertTrue("resolve must be ready against the live service: $outcome", outcome is ServiceLocator.Outcome.Ready)
    }
}
