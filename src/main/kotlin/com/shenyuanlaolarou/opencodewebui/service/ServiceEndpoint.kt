package com.shenyuanlaolarou.opencodewebui.service

import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.thisLogger
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * opencode background service 的连接信息。
 *
 * 来源是 opencode 自己写的注册文件 `$XDG_STATE_HOME/opencode/service.json`（文件权限 0600）。
 *
 * **连接契约**：客户端只需要 `url` 和 `password` 两个字段；地址里的端口随
 * `opencode service set port` 变化，**永远不能写死**。
 *
 * @property url 服务根地址，例如 `http://127.0.0.1:49374`
 * @property password Basic 认证密码（用户名固定 `opencode`）
 */
data class ServiceEndpoint(
    val url: String,
    val password: String,
) {
    private val parsed: URI = URI.create(url.trimEnd('/'))

    /** 去掉结尾斜杠的根地址，用于拼 `/api/…`。 */
    val baseUrl: String = url.trimEnd('/')

    /** 服务主机。 */
    val host: String = parsed.host ?: LOOPBACK

    /** 服务端口；地址未显式写端口时按 scheme 取默认值。 */
    val port: Int = parsed.port.takeIf { it > 0 } ?: if (parsed.scheme.equals("https", true)) 443 else 80

    /** 回环地址判定：只有回环地址才允许把密码交给 JCEF 的认证回调。 */
    val isLoopback: Boolean
        get() = host == LOOPBACK || host == "localhost" || host == "::1" || host == "[::1]"

    /** `Authorization: Basic base64("opencode:<password>")`：opencode 只认这一种认证方式。 */
    fun basicAuthorization(): String = "Basic " + credentialsBase64()

    /**
     * opencode 的 `?auth_token=` 查询参数值（与 Basic 头里的 base64 完全相同）。
     *
     * 服务端在 `packages/server/src/middleware/authorization.ts` 里把它当凭据
     * （`AUTH_TOKEN_QUERY`）；Web UI 在 `packages/app/src/entry.tsx` 里读出来转成
     * `http.password`，之后自己发 Basic。插件用它把登录态"带进"内嵌页面。
     */
    fun authToken(): String = credentialsBase64()

    /**
     * Web UI 的服务器路由段（opencode `ServerConnection.key` 的 base64url 编码）。
     *
     * Web UI 的路由形如 `/server/<key>/session/<id>`，其中 `<key>` 就是服务器 URL 的
     * base64url（无 padding）编码（opencode `packages/app/src/shell/routes/session.ts`
     * + `packages/util/src/encode.ts#base64Encode`）。
     */
    fun serverKey(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(baseUrl.toByteArray(StandardCharsets.UTF_8))

    /** Web UI 根地址（带 `?auth_token=`）：`<baseUrl>/?auth_token=<token>`。 */
    fun webUiUrl(): String = withAuth("")

    /**
     * 指定会话的深链接：`<baseUrl>/server/<key>/session/<id>?auth_token=<token>`。
     *
     * @param sessionId opencode 的会话 id（`ses_…`）
     */
    fun sessionUrl(sessionId: String): String = withAuth("/server/${serverKey()}/session/$sessionId")

    /**
     * 给一个指向本服务的地址**重新补上** `?auth_token=`（已有的 token 会被替换）。
     *
     * 刷新时必须用它：opencode 的 Web UI 启动后会 `clearAuthToken()` 把 token 从地址栏抹掉，
     * 直接 `reload()` 那个地址就变成了"未登录"，回到 "Connect to a server" 页面。
     * 只接受**本服务**的地址：别的 host:port 或 `about:blank` 一律退回 [webUiUrl]，
     * 免得把密码带进第三方页面。
     */
    fun withAuthToken(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull()
        val isHttp = uri?.scheme.equals("http", true) || uri?.scheme.equals("https", true)
        if (uri == null || !isHttp || uri.rawAuthority != parsed.rawAuthority) return webUiUrl()
        val kept = uri.rawQuery
            ?.split('&')
            ?.filter { it.isNotEmpty() && it != AUTH_TOKEN_PARAM && !it.startsWith("$AUTH_TOKEN_PARAM=") }
            .orEmpty()
        val token = "$AUTH_TOKEN_PARAM=" + URLEncoder.encode(authToken(), StandardCharsets.UTF_8.name())
        val path = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
        return "${uri.scheme}://${uri.rawAuthority}$path?" + (kept + token).joinToString("&")
    }

    private fun withAuth(path: String): String {
        val token = URLEncoder.encode(authToken(), StandardCharsets.UTF_8.name())
        return "$baseUrl${path.ifEmpty { "/" }}?$AUTH_TOKEN_PARAM=$token"
    }

    private fun credentialsBase64(): String =
        Base64.getEncoder().encodeToString("$USERNAME:$password".toByteArray(StandardCharsets.UTF_8))

    /** 日志/异常里绝不出现密码。 */
    override fun toString(): String = "ServiceEndpoint(url=$url, password=<redacted>)"

    companion object {
        /** opencode 固定的 Basic 认证用户名。 */
        const val USERNAME = "opencode"

        private const val LOOPBACK = "127.0.0.1"

        /** 服务端与 Web UI 都认的查询参数名（`AUTH_TOKEN_QUERY`）。 */
        private const val AUTH_TOKEN_PARAM = "auth_token"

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
