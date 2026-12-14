# AGENTS.md

IntelliJ Platform 插件（Kotlin）：把 **opencode 自己的 Web UI** 用 JCEF 嵌进 IDE 右侧工具窗口。

插件是 opencode background service 的**纯客户端**：不启动、不停止、不重启服务，只负责找到它、登进去、把界面显示出来。

**为什么必须连已有服务**：opencode v2 的 `/api/event`（SSE）是**进程内**事件总线，再起第二个 server
就会出现"会话列表一致、界面永不更新"。所以插件结构上不含任何 `ProcessBuilder`。

## STACK

- Gradle 9.3.1 · JDK 21 · Kotlin 2.3.20 · IntelliJ Platform Gradle Plugin **2.20.1**
- 目标平台 **2026.3**（`pluginSinceBuild=263`）；JCEF 是 bundled plugin，必须同时在
  `gradle.properties` 的 `platformBundledPlugins` 与 `plugin.xml` 的 `<depends>` 声明 `com.intellij.modules.jcef`
- 运行依赖只有 Gson 2.10.1；测试依赖 JUnit 4 + opentest4j（纯 JUnit，不起 IDE 沙箱）
- 版本号在 `gradle.properties` 的 `pluginVersion`（当前 `3.0.0`）

## STRUCTURE

源码根 `src/main/kotlin/com/shenyuanlaolarou/opencodewebui/`：

| 目录 | 文件 | 职责 |
| --- | --- | --- |
| `service/` | `ServiceEndpoint` / `ServiceLocator` | 读 `service.json`、查项目会话（即探活）、拼 `?auth_token=` 入口与深链接 |
| `utils/` | `HttpHelper` / `OpenCodeApi` / `OpenCodeApiResult` | 极薄 HTTP 层；只查 `/api/session` |
| `toolWindow/` | `MyToolWindow` / `MyToolWindowFactory` / `WebUiBrowser` / `BrowserContextMenu` / `EmacsKeyHandler` / `JcefKeyboardInterceptor` / `IdeShortcutBridge` | 工具窗口与 5s 核对、JCEF 宿主、右键菜单、键盘 |
| `actions/` | `OpenToolWindowAction` | 打开工具窗口（**不绑默认键位**） |
| 根 | `OpenCodeConstants` | 超时/轮询常量（**没有端口常量**） |

测试在 `src/test/kotlin/.../`：注册文件解析/深链接、会话查询解析、Emacs 映射、Settings 键判定，以及一个真机冒烟测试（本机没服务时自动 skip）。

## HARD RULES

- **禁止服务生命周期操作**：不 `opencode service start/stop/restart`、不 `opencode serve`、不杀 `opencode` 进程
- **禁止硬编码端口/地址**：只从注册文件读（`$XDG_STATE_HOME/opencode/service.json`）
- **只用 `/api/…`**：`/global/health`、`/session`、`/event` 是 v1 契约，禁止使用
- **密码绝不进日志/异常/toString**：`ServiceEndpoint.toString()` 已脱敏
- **禁止静态全局可变状态**（`object` 只挂不可变 `val`）。唯一例外：`EmacsKeyHandler` 的
  dispatcher 注册表（线程安全、install/uninstall 成对）
- **JSON 一律走 Gson**，禁止 Regex/字符串切割
- **禁止 `as Any`、滥用 `!!`**；日志用 `thisLogger()`，前缀 `[类名]`
- **AI 禁止自动 commit/push/publish**，必须用户显式调用

## COMMANDS

```bash
./gradlew test          # 纯 JUnit（秒级）
./gradlew runIde        # 带插件的沙箱 IDE（验证 JCEF 的唯一方式）
./gradlew buildPlugin   # build/distributions/intellij-opencode-web-<version>.zip
./gradlew check         # 单测（等价 test）
```

需要拉平台/依赖时走代理：`https_proxy=http://127.0.0.1:7897`。

## 约定（改动前必读）

- **认证只有一个入口**：`<baseUrl>/?auth_token=<urlencode(base64("opencode:"+password))>`。
  不写 cookie、不注 JS；`getAuthCredentials` 回 Basic 只是兜底
- **查询即探活**：`GET /api/session?limit=1&order=desc&directory=<项目>&location[directory]=<项目>`
  同时回答"服务活着吗"和"打开哪个会话"；**必须带 `location[directory]`**，否则请求会落到服务
  进程的 cwd（家目录）并 `project.resolve(..., {persist:true})` 把它登记成项目
- **没有项目上下文时只探根地址**（`GET /`），不查会话
- **打开即定位**：新建浏览器时打开项目最新会话的深链接
  （`/server/<base64url(url)>/session/<id>`），没有会话才开根地址；之后不抢用户导航
- **工具窗口没有任何状态条/按钮**：整块就是 Web UI，5s 自动核对；换端口自动重建浏览器
- **服务掉线**：连续两轮（≈10s）失败后销毁浏览器、显示占位提示（死页面的输入框已经不可用）；
  服务恢复后重建并回到最新会话
- **键盘分工**：`ESC` 归页面；`Ctrl+N/P/E/A/B/F/W` 走 Emacs 映射；`Cmd+,` 归 IDEA
  （`IdeShortcutBridge`）；**不拦 `Cmd+K`**（opencode 用它做命令面板）
- **右键菜单**：Reload / Back / Forward / Copy / 链接操作；不含任何服务操作
- **外部链接走系统浏览器**：`onBeforeBrowse` 拦截非服务源 URL

## 踩坑

- **2026.3 的 JCEF 是 bundled plugin**：漏声明时 `com.intellij.ui.jcef` / `org.cef` 全部 Unresolved
- **IntelliJ Platform Gradle Plugin 必须 ≥ 2.20**：2.14 解析 2026.3 的 module 描述符会失败
- **`/api/event` 是进程内事件总线**：这就是"必须连已有服务、不能另起一个"的根本原因
- **`/` 与 `/_assets/…` 不认证、`/api/…` 才认证**：页面能打开 ≠ 已登录
- **JCEF 有焦点时页面吃掉按键**：IDE 专属键位（`Cmd+,`）必须用 `KeyEventDispatcher` 桥接
- **JCEF 没有 `onBeforeSendHeaders`，但 `onBeforeResourceLoad` 里可改 Header**
  （`CefRequest.setHeaderByName`）；本插件不用它，注 `x-opencode-directory` 也换不来"窗口只显示一个项目"
- **Web UI 启动后会把 `?auth_token=` 从地址栏抹掉**（`clearAuthToken()`）：直接 `browser.reload()`
  会掉回 "Connect to a server"，刷新必须走 `WebUiBrowser.reload()`
  （内部用 `ServiceEndpoint.withAuthToken()` 把 token 补回当前地址）
- **cookie 方案不要回头试**：`setCookie` 在 CEF 未就绪时报 `connection with cef_server wasn't established yet`
- **`service-<channel>.json`**：dev/beta/local 通道不写 `service.json`，候选文件要一起扫
- **Kotlin 块注释可嵌套**：注释里写 `/api/*` 会开出新注释层，写成 `/api/…`

## REFERENCES

- 插件开发文档：https://plugins.jetbrains.com/docs/intellij/
- opencode 源码（本机）：`/Users/yutao/IdeaProjects/opencode`
  - 服务发现 `packages/client/src/effect/service.ts`；认证 `packages/server/src/auth.ts`
  - 请求 location `packages/server/src/location.ts`；Web UI 路由 `packages/app/src/shell/routes/session.ts`
