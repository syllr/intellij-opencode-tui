package com.shenyuanlaolarou.opencodewebui.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * [ServiceEndpoint] 的解析与 Basic 认证。
 *
 * 契约来源：opencode 注册文件 `service.json`（url + password 必需）。
 */
class ServiceEndpointTest {

    @Test
    fun `parses registration written by opencode`() {
        val json = """
            {
              "id": "f4750621-4ad4-4727-877d-62906e89c698",
              "version": "2.5.1",
              "url": "http://127.0.0.1:49374",
              "pid": 1277,
              "password": "cnLA8A8ANkvA4HgRmTTU1aH0aQwzpffy9VOrZ5o-w0k"
            }
        """.trimIndent()

        val endpoint = ServiceEndpoint.parse(json)

        assertEquals("http://127.0.0.1:49374", endpoint?.url)
        assertEquals("http://127.0.0.1:49374", endpoint?.baseUrl)
        assertEquals("cnLA8A8ANkvA4HgRmTTU1aH0aQwzpffy9VOrZ5o-w0k", endpoint?.password)
    }

    @Test
    fun `rejects registration without password or absolute url`() {
        assertNull(ServiceEndpoint.parse("""{"url":"http://127.0.0.1:49374"}"""))
        assertNull(ServiceEndpoint.parse("""{"password":"x"}"""))
        assertNull(ServiceEndpoint.parse("""{"url":"127.0.0.1:49374","password":"x"}"""))
        assertNull(ServiceEndpoint.parse("not json"))
    }

    @Test
    fun `builds basic authorization with fixed username`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")

        val expected = "Basic " + Base64.getEncoder().encodeToString("opencode:secret".toByteArray())
        assertEquals(expected, endpoint.basicAuthorization())
    }

    @Test
    fun `toString never leaks the password`() {
        val text = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "super-secret").toString()

        assertTrue("password must not appear in toString: $text", "super-secret" !in text)
        assertTrue(text.contains("redacted"))
    }
}
