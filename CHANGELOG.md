<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# opencode-tui Changelog

## [Unreleased]

## [2.0.15] - 2026-12-31

### Changed

- 会话列表改为按需刷新，共用项目级 `OpenCodeSessionsStore` 一份内存数据：Sessions 列表页在前台时立刻刷新一次并每 3 秒定时刷新，离开前台停止；打开 Add Note for Agent 弹窗立即用缓存展示并后台刷新更新目标列表；打开终端/发送 New session 直接使用当前缓存快照不等待刷新；选中的 New session 终端 tab 尚未绑定会话时保持定时刷新最多 60 秒；多候选时不自动绑定终端 tab；删除会话前必要时解析可执行文件；项目打开及后台不再轮询 `opencode session list`
- `opencode session list` / `session delete` 改为并发读取子进程 stdout/stderr，避免输出超过管道缓冲区时死锁超时；超时/失败时保留已有列表，不再把列表刷空；单次加载日志降为 debug
- 删除 `src/test` 及 JUnit/opentest4j 测试依赖

## [2.0.14] - 2026-12-23

### Fixed

- 修复 macOS 原生主菜单报 `Empty menu item text for ToggleOpenCodeToolWindowAction@MainMenu`：为 `ActivateOpenCodeWebToolWindow` 补充默认文本 `OpenCode`，并恢复工具窗标题/条纹标题为非空的 `OpenCode`，避免菜单项文本为空

## [2.0.13] - 2026-12-20

### Fixed

- 会话列表刷新从 SessionsPanel 移到项目级 `OpenCodeSessionsStore`，由 `OpenCodeSessionsStartupActivity` 在项目打开时即启动定时刷新（不再依赖工具窗创建/显示/激活）；SessionsPanel 只订阅渲染，Code Notes 的目标菜单也能及时拿到最新会话
- Send note 打开新终端时改为退避轮询（500ms → 1s → 2s …，最长 180s）等待 opencode TUI 首屏渲染稳定后再发送，避免启动慢（如后台服务因版本不一致重启）时输入被吞或报错
- 修复首次打开 OpenCode 工具窗时 TUI 只占窗口一半、开关一次窗口才恢复的问题：终端会话改为等组件显示并完成布局后再启动（`deferSessionStartUntilUiShown(true)`），避免以默认 80x20 尺寸拉起 opencode

## [2.0.12] - 2026-12-19

### Fixed

- 修复插件热重载/更新后 `CodeNotesService` 等类报 `ClassCastException`（同一个类出现在两个 `PluginClassLoader`）的问题：项目级服务获取时识别旧类加载器残留实例并自动创建当前插件的新实例兜底
- 完善插件卸载生命周期清理：项目服务、Code Notes 面板、Sessions 面板、工具窗 Content 和快捷键接管服务在 dispose 时注销监听器、停止定时器、断开 MessageBus 连接并清理编辑器鼠标监听与高亮，避免旧 ClassLoader 泄漏

## [2.0.11] - 2026-12-17

### Fixed

- Send TUI / Code Notes `Send` 在工具窗未打开、首次启动或目标终端尚未打开时失败的问题：先通过显示/激活回调等工具窗真正可见，再幂等复用已打开终端或新建终端；终端启动不再延迟到 UI 显示后，并在发送失败时短暂重试
- 首次启动且 `OpenCodeSessionsStore` 尚未刷新时，后台解析 `opencode` 可执行文件并加载 session 列表；`Add Note` 弹窗也能正确列出已有 session 和恢复上次目标

## [2.0.10] - 2026-12-15

### Added

- Add Note 弹窗新增 `Send TUI` 按钮：可直接发送到目标 session；`Add Note` 按钮先加入 Code Notes，稍后再批量发送
- Add Note 弹窗快捷键：`Enter` 加入 Code Notes，`Cmd+Enter`（Windows/Linux 为 `Ctrl+Enter`）立即发送到 TUI
- Add Note 弹窗底部按钮行改为铺满宽度：`Cancel` 贴左，目标下拉框占满中间剩余宽度并显示当前 session 标题，`Send TUI` / `Add Note` 贴右（标题过长保留开头、末尾省略，tooltip 显示完整标题）
- Code Notes 点击 `Send` 后自动切换到对应终端 tab 并聚焦；新开的会话也会在启动完成后自动发送

### Fixed

- 修复 Code Notes 列表 / Sessions 列表按 `Cmd+C` / `Ctrl+C` 复制时落成数据类 `toString()` 的问题：Code Notes 行复制 note 正文，Sessions 行复制 `id: ...\ntitle: ...` 会话信息

## [2.0.9] - 2026-12-15

### Added

- Sessions 列表右键菜单：`Copy Session Info`，复制会话的 id 与 title（`id: <id>\ntitle: <title>`）
- **路径级 Code Note**：Project 目录树右键 `Add Note for Agent (...)`，支持单个/多个文件与目录（可混合）；一条 note 保存路径集合，发送时按 `# User Request N` 分组（正文直接在该标题下）、`## Paths` 列出路径（目录以 `/` 结尾），不带文件内容（由 agent 自己读取）
- **上下文快捷键 `Ctrl+\`**（`OpenCode.ContextPrompt`）：光标在编辑器且有非空选区时执行 `Copy as Prompt`；焦点在 Project 目录树且选中路径时创建路径级 Code Note（Mac 上用 `replace-all` 去掉默认键在 Mac 上自动映射出的 `Cmd+\`，确保只保留 `Ctrl+\`）
- **迁移 `Copy as Prompt` / `Copy Diagnostics as Prompt`**（原 `idea-mcp-enhance` 插件）：输出格式与原实现一致（选区 prompt 带语言标识围栏与结尾 `TRAILING_BLANK`；诊断列表稳定排序）；两个动作都放入编辑器右键 `Copy / Paste Special` 子菜单，`Copy Diagnostics as Prompt` 不占快捷键
- Code Notes 面板/卡片支持路径级批注：显示路径列表、tooltip 列出全部路径、双击打开第一个文件或在 Project 视图定位第一个目录；路径级批注不显示 Gutter 高亮
- **Code Notes 发送格式改为 `# User Request N` + 二级标题**（正文直接跟在 `# User Request N` 下，上下文使用 `## File` / `## Lines` / `## Quoted code` / `## Paths`），不再使用 `comment:` / `location:` 字段和 `## Code notes` 外层标题，避免 agent 把批注当成代码评审评论

## [2.0.8] - 2026-12-15

### Changed

- 目标 session 菜单从 Swing `JPopupMenu` 改为 IntelliJ 原生 `ActionGroupPopup`：原生样式、支持直接打字过滤、键盘导航；当前目标显示 `AllIcons.Actions.Checked`
- 工具窗 header 不再显示 `OpenCode` 文字（`title` / `stripeTitle` 置空），仅保留 stripe 上的 OpenCode 图标，节省横向空间
- 点击已添加批注的 gutter 图标改为在图标下方弹卡片（评论/位置/目标 session/引用代码/Delete），再次点击关闭；去掉悬停 tooltip
- 已存在 note 的行不再显示 Gutter 悬停添加图标；悬停添加在有选区时只对选区内行使用整个选区
- Code Notes 发送文本不再给代码块加语言标识（location 已包含文件路径）

## [2.0.7] - 2026-12-15

### Added

- **Code Notes（编辑器代码批注 → 发送到 OpenCode TUI）**
  - 编辑器 Gutter 悬停图标：任意文件行号/标记栏悬停显示 OpenCode 图标，点击可为该行（有选区且悬停行在选区内时用整个选区）添加批注
  - 编辑器右键菜单 `Add Note for Agent`
  - Add Note 弹窗：多行输入、`Add to ...` split button + 目标菜单（会话顺序与 Sessions 列表一致，末尾 `New session`）；`Enter` 确认 / `Shift+Enter` 换行 / `Esc` 取消；记住上次选中的目标（仅提交时持久化）
  - Sessions 页底部 Code Notes 区域（与会话列表之间是可拖动 `JBSplitter`）：已有 session 的 notes 按 session 分组，组头 `Send` 批量发送；每条 `New session` note 独立发送单元；固定右侧操作列、文本省略、注释优先展示
  - 未发送批注在编辑器里显示行高亮 + 行号旁图标；点击图标在下方弹出评论卡片（评论/位置/目标 session/引用代码/Delete），再次点击关闭
  - 发送文本采用 `comment` / `location` / `content` 格式；通过终端 `TerminalView.createSendTextBuilder()` 以 bracketed paste 发送，发送成功后移除对应批注
- Sessions 列表每 3 秒自动刷新（面板可见或有终端 tab 时），同步会话标题到已打开的终端 tab，并自动绑定 `New session` tab 与新会话
- 会话列表数据通过 `OpenCodeSessionsStore` 共享给弹窗与 Code Notes；`OpenCodeTerminals` 登记自定义工具窗里的终端 tab
- 新增 `docs/code-notes.md` 记录 Code Notes 实现与浮动工具栏/Gutter 入口增删方法

### Changed

- 插件图标 `ocw.svg` 更新为 16×16 的 OpenCode 风格图标，并增加深色主题 `ocw_dark.svg`

## [2.0.6] - 2026-12-15

### Added

- **工具窗首页全部会话列表（带搜索）**：后台执行 `opencode session list -n 100000 --format json`
  （CLI 默认只返回 100 条，传大 `-n` 取全部；按 `updated` 倒序）；搜索框按标题/会话 ID 过滤，标题行显示数量；
  点击会话 → 在工具窗新开 `opencode --session <id>` 终端 tab（tab 名取会话标题前 20 字）；`New session` → 普通 `opencode`
- **工具窗内终端 tab 可关闭**（`canCloseContents="true"` + `content.isCloseable = true`），Sessions 列表页常驻
- **会话列表每行支持直接删除**：行右侧删除按钮执行 `opencode session delete <id>`，成功后立即从列表移除
- **`OpenCode TUI Onboard` action**（Tools 菜单 / Find Action）：可随时重新唤出 Got It / Revert 提示，
  重新选择 Cmd+2 归 OpenCode 还是 Bookmarks

### Changed

- **改为纯 TUI 终端模式**：删除 JCEF 内嵌 Web UI 与全部浏览器逻辑；在 IDE 终端里运行 `opencode`
  （不传 `--continue`，该 flag 在 opencode 2.5.1 有上游 bug）。TUI 是纯文本渲染，流畅度与原生终端一致
- **右侧 OpenCode 工具窗**（id `OpenCodeWeb`、标题 `OpenCode`、沿用原 `ocw.svg` 图标）：首页是 Sessions 列表，
  终端在一个工具窗里以 tab 形式打开；窗口第一次真正显示时才后台刷新会话列表
- **关闭 TUI 自带的二级 tab 条**：启动时通过 `OPENCODE_CLI_CONFIG_CONTENT='{"tabs":{"mode":"off"}}'` 关掉
  opencode TUI 的会话 tab 条（外层工具窗已经统一管理 tab），不改用户全局配置
- **`Cmd+2` / `Alt+2` 开关工具窗**：`ToggleOpenCodeToolWindowAction` 继承平台 `ActivateToolWindowAction` +
  `ActionPromoter`，只在按键同时命中本工具窗 action 时压掉 Bookmarks 的 `ActivateBookmarksToolWindow` 与 Air 的 `air.threads` 激活 action，不碰 Bookmarks 的其他快捷键或其他 action；
  keymap 接管只改 Bookmarks，不动 Air
- **快捷键接管只处理这一个快捷键、且只从 Bookmarks 拿**：`OpenCodeShortcutTakeover` 只检查 Mac `Cmd+2` /
  其它 `Alt+2`（`plugin.xml` 用 `replace-all` 保证 Mac 上本插件只有 Cmd+2、没有默认 Alt+2）；首次接管弹通知 `Got It` / `Revert`。`Revert` 会**完全还原**：只移除本插件 action 的这一个键、
  把它还给 Bookmarks，并持久记录 `reverted`（之后切 keymap / 重启不再自动接管；切 keymap 时也会清掉本插件的这个键，
  `ActionPromoter` 在 `reverted` 时反过来压制本插件 action，让 Bookmarks/Air 按原样获胜）
- **不做服务检测/端口探测/HTTP API**：删除 `service.json` 读取、`/api/session` 查询与 `HttpHelper`；
  Gson 仅保留用于解析 `opencode session list --format json`；连接/拉起共享后台服务全部交给 `opencode` CLI
  （`ServerConnection.resolve`，绝不传 `--standalone`）
- **可执行文件解析**：用登录 shell 的 PATH（`$SHELL -lc 'command -v opencode'` / Windows `where opencode`）
  + 常见安装目录，失败才退回 `opencode`
- **修复 plugin verifier 问题**：移除使用 internal API 的 `terminalAgentProvider` 注册与 `TerminalAgentResolver`；
  快捷键启动检查从 `AppLifecycleListener.appStarted` 改为公开的 `ProjectActivity`（`postStartupActivity`）；
  派生 keymap 不再调用 internal 的 `SchemeNameGenerator` / `KeyMapBundle`；`build.gradle.kts` 使用
  `-jvm-default=no-compatibility` 避免 `ToolWindowFactory` 默认方法桥接触发 deprecated / experimental 告警
- 依赖从 `com.intellij.modules.jcef` 换成 `org.jetbrains.plugins.terminal`；版本 → 2.0.6
- 插件显示名 `opencode-web` → **`opencode-tui`**（插件 id `com.shenyuanlaolarou.opencodewebui` 保持不变，老用户可正常升级）

### Removed

- JCEF 宿主与全部浏览器相关逻辑（`MyToolWindow` / `WebUiBrowser` / `BrowserContextMenu` / 键盘桥接 / `?auth_token=` 构造）
- 5s 服务核对、掉线占位、右键 Reload 补 token、HTTP 会话查询与注册文件解析（`service/`、`utils/`、旧 HTTP 测试）
- 多余的 `Open OpenCode in Terminal` action
- Terminal 工具窗"新建会话"下拉的 OpenCode agent 注册（平台 TerminalAgent API 在 2026.3 为 internal，plugin verifier 不允许）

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
