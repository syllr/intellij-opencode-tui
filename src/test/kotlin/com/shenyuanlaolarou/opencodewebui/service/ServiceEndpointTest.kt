package com.shenyuanlaolarou.opencodewebui.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * [ServiceEndpoint] 的解析与派生逻辑。
 *
 * 契约来源：opencode 注册文件 `service.json`（url + password 必需）与
 * `packages/server/src/auth.ts`（Basic 用户名固定 `opencode`、cookie 名带端口）。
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
        assertEquals("cnLA8A8ANkvA4HgRmTTU1aH0aQwzpffy9VOrZ5o-w0k", endpoint?.password)
        assertEquals("127.0.0.1", endpoint?.host)
        assertEquals(49374, endpoint?.port)
        assertTrue(endpoint?.isLoopback == true)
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
    fun `web ui url carries the auth token and nothing else`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374/", password = "secret")

        val url = endpoint.webUiUrl()

        assertTrue("must target the service root: $url", url.startsWith("http://127.0.0.1:49374/?auth_token="))
        // token 必须能解码回 opencode:<password>（服务端与 Web UI 都按这个格式解析）
        val token = java.net.URLDecoder.decode(url.substringAfter("auth_token="), StandardCharsets.UTF_8)
        assertEquals("opencode:secret", String(Base64.getDecoder().decode(token), StandardCharsets.UTF_8))
    }

    @Test
    fun `auth token equals the credentials inside the Basic header`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")

        assertEquals(endpoint.basicAuthorization().removePrefix("Basic "), endpoint.authToken())
    }

    @Test
    fun `auth token is url encoded so reserved characters survive`() {
        // 制造 base64 里的 `+` `/` `=`
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "\u00ff\u00ff\u00fe")

        val url = endpoint.webUiUrl()

        assertTrue("reserved base64 characters must be percent-encoded: $url", '+' !in url.substringAfter("auth_token="))
        assertTrue('/' !in url.substringAfter("auth_token="))
    }

    @Test
    fun `session deep link uses base64url server key like the web ui router`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")

        val url = endpoint.sessionUrl("ses_d8bd0cf96ffeJ3m3Wbg44061pJ")

        // 与 opencode `packages/app/src/shell/routes/session.ts` 的
        // `/server/${base64Encode(conn.http.url)}/session/${id}` 完全一致
        assertEquals(
            "http://127.0.0.1:49374/server/aHR0cDovLzEyNy4wLjAuMTo0OTM3NA/session/ses_d8bd0cf96ffeJ3m3Wbg44061pJ" +
                "?auth_token=" + endpoint.authToken().let { java.net.URLEncoder.encode(it, StandardCharsets.UTF_8.name()) },
            url,
        )
    }

    @Test
    fun `re-auth keeps the current deep link and appends a fresh token`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")
        val current = "http://127.0.0.1:49374/server/aHR0cDovLzEyNy4wLjAuMTo0OTM3NA/session/ses_abc"

        val url = endpoint.withAuthToken(current)

        val token = java.net.URLEncoder.encode(endpoint.authToken(), StandardCharsets.UTF_8.name())
        assertEquals("$current?auth_token=$token", url)
    }

    @Test
    fun `re-auth replaces a stale token and keeps other query params`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")

        val url = endpoint.withAuthToken("http://127.0.0.1:49374/server/k/session/ses_1?foo=bar&auth_token=old")

        val token = java.net.URLEncoder.encode(endpoint.authToken(), StandardCharsets.UTF_8.name())
        assertEquals("http://127.0.0.1:49374/server/k/session/ses_1?foo=bar&auth_token=$token", url)
    }

    @Test
    fun `re-auth never hands the token to another host`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")

        // 别的端口、别的主机、非 http 地址：一律退回本服务的根地址
        assertEquals(endpoint.webUiUrl(), endpoint.withAuthToken("http://127.0.0.1:9999/x"))
        assertEquals(endpoint.webUiUrl(), endpoint.withAuthToken("https://example.com/x"))
        assertEquals(endpoint.webUiUrl(), endpoint.withAuthToken("about:blank"))
    }

    @Test
    fun `server key is base64url without padding`() {
        val key = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "x").serverKey()

        assertEquals("aHR0cDovLzEyNy4wLjAuMTo0OTM3NA", key)
        assertTrue("url-safe only: $key", key.none { it == '+' || it == '/' || it == '=' })
    }

    @Test
    fun `server key is the base64url of the service url without padding`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "x")

        // 与 opencode `packages/util/src/encode.ts#base64Encode` 一致
        assertEquals("aHR0cDovLzEyNy4wLjAuMTo0OTM3NA", endpoint.serverKey())
    }

    @Test
    fun `session deep link points at the route opencode web ui parses`() {
        val endpoint = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "secret")

        val url = endpoint.sessionUrl("ses_abc")

        assertTrue(
            "must be /server/<key>/session/<id>: $url",
            url.startsWith("http://127.0.0.1:49374/server/aHR0cDovLzEyNy4wLjAuMTo0OTM3NA/session/ses_abc?"),
        )
        assertTrue("deep link must carry the auth token: $url", url.contains("auth_token="))
    }

    @Test
    fun `toString never leaks the password`() {
        val text = ServiceEndpoint(url = "http://127.0.0.1:49374", password = "super-secret").toString()

        assertTrue("password must not appear in toString: $text", "super-secret" !in text)
        assertTrue(text.contains("redacted"))
    }

    @Test
    fun `port falls back to scheme default when omitted`() {
        assertEquals(80, ServiceEndpoint(url = "http://127.0.0.1", password = "x").port)
        assertEquals(443, ServiceEndpoint(url = "https://example.com", password = "x").port)
    }
}
