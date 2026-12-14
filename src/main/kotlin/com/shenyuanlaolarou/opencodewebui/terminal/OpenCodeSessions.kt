package com.shenyuanlaolarou.opencodewebui.terminal

import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.thisLogger
import java.io.File
import java.util.concurrent.TimeUnit

/** 一条 opencode 会话（`opencode session list --format json` 里的字段）。 */
internal data class OpenCodeSession(
    val id: String,
    val title: String,
    val updated: Long,
)

/**
 * 用 `opencode` CLI 自己查当前项目的全部会话：
 *
 * `opencode session list -n 100000 --format json`（在项目目录执行）
 *
 * - 服务发现/拉起后台服务由 CLI 自己负责，插件不做端口探测/不读 service.json
 * - CLI 默认只返回 100 条，显式传一个足够大的 `-n` 拿全部（按 `updated` 倒序，最新的在最前）
 * - 条目过多时由 UI 做按标题过滤，不做硬截断
 */
internal object OpenCodeSessions {

    /** CLI 要一个正整数上限；100000 足够覆盖实际使用，同时避免无意义的大数。 */
    internal const val MAX_SESSIONS = 100_000
    private const val TIMEOUT_SECONDS = 10L

    fun allSessions(workingDirectory: String, executable: String?): List<OpenCodeSession> {
        val exe = executable?.takeIf { it.isNotBlank() } ?: "opencode"
        return try {
            val process = ProcessBuilder(exe, "session", "list", "-n", MAX_SESSIONS.toString(), "--format", "json")
                .directory(File(workingDirectory))
                .redirectErrorStream(false)
                .start()
            val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                thisLogger().debug("[OpenCodeSessions] session list timed out")
                return emptyList()
            }
            if (process.exitValue() != 0) {
                process.errorStream.bufferedReader().use { it.readText() }
                thisLogger().debug("[OpenCodeSessions] session list exited with ${process.exitValue()}")
                return emptyList()
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val sessions = parseSessions(output)
            thisLogger().info("[OpenCodeSessions] loaded ${sessions.size} session(s) for '$workingDirectory'")
            sessions
        } catch (e: Exception) {
            thisLogger().debug("[OpenCodeSessions] session list failed: ${e.message}")
            emptyList()
        }
    }

    /** 用 CLI 删除一个会话（`opencode session delete <id>`）；成功返回 true。 */
    fun deleteSession(workingDirectory: String, executable: String?, sessionId: String): Boolean {
        val exe = executable?.takeIf { it.isNotBlank() } ?: "opencode"
        return try {
            val process = ProcessBuilder(exe, "session", "delete", sessionId)
                .directory(File(workingDirectory))
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                thisLogger().warn("[OpenCodeSessions] delete session timed out: $sessionId")
                return false
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val ok = process.exitValue() == 0
            if (ok) {
                thisLogger().info("[OpenCodeSessions] deleted session $sessionId")
            } else {
                thisLogger().warn("[OpenCodeSessions] delete session $sessionId failed (${process.exitValue()}): ${output.take(200)}")
            }
            ok
        } catch (e: Exception) {
            thisLogger().warn("[OpenCodeSessions] delete session $sessionId failed: ${e.message}", e)
            false
        }
    }

    /** 按标题/会话 ID 过滤（大小写不敏感）；空查询返回全部。 */
    internal fun filter(sessions: List<OpenCodeSession>, query: String): List<OpenCodeSession> {
        val q = query.trim()
        if (q.isEmpty()) return sessions
        return sessions.filter { it.title.contains(q, ignoreCase = true) || it.id.contains(q, ignoreCase = true) }
    }

    internal fun parseSessions(json: String): List<OpenCodeSession> {
        return runCatching {
            val root = JsonParser.parseString(json)
            if (!root.isJsonArray) return emptyList()
            root.asJsonArray.mapNotNull { element ->
                if (!element.isJsonObject) return@mapNotNull null
                val obj = element.asJsonObject
                val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                if (!id.startsWith("ses")) return@mapNotNull null
                val title = obj.get("title")?.takeIf { it.isJsonPrimitive }?.asString
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "(untitled)"
                val updated = obj.get("updated")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                OpenCodeSession(id = id, title = title, updated = updated)
            }.sortedByDescending { it.updated }.take(MAX_SESSIONS)
        }.getOrElse { emptyList() }
    }
}
