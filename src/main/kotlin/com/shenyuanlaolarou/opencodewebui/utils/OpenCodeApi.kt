package com.shenyuanlaolarou.opencodewebui.utils

import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.thisLogger
import com.shenyuanlaolarou.opencodewebui.SERVICE_PROBE_TIMEOUT_MS
import com.shenyuanlaolarou.opencodewebui.service.ServiceEndpoint
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * opencode v2 API 的最小客户端：**只用一个查询**。
 *
 * 插件需要知道两件事——"服务还活着吗"和"这个项目最新的会话是哪个"。在 v2 里它们天然是
 * 同一个请求：`GET /api/session?directory=<项目目录>&limit=1&order=desc`。
 * 查得到说明服务活着，查不到（空数组）说明项目还没有会话，请求失败说明服务不可用。
 * 所以插件不再单独调 `/api/info` 探活，**查询即探活**。
 *
 * 只用 `/api/…`（v2 契约）；v1 的 `/global/health`、`/session`、`/event` 一律不用。
 * 认证：`Authorization: Basic base64("opencode:<password>")`。
 */
object OpenCodeApi {

    /** `location[directory]` 的 URL 编码形式（服务端按这个名字读查询参数）。 */
    private const val LOCATION_DIRECTORY = "location%5Bdirectory%5D"

    /**
     * 查询某个项目目录下**最近更新**的一条会话。
     *
     * @param directory 项目绝对路径；null 时不按目录过滤（返回全局最近一条）
     * @return `Success(sessionId)` / `Success(null)`（服务活着但该项目没有会话）/
     *         `Unauthorized`（密码被拒）/ `Unavailable`（连不上）/ `Failure`（接口报错）
     */
    fun latestSession(
        endpoint: ServiceEndpoint,
        directory: String?,
        timeoutMs: Int = SERVICE_PROBE_TIMEOUT_MS,
    ): OpenCodeApiResult<String?> {
        val headers = mapOf("Authorization" to endpoint.basicAuthorization(), "Accept" to "application/json")
        val response = HttpHelper.get("${endpoint.baseUrl}/api/session${sessionQuery(directory)}", headers, timeoutMs)
        return when (response) {
            is HttpHelper.Response.Ok -> parseLatestSession(response.body)
            is HttpHelper.Response.Failure -> OpenCodeApiResult.Failure(response.code, response.message)
            HttpHelper.Response.Unauthorized -> OpenCodeApiResult.Unauthorized
            HttpHelper.Response.Unreachable -> OpenCodeApiResult.Unavailable
        }
    }

    /**
     * 会话查询的查询串。带项目目录时**两个参数一起发**：
     *
     * - `directory=<项目>`：列表过滤，决定返回哪个项目的会话
     * - `location[directory]=<项目>`：这次请求的默认 location。opencode 的解析顺序是
     *   `location[directory]` > `x-opencode-directory` 头 > `process.cwd()`
     *   （`packages/server/src/location.ts`）；解析 location 会
     *   `project.resolve(directory, { persist: true })`，也就是**会登记/取消归档项目**。
     *   不带它就会落到服务进程的 cwd——通常是家目录（UI 里显示成 `yutao`），
     *   等于每 5s 把那个项目"复活"一次。
     */
    internal fun sessionQuery(directory: String?): String = buildString {
        append("?limit=1&order=desc")
        if (directory != null) {
            val encoded = URLEncoder.encode(directory, StandardCharsets.UTF_8.name())
            append("&directory=").append(encoded)
            append("&").append(LOCATION_DIRECTORY).append("=").append(encoded)
        }
    }

    /**
     * 只确认服务可达：`GET <baseUrl>/`。
     *
     * 页面骨架不需要认证，也**不解析 location**（不会触碰任何项目）。没有项目上下文时用它探活。
     */
    fun rootReachable(
        endpoint: ServiceEndpoint,
        timeoutMs: Int = SERVICE_PROBE_TIMEOUT_MS,
    ): OpenCodeApiResult<Unit> {
        return when (val response = HttpHelper.get("${endpoint.baseUrl}/", emptyMap(), timeoutMs)) {
            is HttpHelper.Response.Ok -> OpenCodeApiResult.Success(Unit)
            is HttpHelper.Response.Failure -> OpenCodeApiResult.Failure(response.code, response.message)
            HttpHelper.Response.Unauthorized -> OpenCodeApiResult.Unauthorized
            HttpHelper.Response.Unreachable -> OpenCodeApiResult.Unavailable
        }
    }

    /**
     * 解析 `GET /api/session` 的响应：`{"data":[{"id":"ses_…",…}],"cursor":{…}}`。
     *
     * 空 `data` 是合法结果（项目还没有会话），不是错误。
     */
    internal fun parseLatestSession(body: String): OpenCodeApiResult<String?> {
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val data = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return OpenCodeApiResult.Failure(OpenCodeApiResult.CODE_PARSE_ERROR, "response has no data array")
            val first = data.firstOrNull()
            if (first == null || first.isJsonNull) {
                OpenCodeApiResult.Success(null)
            } else {
                val id = first.asJsonObject.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                if (id.isNullOrBlank()) {
                    OpenCodeApiResult.Failure(OpenCodeApiResult.CODE_PARSE_ERROR, "session has no id")
                } else {
                    OpenCodeApiResult.Success(id)
                }
            }
        } catch (e: Exception) {
            thisLogger().warn("[OpenCodeApi] failed to parse /api/session: ${e.message}")
            OpenCodeApiResult.Failure(OpenCodeApiResult.CODE_PARSE_ERROR, e.message ?: "parse error")
        }
    }
}
