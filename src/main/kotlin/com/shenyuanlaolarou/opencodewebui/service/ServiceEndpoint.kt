package com.shenyuanlaolarou.opencodewebui.service

import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.thisLogger
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * opencode background service 的连接信息。
 *
 * 来源是 opencode 自己写的注册文件 `$XDG_STATE_HOME/opencode/service.json`（文件权限 0600）。
 * 插件只拿它做两件事：调 `/api/session` 问"项目最新会话是哪个"，以及确认服务活着。
 * 剩下的连接工作（TUI、认证）由 `opencode` CLI 自己读同一个文件完成。
 *
 * @property url 服务根地址，例如 `http://127.0.0.1:49374`
 * @property password Basic 认证密码（用户名固定 `opencode`）
 */
data class ServiceEndpoint(
    val url: String,
    val password: String,
) {
    /** 去掉结尾斜杠的根地址，用于拼 `/api/…`。 */
    val baseUrl: String = url.trimEnd('/')

    /** `Authorization: Basic base64("opencode:<password>")`：opencode 只认这一种认证方式。 */
    fun basicAuthorization(): String =
        "Basic " + Base64.getEncoder().encodeToString("$USERNAME:$password".toByteArray(StandardCharsets.UTF_8))

    /** 日志/异常里绝不出现密码。 */
    override fun toString(): String = "ServiceEndpoint(url=$url, password=<redacted>)"

    companion object {
        /** opencode 固定的 Basic 认证用户名。 */
        const val USERNAME = "opencode"

        /**
         * 解析注册文件内容；字段缺失或非法返回 null（**不抛异常**）。
         *
         * 解析失败通常只是"文件正在被替换/内容不完整"，调用方按"服务未就绪"处理即可。
         */
        fun parse(json: String): ServiceEndpoint? {
            return try {
                val root = JsonParser.parseString(json)
                if (!root.isJsonObject) return null
                val obj = root.asJsonObject
                val url = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val password = obj.get("password")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (url.isEmpty() || password.isEmpty()) {
                    thisLogger().warn("[ServiceEndpoint] registration missing url/password")
                    return null
                }
                val uri = runCatching { URI.create(url) }.getOrNull()
                if (uri == null || uri.host.isNullOrBlank()) {
                    thisLogger().warn("[ServiceEndpoint] registration has non-absolute url: $url")
                    return null
                }
                ServiceEndpoint(url = url, password = password)
            } catch (e: Exception) {
                thisLogger().warn("[ServiceEndpoint] failed to parse registration: ${e.message}")
                null
            }
        }
    }
}
