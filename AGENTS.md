# AGENTS.md

IntelliJ Platform 插件（Kotlin）：把 **opencode 自己的 Web UI** 用 JCEF 嵌进 IDE 右侧工具窗口。

插件是 **opencode background service 的纯客户端**——不启动、不停止、不重启服务，只负责"找到它 + 登录进去 + 把界面显示出来"。

## 项目级元文档

| 文档                         | 关注                                 | 何时读                                              |
| ---------------------------- | ------------------------------------ | --------------------------------------------------- |
| **[AGENTS.md](./AGENTS.md)** | 怎么开发（流程规则、强制约束、踩坑） | **第一份必读** — 任何任务开始前                     |
| **[SPEC.md](./SPEC.md)**     | 必须满足什么（行为契约、红线、安全） | 改行为 / 改认证 / Code Review 前                    |
| **[DESIGN.md](./DESIGN.md)** | 怎么实现（架构、关键决策、为什么）   | 改架构 / 排查 JCEF、服务发现、认证问题时            |

## STACK

- Gradle 9.3.1 · JDK 21 · Kotlin 2.3.20 · IntelliJ Platform Gradle Plugin **2.20.1**
- 目标平台：**2026.3**（`pluginSinceBuild=263`，`pluginUntilBuild` 留空）
- 运行依赖：**只有 Gson 2.10.1**（读 `service.json` 与 `/api/session` 响应）
- JCEF：2026.3 起是 **bundled plugin** `com.intellij.modules.jcef`，必须
  同时在 `gradle.properties` 的 `platformBundledPlugins` 与 `plugin.xml` 的 `<depends>` 里声明
- 测试依赖：JUnit 4.13.2、opentest4j 1.3.0（纯 JUnit，不起 IDE 沙箱）
- 版本号在 `gradle.properties` 的 `pluginVersion`（当前 `3.0.0`，v1 逻辑整体删除 → 主版本跳）
- `CHANGELOG.md` 由 `org.jetbrains.changelog` 插件（`patchChangelog`）管理版本段落结构

## STRUCTURE

源码根：`src/main/kotlin/com/shenyuanlaolarou/opencodewebui/`

| 目录         | 文件                                                         | 职责                                                     |
| ------------ | ------------------------------------------------------------ | -------------------------------------------------------- |
| `service/`   | `ServiceEndpoint.kt` / `ServiceLocator.kt`                    | 读注册文件、查项目会话（即探活）、拼带 `?auth_token=` 的入口/深链接 |
| `utils/`     | `HttpHelper.kt` / `OpenCodeApi.kt` / `OpenCodeApiResult.kt` / `IdeaVimIntegration.kt` | 极薄 HTTP 层 + v2 API（只查 `/api/session`）+ Copy as Prompt 的选区读取 |
| `toolWindow/` | `MyToolWindow.kt` / `MyToolWindowFactory.kt` / `WebUiBrowser.kt` / `EmacsKeyHandler.kt` / `JcefKeyboardInterceptor.kt` / `IdeShortcutBridge.kt` | 工具窗口（纯 JCEF 容器 + 自动核对/重连）、JCEF 宿主的认证与导航、键盘映射与 IDE 快捷键桥接 |
| `actions/`   | `CopyAsPromptAction.kt` / `OpenToolWindowAction.kt`            | Copy as Prompt；打开工具窗口的 Action（**不绑默认键位**） |
| 根           | `OpenCodeConstants.kt`                                       | 超时/轮询/路径常量（**没有任何端口常量**）               |

测试根：`src/test/kotlin/.../`

| 测试                      | 覆盖                                                     |
| ------------------------- | -------------------------------------------------------- |
| `service/ServiceEndpointTest.kt` | 注册文件解析、Basic 头、`?auth_token=` 拼装、会话深链接（`/server/<base64url>/session/<id>`）、密码不泄漏 |

| `service/ServiceLocatorTest.kt`  | 候选文件优先级、半成品注册文件跳过、状态目录形状 |
| `service/LiveServiceSmokeTest.kt` | **真实服务冒烟**（本机没有运行中的 opencode 时自动跳过）：读注册文件 → 按项目查会话 → `?auth_token=` 再验一次 |
| `utils/OpenCodeApiTest.kt`       | `/api/session` 解析（空数组=项目没会话）、缺字段、错误不抛异常、查询串形状 |
| `toolWindow/EmacsKeyHandlerTest.kt` | Emacs 映射、`Ctrl+W` 删除单词、install/uninstall 与 focus 路由 |

## WHERE TO LOOK

| 想做的事                                 | 改哪里                                                                |
| ---------------------------------------- | --------------------------------------------------------------------- |
| 服务怎么找到（注册文件/多通道/探活）     | `service/ServiceLocator.kt`                                           |
| 服务地址/密码怎么解析、怎么拼 Basic 头   | `service/ServiceEndpoint.kt`                                          |
| 内嵌 UI 怎么登录                         | `service/ServiceEndpoint.kt`（`webUiUrl()`）+ `toolWindow/WebUiBrowser.kt` |
| 工具窗口（JCEF 容器、自动重连、错误提示） | `toolWindow/MyToolWindow.kt`                                          |
| JCEF 生命周期、外部链接跳转              | `toolWindow/WebUiBrowser.kt`                                          |
| 键盘：ESC 交给页面、Emacs 键 / Ctrl+W    | `toolWindow/JcefKeyboardInterceptor.kt` + `toolWindow/EmacsKeyHandler.kt` |
| `Cmd+,` 交回 IDEA（设置）               | `toolWindow/IdeShortcutBridge.kt`                                     |
| 打开工具窗口的 Action（用户自绑快捷键）  | `actions/OpenToolWindowAction.kt` + `plugin.xml`                      |
| 调 opencode API（新增端点）              | `utils/OpenCodeApi.kt` + `utils/HttpHelper.kt`                        |
| 常量（超时、轮询间隔）                   | `OpenCodeConstants.kt`                                                |
| 工具窗口注册/图标/文案                   | `src/main/resources/META-INF/plugin.xml`                              |

## HARD RULES

- **禁止任何服务生命周期操作**：不 `opencode service start/stop/restart`、不 `opencode serve`、
  不杀 `opencode` 进程、不在 IDE 退出时"顺手关服务"。服务归 opencode desktop。
- **禁止硬编码端口/地址**：只从注册文件读（`$XDG_STATE_HOME/opencode/service.json`）；
  `opencode service set port` 会换端口，写死必然失效
- **禁止使用 v1 端点**：`/global/health`、`/session`、`/event` 全部不用（v2 上是兼容层，
  字段语义已变）。只用 `/api/…`
- **禁止把密码写进日志/异常/toString**：`ServiceEndpoint.toString()` 已脱敏，照抄它
- **禁止静态全局可变状态**：`object` 里只能挂不可变 `val`
  - 唯一例外：`EmacsKeyHandler` 的 dispatcher 注册表（`ConcurrentHashMap<Component, Component>` +
    `AtomicBoolean`）。全局按键拦截需要"谁装了 dispatcher"这个跨实例状态，但集合本身线程安全、
    只有 install/uninstall 两个入口，且成对清理（dispose 时 uninstall）
- **禁止用 Regex 解析 JSON / HTTP 响应**：一律 Gson
- **Type 抑制**：禁止 `as Any` / 滥用 `!!`
- **日志**：用 `thisLogger().info/warn/error()`，前缀 `[类名]`
- **Git 提交/push**：AI 禁止自动 commit/push，必须用户显式调用
- **发布**：AI 禁止自动 `publishPlugin`，必须用户显式调用

## COMMANDS

```bash
./gradlew test                    # 纯 JUnit 单测（秒级）
./gradlew runIde                  # 起带插件的 IDE（验证 JCEF 嵌入/登录的唯一方式）
./gradlew buildPlugin             # 产物 build/distributions/opencode-web-<version>.zip
./gradlew verifyPlugin            # Plugin Verifier（下载目标 IDE，慢）
./gradlew check                   # 单测 + Kover + Qodana
./gradlew patchChangelog          # CHANGELOG 版本段落
```

**离线**：`--offline` 可用（平台产物已在 Gradle 缓存）。
**代理**：拉平台/依赖时需要 `https_proxy` / `http_proxy`（本机常用 `http://127.0.0.1:7897`）。

## TESTING

纯 JUnit 4，不继承 `BasePlatformTestCase`（本插件没有平台集成测试需求）。
`LiveServiceSmokeTest` 会真连本机服务（没有则自动 skip），用来锁住"服务端确实接受我们拼的
`?auth_token=`"；纯逻辑用固定向量测试，避免"拿同一段实现验证自己"。

## UNIQUE STYLES / 约定

- **认证只有一个入口**（见 `DESIGN.md §3`）：导航地址是
  `<baseUrl>/?auth_token=<urlencode(base64("opencode:"+password))>`（opencode 官方的
  `AUTH_TOKEN_QUERY`，服务端与 Web UI 双端都认）；`getAuthCredentials` 回 Basic 只是兜底
- **不写 cookie、不注 JS**：`JBCefCookieManager.setCookie` 在 CEF 未就绪时必然失败，实测不可靠
- **token 只从 `service.json` 派生**，不落盘；日志里只打 origin，不打完整 URL
- **查询项目会话就是探活**：一次
  `GET /api/session?limit=1&order=desc&directory=<项目>&location[directory]=<项目>` 同时回答
  "服务活着吗"与"该打开哪个会话"，不再单独调 `/api/info`
- **每个请求都带 `location[directory]`**：opencode 用
  `location[directory]` > `x-opencode-directory` 头 > `process.cwd()` 决定请求的 location，
  且解析时会 `project.resolve(..., { persist: true })`（会登记/取消归档项目）。不带就会落到
  服务进程的 cwd（家目录，UI 里叫 `yutao`），等于每次轮询都把它"复活"一次
- **没有项目上下文（欢迎页）时不查会话**：只用 `GET <baseUrl>/` 探活（页面骨架不认证、不解析
  location、不碰任何项目），然后打开根地址
- **打开即定位**：新建浏览器时若有会话就打开该会话的深链接
  （`/server/<base64url(url)>/session/<id>`），没有会话才打开根地址；
  之后不因"最新会话变了"抢用户正在看的页面
- **工具窗口没有任何状态条/按钮**：整块就是 Web UI；服务核对与重连由 5s 的自动 reconcile 完成
  （仅窗口存在期间跑）
- **服务地址变化（换端口）自动跟随**：reconcile 读到新 `url` 就重建浏览器并重新定位会话
- **已经显示着 Web UI 时服务掉线**：只记日志，不销毁页面、不自动重载；恢复后重载一次
- **工具窗口不自建会话列表**：会话列表就是 Web UI 自己，插件别重复实现
- **外部链接走系统浏览器**：`onBeforeBrowse` 拦住非服务源的 URL
- **键盘分工固定**（见 `DESIGN.md §4.2`）：
  - 归页面：`ESC`（从 IDE 手里抢回来）、opencode 自己的键位（`Cmd+K` 命令面板等）
  - 归页面但改写：`Ctrl+N/P/E/A/B/F` → 方向/行首行尾、`Ctrl+W` → 删除上一个单词（Emacs）
  - 归 IDEA：`Cmd+,`（Settings）。JCEF 有焦点时页面会吃掉它，用 `IdeShortcutBridge` 抢回来——
    按活动 keymap 找绑定 action 执行，找不到就兜底执行 `ShowSettings`
- **打开工具窗口的 Action 不绑默认快捷键**：`OpenToolWindowAction` 只为让用户在
  `Settings | Keymap` 里自己绑（v1 曾用 `Ctrl+\` / `Cmd+\`，已废弃）

## 注意事项（容易踩的坑）

- **2026.3 的 JCEF 是 bundled plugin**：不声明 `platformBundledPlugins = com.intellij.modules.jcef`
  时 `com.intellij.ui.jcef` / `org.cef` 全部 `Unresolved reference`
- **IntelliJ Platform Gradle Plugin 必须 ≥ 2.20**：2.14 解析 2026.3 的 module 描述符会报
  `Field 'name' is required for type ... ModuleDescriptor`
- **`/api/event` 是进程内事件总线**：这就是"必须连已有服务、不能另起一个"的根本原因
- **`/` 与 `/_assets/…` 不需要认证**，`/api/…` 才需要：所以"页面能打开"不代表"已登录"
- **web 文档里写 `/api/*` 会挂**：Kotlin 块注释可嵌套，注释里的 `/*` 会开新注释层，写成 `/api/…`
- **JCEF 没有 `onBeforeSendHeaders`，但有等价钩子**：`getResourceRequestHandler(…).onBeforeResourceLoad`
  拿到的 `CefRequest` 支持 `setHeaderByName` / `setHeaderMap`，**技术上可以逐请求注 Header**
  （别再说"JCEF 注不了头"）。本插件不用它，是因为 `?auth_token=` 更简单、零成本；而且注
  `x-opencode-directory` 也换不来"窗口只显示一个项目"——`x-opencode-directory` 只决定请求的默认
  location（opencode `packages/server/src/location.ts`），`session.list` 只认 `directory` 查询参数
- **`service-<channel>.json`**：dev/beta/local 通道不写 `service.json`，所以候选文件要一起扫
- **解析 location 会持久化项目**：`packages/core/src/location.ts` 的
  `project.resolve(directory, { persist: true })` 会创建/取消归档项目记录，所以"不带 directory 的
  请求"不是无害的——它会把服务 cwd 那个目录当成项目登记。插件因此永远带 `location[directory]`，
  无项目时只探 `/`
- **JCEF 有焦点时页面吃掉按键，IDE keymap 拿不到**：所以"IDE 专属键位"（如 `Cmd+,`）必须由插件
  用 `KeyEventDispatcher` 主动桥接（`IdeShortcutBridge`），指望 IDE 自己处理是不行的
- **`mod+k` 是 opencode 自己的命令面板**（`packages/app/src/shell/commands/command.tsx` 的
  `DEFAULT_PALETTE_KEYBIND = "mod+k,mod+shift+p"`）：不要再去拦截/抢这个键，否则命令面板直接失效
- **本机密码可能已轮换**：401 不是"服务没起"，别引导用户去重启 IDE
- **JCEF 的 cookie 方案不要回头试**：`setCookie` 的 Future 是"轮询直到 cookie 出现"，
  CEF 未就绪时报 `connection with cef_server wasn't established yet`，超时则抛 message 为 null 的异常；
  `?auth_token=` 没有这些问题

## REFERENCES

- 官方开发指南：https://plugins.jetbrains.com/docs/intellij/
- 本仓库：https://github.com/syllr/intellij-opencode-web
- opencode 源码（本机常见路径）：`/Users/yutao/IdeaProjects/opencode`
  - 服务发现：`packages/client/src/effect/service.ts`
  - 认证：`packages/server/src/auth.ts`
  - 桌面版注入 Basic：`packages/desktop/src/main/windows/security.ts`
