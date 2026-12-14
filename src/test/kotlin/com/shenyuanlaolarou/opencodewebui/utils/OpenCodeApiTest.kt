package com.shenyuanlaolarou.opencodewebui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `/api/session` 响应解析。形状取自 opencode v2.5.1 的真实响应：
 * `{"data":[{"id":"ses_…",…}],"cursor":{"previous":null,"next":null}}`
 */
class OpenCodeApiTest {

    @Test
    fun `parses latest session id from list response`() {
        val body = """
            {"data":[{"id":"ses_d8bd0cf96ffeJ3m3Wbg44061pJ","title":"查看文档",
                      "location":{"directory":"/Users/yutao/IdeaProjects/x"}}],
             "cursor":{"previous":null,"next":null}}
        """.trimIndent()

        val result = OpenCodeApi.parseLatestSession(body)

        assertTrue(result is OpenCodeApiResult.Success)
        assertEquals("ses_d8bd0cf96ffeJ3m3Wbg44061pJ", (result as OpenCodeApiResult.Success).data)
    }

    @Test
    fun `empty data means the project simply has no session yet`() {
        val result = OpenCodeApi.parseLatestSession("""{"data":[],"cursor":{"previous":null,"next":null}}""")

        assertTrue("empty list must not be an error", result is OpenCodeApiResult.Success)
        assertEquals(null, (result as OpenCodeApiResult.Success).data)
    }

    @Test
    fun `session query filters by directory and pins the request location`() {
        val query = OpenCodeApi.sessionQuery("/Users/yutao/IdeaProjects/x")

        val encoded = "%2FUsers%2Fyutao%2FIdeaProjects%2Fx"
        assertEquals("?limit=1&order=desc&directory=$encoded&location%5Bdirectory%5D=$encoded", query)
    }

    @Test
    fun `session query without a project names no directory at all`() {
        // 没有项目上下文时绝不能带 directory：opencode 会把请求的 location 解析成它自己的 cwd，
        // 并 persist 成项目（就是 UI 里那个家目录项目）。
        assertEquals("?limit=1&order=desc", OpenCodeApi.sessionQuery(null))
    }

    @Test
    fun `reports parse error instead of throwing`() {
        val result = OpenCodeApi.parseLatestSession("not json")

        assertTrue(result is OpenCodeApiResult.Failure)
        assertEquals(OpenCodeApiResult.CODE_PARSE_ERROR, (result as OpenCodeApiResult.Failure).code)
    }

    @Test
    fun `missing data array is a contract violation`() {
        val result = OpenCodeApi.parseLatestSession("""{"cursor":{}}""")

        assertTrue(result is OpenCodeApiResult.Failure)
    }
}
