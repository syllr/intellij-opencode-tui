package com.shenyuanlaolarou.opencodewebui.service

import com.shenyuanlaolarou.opencodewebui.SERVICE_PROBE_TIMEOUT_MS
import com.shenyuanlaolarou.opencodewebui.utils.HttpHelper
import com.shenyuanlaolarou.opencodewebui.utils.OpenCodeApi
import com.shenyuanlaolarou.opencodewebui.utils.OpenCodeApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * 真实服务冒烟测试：**本机没有运行中的 opencode 时自动跳过**。
 *
 * 锁住插件真正依赖的三条事实（全部只读）：
 * 1. 注册文件能读出来
 * 2. 「查项目会话」这个请求能成功（这就是插件的探活方式）
 *    以及根地址可达（没有项目上下文时的探活方式，不触碰任何项目）
 * 3. 服务端接受插件拼的 `?auth_token=`（Web UI 登录靠它）
 */
class LiveServiceSmokeTest {

    private fun liveEndpoint(): ServiceEndpoint? {
        val endpoint = ServiceLocator.readAnyRegistration() ?: return null
        return endpoint.takeIf { OpenCodeApi.rootReachable(it) !is OpenCodeApiResult.Unavailable }
    }

    @Test
    fun `discovers the running service and can list sessions`() {
        val endpoint = liveEndpoint()
        assumeTrue("no running opencode service, skipping live smoke test", endpoint != null)

        // 始终带一个真实项目目录：生产里也从不发「不带 directory」的查询
        val projectDirectory = File("").absolutePath
        val result = OpenCodeApi.latestSession(endpoint!!, projectDirectory)

        assertTrue("session query must succeed against the live service: $result", result is OpenCodeApiResult.Success)
        assertTrue("service must be reachable over loopback", endpoint.isLoopback)
        assertTrue("port must come from the registration file", endpoint.port > 0)
    }

    @Test
    fun `root probe works without touching any project`() {
        val endpoint = liveEndpoint()
        assumeTrue("no running opencode service, skipping live smoke test", endpoint != null)

        val result = OpenCodeApi.rootReachable(endpoint!!)

        assertTrue("root page must answer without credentials: $result", result is OpenCodeApiResult.Success)
    }

    @Test
    fun `no project context probes the root page instead of asking for sessions`() {
        assumeTrue(
            "no running opencode service, skipping live smoke test",
            ServiceLocator.readAnyRegistration() != null,
        )

        val outcome = ServiceLocator.resolve(null)

        assertTrue("welcome-screen probe must succeed against the live service: $outcome", outcome is ServiceLocator.Outcome.Ready)
        assertEquals(null, (outcome as ServiceLocator.Outcome.Ready).latestSessionId)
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
    fun `web ui auth token is accepted by the running service`() {
        val endpoint = liveEndpoint()
        assumeTrue("no running opencode service, skipping live smoke test", endpoint != null)

        val token = URLDecoder.decode(
            endpoint!!.webUiUrl().substringAfter("auth_token="),
            StandardCharsets.UTF_8,
        )
        assertEquals(
            "token must be base64 of opencode:<password>",
            "opencode:${endpoint.password}",
            String(Base64.getDecoder().decode(token), StandardCharsets.UTF_8),
        )

        val response = HttpHelper.get(
            "${endpoint.baseUrl}/api/session?limit=1&auth_token=$token",
            emptyMap(),
            SERVICE_PROBE_TIMEOUT_MS,
        )
        assertTrue("server rejected ?auth_token= credentials: $response", response is HttpHelper.Response.Ok)
    }
}
