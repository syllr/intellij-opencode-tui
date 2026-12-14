package com.shenyuanlaolarou.opencodewebui.service

import com.intellij.openapi.diagnostic.thisLogger
import com.shenyuanlaolarou.opencodewebui.SERVICE_REGISTRATION_FILE
import com.shenyuanlaolarou.opencodewebui.utils.OpenCodeApi
import com.shenyuanlaolarou.opencodewebui.utils.OpenCodeApiResult
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 服务发现：读 `service.json` → 查一次本项目的会话。
 *
 * 插件是 opencode background service 的纯客户端：不启动、不停止、不重启服务。
 * TUI 交给 `opencode` CLI（它自己读同一个注册文件并连同一个服务），插件只负责回答
 * "服务在不在"和"这个项目最近的会话是哪个"。
 */
object ServiceLocator {

    /** 解析结果。 */
    sealed class Outcome {
        /**
         * 服务可用。
         *
         * @property latestSessionId 本项目最近更新的会话；`null` 表示该项目还没有会话
         */
        data class Ready(val endpoint: ServiceEndpoint, val latestSessionId: String?) : Outcome()

        /**
         * 服务不可用。
         *
         * @property title 一句话说明（展示成标题）
         * @property hint 可选的补充/操作指引（展示成次要文本）
         */
        data class Failed(val title: String, val hint: String? = null) : Outcome()
    }

    /**
     * 解析服务并查一次项目会话。会阻塞（一次本地回环请求，超时
     * [com.shenyuanlaolarou.opencodewebui.SERVICE_PROBE_TIMEOUT_MS]），调用方必须在后台线程。
     *
     * @param projectDirectory 当前 IDE 项目的绝对路径
     */
    fun resolve(projectDirectory: String, dir: Path = stateDir()): Outcome {
        val endpoint = readEndpoint(dir) ?: return noService()

        return when (val result = OpenCodeApi.latestSession(endpoint, projectDirectory)) {
            is OpenCodeApiResult.Success -> Outcome.Ready(endpoint, result.data)
            else -> failed(endpoint, result)
        }
    }

    private fun noService(): Outcome.Failed = Outcome.Failed(
        title = "OpenCode Desktop is not running",
        hint = "Start OpenCode Desktop, then try again.",
    )

    /** 把三种失败映射成给用户看的话术（成功分支不该走到这里）。 */
    private fun failed(endpoint: ServiceEndpoint, result: OpenCodeApiResult<*>): Outcome.Failed = when (result) {
        OpenCodeApiResult.Unauthorized -> Outcome.Failed(
            title = "OpenCode rejected the password",
            hint = "Restart OpenCode Desktop so it rewrites $SERVICE_REGISTRATION_FILE, then retry.",
        )
        OpenCodeApiResult.Unavailable -> Outcome.Failed(
            title = "OpenCode is not responding",
            hint = "Check that OpenCode Desktop is still running at ${endpoint.baseUrl}.",
        )
        is OpenCodeApiResult.Failure -> Outcome.Failed(
            title = "OpenCode returned an error (${result.code})",
            hint = result.message,
        )
        is OpenCodeApiResult.Success -> error("failed() must not be called with a successful result")
    }

    /** 服务状态目录：`$XDG_STATE_HOME/opencode`，缺省 `~/.local/state/opencode`。 */
    fun stateDir(): Path {
        val xdg = System.getenv("XDG_STATE_HOME")?.takeIf { it.isNotBlank() }
        val root = if (xdg != null) {
            Paths.get(xdg)
        } else {
            Paths.get(System.getProperty("user.home"), ".local", "state")
        }
        return root.resolve("opencode")
    }

    /** 读取稳定通道的注册文件（`service.json`）；不存在或内容非法返回 null。 */
    fun readEndpoint(dir: Path = stateDir()): ServiceEndpoint? =
        readRegistration(dir.resolve(SERVICE_REGISTRATION_FILE))

    /** 读取单个注册文件；不存在或内容非法返回 null。 */
    fun readRegistration(file: Path): ServiceEndpoint? {
        if (!Files.isRegularFile(file)) return null
        return runCatching {
            ServiceEndpoint.parse(Files.readString(file, StandardCharsets.UTF_8))
        }.getOrNull()
    }
}
