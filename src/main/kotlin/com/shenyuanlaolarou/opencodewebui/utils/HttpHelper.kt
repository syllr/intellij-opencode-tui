package com.shenyuanlaolarou.opencodewebui.utils

import com.intellij.openapi.diagnostic.thisLogger
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets

/**
 * 极薄的 HTTP 层：只做"带凭据的 GET"。
 *
 * 所有请求都指向 opencode 服务的 `/api/…`；鉴权要么是 Basic（插件自己调 API），
 * 要么是 Web UI 会话 cookie（校验 JCEF 里已有的登录态）。
 */
internal object HttpHelper {

    /** GET 的三种结局。 */
    sealed class Response {
        data class Ok(val body: String) : Response()

        /** 带状态码的失败（4xx/5xx，401 单独抽出来）。 */
        data class Failure(val code: Int, val message: String) : Response()

        /** 凭据被拒（401）。 */
        data object Unauthorized : Response()

        /** 连不上 / 超时 / DNS 失败。 */
        data object Unreachable : Response()
    }

    /**
     * 发 GET 请求。
     *
     * @param headers 额外请求头（`Authorization` / `Cookie` / `Accept`）
     */
    fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = DEFAULT_TIMEOUT_MS): Response {
        return try {
            val conn = URI.create(url).toURL().openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
            when (val code = conn.responseCode) {
                in 200..299 -> Response.Ok(conn.readBody())
                401 -> Response.Unauthorized
                else -> Response.Failure(code, conn.readBody().take(200))
            }
        } catch (_: IOException) {
            Response.Unreachable
        } catch (e: Exception) {
            thisLogger().warn("[HttpHelper] GET failed: ${e.message}")
            Response.Failure(-1, e.message ?: "Unknown error")
        }
    }

    private const val DEFAULT_TIMEOUT_MS = 8_000

    private fun HttpURLConnection.readBody(): String = try {
        inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
    }
}
