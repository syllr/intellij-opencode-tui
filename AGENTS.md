# AGENTS.md

IntelliJ Platform 插件（Kotlin）：在 IDE 的 **Terminal 工具窗**里启动 OpenCode TUI（`opencode`），并直接续上当前项目最近的会话。

插件是 opencode background service 的**纯客户端**：不启动、不停止、不重启服务。**不内嵌 Web UI、不用 JCEF**（3.0.0 及以前是 JCEF 页面，4.0.0 起删除）。

**为什么必须连已有服务**：opencode v2 的 `/api/event`（SSE）是**进程内**事件总线，再起第二个 server 就会出现"会话列表一致、界面永不更新"。因此插件结构上不含任何 `ProcessBuilder`，也不传 `--standalone`。

## STACK

- Gradle 9.3.1 · JDK 21 · Kotlin 2.3.20 · IntelliJ Platform Gradle Plugin **2.20.1**
- 目标平台 **2026.3**（`pluginSinceBuild=263`）
- 依赖 bundled Terminal 插件 `org.jetbrains.plugins.terminal`（Reworked Terminal API + `terminalAgentProvider` 扩展点），
  必须同时在 `gradle.properties` 的 `platformBundledPlugins` 与 `plugin.xml` 的 `<depends>` 声明
- 运行依赖只有 Gson 2.10.1；测试依赖 JUnit 4 + opentest4j（纯 JUnit，不起 IDE 沙箱）
- 版本号在 `gradle.properties` 的 `pluginVersion`（当前 `4.0.0`）

## STRUCTURE

源码根 `src/main/kotlin/com/shenyuanlaolarou/opencodewebui/`：

| 目录 | 文件 | 职责 |
| --- | --- | --- |
| `service/` | `ServiceEndpoint` / `ServiceLocator` | 读 `service.json`、查项目最新会话（即探活） |
| `utils/` | `HttpHelper` / `OpenCodeApi` / `OpenCodeApiResult` | 极薄 HTTP 层；只查 `/api/session` |
| `terminal/` | `TerminalLauncher` / `OpenCodeTerminalAgent` | 启动 opencode TUI；注册 `terminalAgentProvider` |
| `toolWindow/` | `OpenCodeToolWindowFactory` | 右侧 OpenCodeWeb 工具窗：显示时才启动，内部承载 TUI 终端 tab |
| `actions/` | `OpenInTerminalAction` | Tools 菜单：打开 OpenCode 终端（**不绑默认键位**） |
| 根 | `OpenCodeConstants` | 注册文件名与超时常量（**没有端口常量**） |

测试在 `src/test/kotlin/.../`：注册文件解析、Basic 认证、会话查询解析、终端命令拼接，以及一个真机冒烟测试（本机没服务时自动 skip）。

## HARD RULES

- **禁止服务生命周期操作**：不 `opencode service start/stop/restart`、不 `opencode serve`、不杀 `opencode` 进程
- **禁止给 CLI 传 `--standalone`**：那会起私有 server，默认必须连后台服务
- **禁止硬编码端口/地址**：只从注册文件读（`$XDG_STATE_HOME/opencode/service.json`）
- **只用 `/api/…`**：`/global/health`、`/session`、`/event` 是 v1 契约，禁止使用
- **密码绝不进日志/异常/toString**：`ServiceEndpoint.toString()` 已脱敏
- **禁止静态全局可变状态**
- **JSON 一律走 Gson**，禁止 Regex/字符串切割
- **禁止 `as Any`、滥用 `!!`**；日志用 `thisLogger()`，前缀 `[类名]`
- **AI 禁止自动 commit/push/publish**，必须用户显式调用

## COMMANDS

```bash
./gradlew test          # 纯 JUnit（秒级）
./gradlew runIde        # 带插件的沙箱 IDE（验证终端 tab / terminalAgent 用）
./gradlew buildPlugin   # build/distributions/intellij-opencode-tui-<version>.zip
./gradlew check         # 单测（等价 test）
```

需要拉平台/依赖时走代理：`https_proxy=http://127.0.0.1:7897`。

## 约定（改动前必读）

- **不内嵌浏览器**：TUI 交给 Terminal 插件（`TerminalToolWindowTabsManager.createTabBuilder()`），不要重新引入 JCEF
- **工具窗口**：`OpenCodeWeb` 右侧工具窗里**直接就是终端 tab**（`createTabBuilder().contentManager(toolWindow.contentManager).requestFocus(false)`）；
  内容在项目打开时会创建，但**只有窗口真正显示时才**查服务并建终端，失败时显示提示、下次显示重试
- **终端命令**：非 Windows 用 `$SHELL -lc 'exec opencode [--session <id>]'`（登录 shell 才有 `~/.opencode/bin` 的 PATH）；
  Windows 用 `cmd.exe /c opencode …`。有会话续最新会话，没有就开新的
- **查询即探活**：`GET /api/session?limit=1&order=desc&directory=<项目>&location[directory]=<项目>`
  拿到本项目最新会话；**必须带 `location[directory]`**，否则请求会落到服务进程的 cwd（家目录）
  并 `project.resolve(..., {persist:true})` 把它登记成项目
- **服务未就绪只弹通知**：不替用户启动服务；没有项目上下文（`basePath == null`）时 action 不可用
- **终端 agent 注册**：`org.jetbrains.plugins.terminal.terminalAgentProvider` 返回 `TerminalAgent`
  （`agentKey=opencode`、`binaryName=opencode`、icon `/icons/ocw.svg`），Terminal 的"新建会话"下拉里就能看到 OpenCode
- **兼容性**：插件 id 保持 `com.shenyuanlaolarou.opencodewebui`（Marketplace 升级靠它，**永远不要改**）；显示名 `opencode-tui`，工具窗口 id `OpenCodeWeb` / 标题 `OpenCode`

## 踩坑

- **Reworked Terminal API 是 experimental**：只在 Terminal 工具窗可用，入口是 `TerminalToolWindowTabsManager`；
  `shellCommand` 传的是 argv 列表（我们传 `[shell, "-lc", "exec opencode …"]`）
- **GUI 启动的 IDE PATH 很短**：直接 `opencode` 可能找不到；用登录 shell `-lc` 解析 `~/.opencode/bin`
- **不要依赖 Air 插件的内部类**（`com.intellij.air.*` / `TerminalAgentResolver` 是 Air 自己的）：
  Air 的 `OpenCodeResolverTerminalAgent` 只实现了平台的 `TerminalAgent` 接口；平台公开扩展点是 `terminalAgentProvider`
- **`opencode` CLI 自己读 `service.json`**：插件不需要把地址/密码传给终端；插件只查一次"有没有服务 + 最新会话"
- **Kotlin 块注释可嵌套**：注释里写 `/api/*` 会开出新注释层，写成 `/api/…`

## REFERENCES

- 插件开发文档：https://plugins.jetbrains.com/docs/intellij/
- Embedded Terminal API：https://plugins.jetbrains.com/docs/intellij/embedded-terminal.html
- opencode 源码（本机）：`/Users/yutao/IdeaProjects/opencode`
  - 服务发现 `packages/client/src/effect/service.ts`；认证 `packages/server/src/auth.ts`
  - 请求 location `packages/server/src/location.ts`
