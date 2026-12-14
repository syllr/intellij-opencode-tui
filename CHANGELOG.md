<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# opencode-tui Changelog

## [Unreleased]

## [4.0.0] - 2026-12-14

### Changed

- **改为终端模式**：删除 JCEF 内嵌 Web UI 与右侧工具窗口；在 IDE 终端里运行 `opencode --session <id>` TUI。
  TUI 是纯文本渲染，流畅度与原生终端一致（JCEF OSR 在流式输出时明显掉帧）
- **右侧 OpenCodeWeb 工具窗口**：保留侧边栏图标，但里面不再是 Web UI，而是直接承载 OpenCode TUI 终端 tab；
  窗口第一次真正显示时才查服务并启动，服务没起只显示提示，不替用户启动服务
- **Tools | Open OpenCode in Terminal**（不绑默认键位）：读 `service.json` + 查一次项目最新会话，
  在 IDE Terminal 里新开 OpenCode tab 并续上该会话
- **注册 Terminal 的 `terminalAgentProvider`**：Terminal 工具窗"新建会话"下拉直接出现 OpenCode
  （与内置 Claude Code / Codex / Junie 同一机制）
- 插件只保留 `service.json` 读取 + `GET /api/session` 查询；连接与认证交给 `opencode` CLI 自己完成
- 版本号 3.0.0 → 4.0.0；依赖从 `com.intellij.modules.jcef` 换成 `org.jetbrains.plugins.terminal`
- 插件显示名 `opencode-web` → **`opencode-tui`**（插件 id `com.shenyuanlaolarou.opencodewebui` 保持不变，老用户可正常升级）；
  工具窗口标题改为 `OpenCode`

### Removed

- 工具窗口与 JCEF 宿主（`MyToolWindow` / `WebUiBrowser` / `BrowserContextMenu` / 键盘桥接 / `?auth_token=` 构造）
- 5s 服务核对、掉线占位、右键 Reload 补 token 等面向内嵌页面的逻辑

## [3.0.0] - 2026-12-14

### Changed

- **全量改造为 opencode v2 的纯客户端**：不再自起 server、不再管服务生命周期，只读取 opencode 写的注册文件（`$XDG_STATE_HOME/opencode/service.json`）并连接**同一个后台服务**。opencode v2 的 `/api/event` 是进程内事件总线，第二个 server 会导致"会话列表一致但界面不更新"，这是改造的根本原因
- **UI 就是 opencode 自己的 Web UI**：右侧工具窗口整块是 JCEF 内嵌页面，**没有状态条、没有按钮、没有自建会话列表**；服务核对、重连、地址（换端口）跟随都由 5s 的自动核对完成
- **打开即定位到项目会话**：`GET /api/session?limit=1&order=desc&directory=<项目>&location[directory]=<项目>` 一次请求同时完成探活与定位——有会话就打开
  `/server/<base64url(服务 url)>/session/<id>`，项目还没有会话时打开 Web UI 首页
- **认证改为 opencode 官方的 `?auth_token=`**：导航地址是 `<baseUrl>/?auth_token=<urlencode(base64("opencode:"+password))>`（服务端 `AUTH_TOKEN_QUERY` 与 Web UI 双向都认）；`getAuthCredentials` 回 Basic 仅作兜底。密码只从 `service.json` 派生，不落盘、不入日志
- 只使用 `/api/…`；v1 端点 `/global/health`、`/session`、`/event` 全部不用
- 目标平台提升到 **2026.3**（`pluginSinceBuild=263`）；2026.3 起 JCEF 是 bundled plugin，新增 `com.intellij.modules.jcef` 依赖
- **服务掉线后不再留死页面**：连续两轮（≈10s）探测不到服务就销毁浏览器、显示
  "OpenCode Desktop is not running" 占位提示（Web UI 断线后输入框会被它自己禁用，
  且服务重启后密码会变，旧页面救不回来）；服务回来自动重建并定位最新会话
- IntelliJ Platform Gradle Plugin 2.14.0 → 2.20.1（2.14 无法解析 2026.3 的 module 描述符）

### Added

- **恢复 JCEF 键盘行为**（v1 JCEF 时代验证过的两条）：`ESC` 交给页面（`JcefKeyboardInterceptor`），
  `Ctrl+N/P/E/A/B/F` → 方向/行首行尾、`Ctrl+W` → 删除上一个单词（`EmacsKeyHandler`，
  全局 `KeyEventDispatcher`，焦点在浏览器内才生效）。**不拦 `Cmd+K`**——opencode v2 自己把
  `mod+k` 绑成命令面板
- **`Cmd+,` 交回 IDEA**：JCEF 有焦点时页面会吃掉它，`IdeShortcutBridge` 按活动 keymap 找绑定
  action 并执行（找不到兜底 `ShowSettings`），所以工具窗口里按 `Cmd+,` 能打开 IDE 设置
- **`Open OpenCode Web UI` Action**：打开/聚焦工具窗口，**不绑默认快捷键**，由用户在
  `Settings | Keymap` 自己绑（v1 的 `Ctrl+\` / `Cmd+\` 已废弃，避免抢键）
- **右键菜单**（`BrowserContextMenu`）：Reload / Back / Forward / Copy（有选区才可点）/
  Open Link in Browser / Copy Link；先清空 CEF 自带菜单，避免 Print / Save page / View source。
  Reload 会先把 `?auth_token=` 补回当前地址再导航（Web UI 启动后会把它从地址栏抹掉，
  否则刷新会掉回 "Connect to a server"）

### Removed

- 自启 `opencode serve`（`OpenCodeServerManager` / `ServerProcessLauncher` / `ProcessTreeKillStrategy` / `DisposeDispatcher`）与 IDE 退出时停服务的行为
- Edge `--app` 启动器与 Edge 扩展注入（`OpenCodeBrowserLauncher` / `EdgeBootstrapExtension` / `edge-extension/` 资源，含 2.0.x 的通知预置 background service worker）
- v1 SSE 消费与文件刷新链路（`OpenCodeSSEConsumer` / `SSEEventParser` / `FullRefreshCoordinator` / `BashCommandHandler` / `SSEConsumerFactory`）
- Swing Dashboard 的会话列表与 Stop/Restart 按钮、CLI 路径配置（`CliPathDialog` / `OpenCodeCliPathConfig`）
- 运行时依赖 okhttp-eventsource、caffeine（现仅保留 Gson）
- **Copy as Prompt 动作**（`CopyAsPromptAction` / `IdeaVimIntegration`）：该功能已独立成另一个插件，
  本插件只做"内嵌 opencode Web UI"
- `codecov.yml`（仓库没有 CI 在用）、`qodana.yml` + Qodana / Kover 插件（`check` 回归纯单测）
- 过期的调研/参考文件：`research/`、`references/`、模板残留的 `EULA.txt` / `PRIVACY_POLICY.txt`

## [2.0.1] - 2026-07-18

### Changed

- **浏览器切换为 Microsoft Edge**:`OpenCodeBrowserLauncher` 移除 Google Chrome / Brave Browser fallback,只支持 Edge。`pickBrowser()` 检查 `/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge`;`launch()` 用 `open -na "Microsoft Edge" --args --app=<url> [--load-extension=<extDir>]`。**原因**:Chrome 150+ stable 静默忽略 `--load-extension=` flag(实测 `WARNING:chrome/browser/extensions/extension_service.cc:420] --load-extension is not allowed in Google Chrome, ignoring`),导致 plugin 端 Chrome extension 注入失效;Edge 150+ 接受该 flag 且对 unpacked extension 兼容性更好
- **Edge 未安装处理**:新增 `OpenCodeBrowserLauncher.checkEdgeInstalled()` — 在 `MyToolWindow.launchEdgeForSession()` 点击 sessions 列表行时调用;未安装时弹 `Messages.showErrorDialog` 提示下载 `https://www.microsoft.com/edge`,不 throw 不 crash
- **Dashboard UI 微调**:移除"Open in Edge"按钮(v2.0.1 有),改为"点击 sessions 列表行直接 Edge 打开"——更符合 web app 原生交互模式

## [2.0.0] - 2026-07-14

### Changed

- **架构大改:丢掉 JCEF 浏览器**(`BrowserPanel` / `JcefJsInjector` / `ResizeObserverThrottler` / `LinkContextMenuHandler` / `JcefKeyboardInterceptor` / `EmacsKeyHandler` 整删)。OpenCode Web UI 改在外部 **Chrome --app 模式 + 日常 profile 复用**(无 `--user-data-dir`,防止 localStorage 缓存丢失),通过 `OpenCodeBrowserLauncher` 启动
- **Dashboard 模式**:`MyToolWindow` 重写为纯 Swing 6 区面板(server 状态 / 项目路径 / 端口+SSE 健康 / 4 控制按钮 / sessions 列表 / +New Session),不再持有 JCEF 控件
- **in-IDE 通知 UI 砍掉**:`OpenCodeNotificationService.send()` 改为 no-op(Chrome --app 由 OpenCode Web UI 自带通知接管)
- **Plugin 自启 opencode server**(M0-T1 修 cwd = `project.basePath`;M2-T1 health gate 验证 `directory` 字段;端口冲突自动升级 12397-12400)
- **合并 `AddToPromptAction` 进 `CopyAsPromptAction`**(M1-T5),共享 `Toolkit.getDefaultToolkit().systemClipboard` 路径

### Added

- `OpenCodeBrowserLauncher`(`toolWindow/`):Chrome --app + 日常 profile 启动器。macOS-only。探测 Google Chrome > Edge > Brave,回退到 `ProcessBuilder --app` 路径
- 6 个新单测:`MyToolWindowTest` / `MyToolWindowFactoryTest` / `OpenCodeBrowserLauncherTest` / `ServerProcessLauncherTest` / `OpenCodeApiHealthDirectoryTest` / `CopyAsPromptMergeTest`

- **右键菜单**（`BrowserContextMenu`）：Reload / Back / Forward / Copy（有选区才可点）/
  Open Link in Browser / Copy Link；先清空 CEF 自带菜单，避免 Print / Save page / View source。
  Reload 会先把 `?auth_token=` 补回当前地址再导航（Web UI 启动后会把它从地址栏抹掉，
  否则刷新会掉回 "Connect to a server"）

### Removed

- 6 个 JCEF 源文件 + 6 个相关测试 + 2 个偏离方案文件(`OpenInBrowserAction` / `CleanBrowserLauncher`,违反 `--user-data-dir` 硬约束)

## [1.0.0] - 2026-02-26

### Added

- Initial scaffold created from [IntelliJ Platform Plugin Template](https://github.com/JetBrains/intellij-platform-plugin-template)

[Unreleased]: https://github.com/syllr/intellij-opencode-web/compare/2.0.1...HEAD
[2.0.1]: https://github.com/syllr/intellij-opencode-web/compare/2.0.0...2.0.1
[2.0.0]: https://github.com/syllr/intellij-opencode-web/compare/1.0.0...2.0.0
[1.0.0]: https://github.com/syllr/intellij-opencode-web/commits/1.0.0
