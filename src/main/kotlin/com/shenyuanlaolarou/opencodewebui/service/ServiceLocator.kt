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
 * 服务发现：**读注册文件 → 查一次本项目的会话**。
 *
 * opencode v2 是 client/server 架构，一个 background service 独占
 * `~/.local/share/opencode/opencode.db`，TUI / 桌面版 / Web UI 都是它的客户端。
 * `/api/event`（SSE）是**进程内**事件总线，所以再起第二个 server 就会出现
 * "会话列表一致、界面不更新"的经典症状。插件因此是**纯客户端**：
 *
 * 1. 读 `$XDG_STATE_HOME/opencode/service*.json`（opencode 的唯一发现契约，含 url + password）
 * 2. **查一次本项目的会话**：
 *    `GET /api/session?limit=1&order=desc&directory=<项目>&location[directory]=<项目>`
 *    （`location[directory]` 让这次请求的 location 就是本项目，避免落到服务进程的 cwd）
 *    - 这一步同时就是探活：有响应说明服务活着，空数组说明项目还没会话
 *    - 拿到「本项目最近一条会话」用于打开时直接定位
 * 3. 失败按性质分三种：没注册文件、连不上、密码被拒（401）——分别给不同的用户提示
 *
 * **不做任何服务生命周期操作**：不 start、不 stop、不 restart、不 spawn `opencode serve`。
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
     * @param projectDirectory 当前 IDE 项目的绝对路径；null 表示没有项目上下文（欢迎页/默认项目），
     *                         此时只用 `GET /` 探活——不查会话，也就不会让服务把请求的 location
     *                         落到它自己的 cwd（家目录）上
     */
    fun resolve(projectDirectory: String?, dir: Path = stateDir()): Outcome {
        val endpoint = readAnyRegistration(dir) ?: return noService()

        if (projectDirectory == null) {
            // 没有项目上下文（欢迎页 / 默认项目）：**只**确认服务可达。
            // 绝不发「不带 directory 的 /api/session」——opencode 会把这次请求的 location 解析成
            // 服务进程的 cwd，并 `project.resolve(..., { persist: true })`，等于把家目录那个项目
            // （UI 里常见叫 `yutao`）重新登记一次。
            val result = OpenCodeApi.rootReachable(endpoint)
            return if (result is OpenCodeApiResult.Success) Outcome.Ready(endpoint, null) else failed(endpoint, result)
        }

        return when (val result = OpenCodeApi.latestSession(endpoint, projectDirectory)) {
            is OpenCodeApiResult.Success -> {
                // 每 5s 一轮核对，成功路径只在 debug 级别记录，避免刷满 idea.log
                thisLogger().debug(
                    "[ServiceLocator] ${endpoint.baseUrl} alive, latest session for '$projectDirectory' = ${result.data ?: "none"}"
                )
                Outcome.Ready(endpoint, result.data)
            }
            else -> failed(endpoint, result)
        }
    }

    private fun noService(): Outcome.Failed = Outcome.Failed(
        title = "OpenCode Desktop is not running",
        hint = "Start OpenCode Desktop and this window connects by itself.",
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

    /**
     * 候选注册文件：`service.json`（稳定通道）优先，其次是 `service-<channel>.json`
     * （dev / beta / local 等通道），按修改时间从新到旧。
     */
    fun registrationCandidates(dir: Path): List<Path> {
        val stable = dir.resolve(SERVICE_REGISTRATION_FILE)
        val channels = runCatching {
            Files.list(dir).use { stream ->
                stream.filter {
                    val name = it.fileName.toString()
                    name.startsWith("service-") && name.endsWith(".json")
                }
                    .sorted(compareByDescending { Files.getLastModifiedTime(it).toMillis() })
                    .toList()
            }
        }.getOrElse { emptyList() }
        return listOf(stable) + channels.filter { it != stable }
    }

    /** 读取单个注册文件；不存在或内容非法返回 null。 */
    fun readRegistration(file: Path): ServiceEndpoint? {
        if (!Files.isRegularFile(file)) return null
        return runCatching {
            ServiceEndpoint.parse(Files.readString(file, StandardCharsets.UTF_8))
        }.getOrNull()
    }

    /** 依次读取候选文件，返回第一个能解析出来的端点。 */
    fun readAnyRegistration(dir: Path = stateDir()): ServiceEndpoint? {
        for (candidate in registrationCandidates(dir)) {
            val endpoint = readRegistration(candidate)
            if (endpoint != null) return endpoint
        }
        return null
    }
}
