package com.shenyuanlaolarou.opencodewebui.terminal

import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.thisLogger
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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

    private data class CliResult(val exitCode: Int, val stdout: String)

    /** 后台读取进程流，避免子进程输出超过管道缓冲区时阻塞在写 stdout/stderr 导致 waitFor 超时。 */
    private fun runCli(
        executable: String,
        args: List<String>,
        workingDirectory: String,
        mergeError: Boolean = false,
    ): CliResult? {
        val process = ProcessBuilder(listOf(executable) + args)
            .directory(File(workingDirectory))
            .redirectErrorStream(mergeError)
            .start()
        val stdout = StringBuilder()
        val stdoutReader = thread(isDaemon = true, name = "opencode-cli-stdout") {
            runCatching { process.inputStream.bufferedReader().use { it.readText() } }
                .getOrNull()?.let { synchronized(stdout) { stdout.append(it) } }
        }
        val stderrReader = if (mergeError) {
            null
        } else {
            thread(isDaemon = true, name = "opencode-cli-stderr") {
                runCatching { process.errorStream.bufferedReader().use { it.readText() } }
            }
        }
        val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return null
        }
        stdoutReader.join()
        stderrReader?.join()
        return CliResult(process.exitValue(), stdout.toString())
    }

    /** 拉取会话列表；CLI 不可用/超时/失败返回 null（与成功但列表为空区分）。 */
    fun allSessions(workingDirectory: String, executable: String?): List<OpenCodeSession>? {
        val exe = executable?.takeIf { it.isNotBlank() } ?: "opencode"
        return try {
            val result = runCli(
                exe,
                listOf("session", "list", "-n", MAX_SESSIONS.toString(), "--format", "json"),
                workingDirectory,
            )
            if (result == null) {
                thisLogger().debug("[OpenCodeSessions] session list timed out")
                return null
            }
            if (result.exitCode != 0) {
                thisLogger().debug("[OpenCodeSessions] session list exited with ${result.exitCode}")
                return null
            }
            val sessions = parseSessions(result.stdout)
            thisLogger().debug("[OpenCodeSessions] loaded ${sessions.size} session(s) for '$workingDirectory'")
            sessions
        } catch (e: Exception) {
            thisLogger().debug("[OpenCodeSessions] session list failed: ${e.message}")
            null
        }
    }

    /** 用 CLI 删除一个会话（`opencode session delete <id>`）；成功返回 true。 */
    fun deleteSession(workingDirectory: String, executable: String?, sessionId: String): Boolean {
        val exe = executable?.takeIf { it.isNotBlank() } ?: "opencode"
        return try {
            val result = runCli(exe, listOf("session", "delete", sessionId), workingDirectory, mergeError = true)
            if (result == null) {
                thisLogger().warn("[OpenCodeSessions] delete session timed out: $sessionId")
                return false
            }
            val ok = result.exitCode == 0
            if (ok) {
                thisLogger().info("[OpenCodeSessions] deleted session $sessionId")
            } else {
                thisLogger().warn("[OpenCodeSessions] delete session $sessionId failed (${result.exitCode}): ${result.stdout.take(200)}")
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
