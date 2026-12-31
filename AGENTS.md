<!-- opencode-canon:begin -->

# 项目宪法

> 本「项目宪法」由 opencode-canon 插件写入与维护，是适用于全仓的跨目录、跨任务约束，AI
> 不得编辑其中内容。需要对本宪法条款做例外或补充时，写到「项目宪法」之外的章节（AGENTS.md 中本宪法之外的部分归项目自行维护）。

## 1. 文档体系

项目文档体系的目录布局、链内/链外划分、文档格式规范与文档归属见 `docs/AGENTS.md`（项目使用文档体系时）。

## 2. 跨目录通用规范

### 2.1 单一事实源与信息归属

- 代码是唯一事实：文档与注释是代码的投影，与代码冲突时改文档 / 注释，不改代码；代码与代码的冲突由 Git 历史裁决。
- 同一信息只在一个文档维护，其他文档引用不复制；发现重复即归并到唯一源，其余改为引用。
- 信息分层：一条规则只在最小公共适用目录写一次；父级写所有子目录共用的约定，子级只写本目录增量与例外，不复述父级已有规则。
- 跨文档引用用相对 Markdown 链接并指向唯一出处；具体链接与格式规范见 `docs/AGENTS.md`。
- 可执行流程与步骤不写进常驻 `AGENTS.md`；易变事实（版本号、数量、文件清单）归代码或配置；可由类型、lint、脚本强制的约束不写进文档。
- 差异主动修复：执行任何操作（读取 / 变更）时发现文档 / 注释与代码有差异，即主动修复文档 / 注释（不影响运行，无需用户授权）。

### 2.2 文档与注释当前态

- 文档与注释只表现当前设计意图，不写因果链（不记录「以前是什么 / 为什么改」）；历史与决策原因归 git log。
- 删除或迁移章节时删净并更新引用，不留指向已删章节的引用或正文占位。

### 2.3 文档与代码同交付

- 任何实质代码变更（新增功能 / 修改逻辑 / 架构调整），会话结束前必须同步文档——文档是交付物的一部分，不是可选项。
- 改动任一目录前先读该目录与父链的 `AGENTS.md`；目录边界、约定、命令、分层、易错点变化时，必须在同一次改动中更新对应 `AGENTS.md`，不允许只增不减。
- 项目按自身结构声明必须有 `AGENTS.md` 的顶层目录、插件与模块目录（可在根 `AGENTS.md` 或检查配置中声明）；简单目录允许只写 1～5 行差异或指向父级 `AGENTS.md`。
- 变更涉及目录结构、流程或命令时，同步更新引用它的文档；收尾核对无失效引用、过期规则与跨文件重复。

### 2.4 无单元测试与 DoD 验证

- 本体系的项目不写、不维护任何形式的单元测试：不引入单测框架、不写单测断言与 mock、不做组件测试、不设覆盖率门禁；与语言 / 框架无关，是硬性约束。
- 项目内已存在的单元测试（测试文件、单测依赖、单测脚本、CI 中的单测门禁）视为违规产物：随所在变更一并删除，不保留、不迁移。
- 改动交付前，AI 默认先在 standalone（本机直跑）对该改动目标做一次 DoD 验证——改动声称达成什么就在真实系统里验什么，以实测证据判定；这不是硬卡点，验证方式与强度由 AI 按改动复杂度自行判断，简单改动可不做。
- DoD 验证由 AI 自持，并随变更一起交付。

## 3. 阶段与兼容性

项目长期处于 alpha 阶段。任何改动都不做向后兼容：数据库结构、接口契约、技能与资源格式、客户端缓存格式都可以直接改，不写兼容列、兼容分支、双写或旧字段保留。

发布一律全量：改完直接构建并部署新镜像，旧镜像不参与兼容考虑。

<!-- opencode-canon:end -->

# AGENTS.md

IntelliJ Platform 插件（Kotlin）：在 IDE 的 **OpenCode 工具窗口** / Terminal 里启动 OpenCode TUI（`opencode`）。

插件**只负责开终端**：不内嵌 Web UI、不读 `service.json`、不做服务检测/端口探测、不调用任何 opencode HTTP API。
`opencode` CLI 默认会连本机后台服务，没有就由 CLI 自己拉起共享的 background server——那是 CLI 自己的事。

## STACK

- Gradle 9.3.1 · JDK 21 · Kotlin 2.3.20 · IntelliJ Platform Gradle Plugin **2.20.1**
- 目标平台 **2026.3**（`pluginSinceBuild=263`）
- 依赖 bundled Terminal 插件 `org.jetbrains.plugins.terminal`（Reworked Terminal API），
  必须同时在 `gradle.properties` 的 `platformBundledPlugins` 与 `plugin.xml` 的 `<depends>` 声明
- 运行依赖只有 Gson 2.10.1（解析 `opencode session list --format json`）；无 HTTP 代码
- 版本号在 `gradle.properties` 的 `pluginVersion`（当前 `2.0.15`）

## STRUCTURE

源码根 `src/main/kotlin/com/shenyuanlaolarou/opencodewebui/`：

| 目录 | 文件 | 职责 |
| --- | --- | --- |
| `terminal/` | `TerminalLauncher` / `OpenCodeSessions` / `OpenCodeSessionsStore` | 解析可执行文件、查会话列表、拼命令、建终端 tab；项目级会话列表缓存 |
| `toolWindow/` | `OpenCodeToolWindowFactory` / `SessionsPanel` | 右侧 OpenCode 工具窗：首页是全部会话列表（带搜索），点击开 TUI 终端 tab |
| `actions/` | `ToggleOpenCodeToolWindowAction` / `OpenCodeTuiOnboardingAction` / `OpenCodeContextAction` | Cmd+2 开关工具窗；onboarding 提示；`Ctrl+\` 按上下文分发 Copy as Prompt / 目录树文件级 Code Note |
| `review/` | `CodeNote` / `CodeNoteText` / `CodeNoteCreator` / `CodeNotesSection` / `CodeNotesEditorHighlighting` 等 | Code Notes：行/选区批注、Project 目录树路径批注、Add Note 弹窗、Code Notes 面板与发送 |
| `prompt/` | `PromptFormat` / `CopyDiagnosticsAction` / `EditorPromptContext` | 从 idea-mcp-enhance 迁入的 Copy as Prompt 格式与诊断 prompt 采集（编辑器右键 `Copy / Paste Special` 子菜单） |
| `shortcuts/` | `OpenCodeShortcutTakeover` / `OpenCodeShortcutSettings` / `OpenCodeShortcutStartupActivity` | 照 Air 的做法接管 Cmd+2：改 active keymap + Got It/Revert 通知 |
| 资源 | `META-INF/plugin.xml` / `icons/ocw.svg` | 注册工具窗 / action / postStartupActivity；工具窗图标 |

真机验证 `./gradlew runIde`。

## HARD RULES

- **禁止服务生命周期操作**：不 `opencode service start/stop/restart`、不 `opencode serve`、不杀 `opencode` 进程
- **禁止给 CLI 传 `--standalone`**：那会起私有 server；默认必须用 CLI 的共享后台服务
- **不要重新引入服务检测 / 端口探测 / HTTP API / `service.json` 解析**：那是 CLI 的职责
- **禁止静态全局可变状态**
- **禁止 `as Any`、滥用 `!!`**；日志用 `thisLogger()`，前缀 `[类名]`
- **AI 禁止自动 commit/push/publish**，必须用户显式调用

## COMMANDS

```bash
./gradlew compileKotlin # 编译
./gradlew runIde        # 带插件的沙箱 IDE
./gradlew buildPlugin   # build/distributions/intellij-opencode-tui-<version>.zip
```

需要拉平台/依赖时走代理：`https_proxy=http://127.0.0.1:7897`。

## 约定（改动前必读）

- **不内嵌浏览器**：不要重新引入 JCEF；TUI 交给 Terminal 插件（`TerminalToolWindowTabsManager.createTabBuilder()`）
- **工具窗口**：id `OpenCodeWeb`，标题 `OpenCode`（`toolWindow.setTitle/setStripeTitle`），图标 `/icons/ocw.svg`；
  内容在项目打开时创建；终端只在用户点击会话 / New session / Send note 时创建
- **会话列表刷新入口，共用 `OpenCodeSessionsStore` 同一份内存数据**：
  - Sessions 列表页（`SessionsPanel`）：面板在前台（`component.isShowing` 且工具窗可见，即 Sessions tab 选中）时立刻
    `refreshNow()` 一次并启动每 3s 的 `Timer` 定时刷新；切到终端 tab 或工具窗隐藏时停止定时；
  - 打开 Add Note for Agent 弹窗（`CodeNoteCreator`）：先用缓存立即展示，同时 `refreshNow` 一次并
    在完成后 `dialog.updateSessions` 更新目标菜单；
  - 打开 New session 终端（`SessionsPanel.openTerminal(null)` / `CodeNotesSender` 发送到 New session）直接用当前
    `store.sessions()` 快照，不等待刷新；选中的 New session 终端 tab 尚未绑定会话时保持 3s 定时刷新，
    最多 20 次（约 60 秒）后停止，之后由下次前台刷新或打开 Add Note 再绑定；
  - New session tab 只在「唯一未绑定 tab + 唯一未见过的候选会话」时自动绑定，多候选不绑避免绑错；
  - store 不在项目打开时轮询、不建定时器；`refreshNow(onReady)` 单飞（加载中再调用只挂回调），
    失败/超时保留旧列表；其它只读展示（Code Notes 分组、hover 卡片）跟随 store 通知更新，不自己查
- **可执行文件解析**：`TerminalLauncher.resolveExecutable()` 先用登录 shell（`$SHELL -lc 'command -v opencode'`，Windows `where opencode`）
  的 PATH 解析，失败再查常见安装目录（`~/.opencode/bin` 等）；后台线程调用，失败退回 `opencode`。
  不要用 Terminal 插件的 `TerminalAgentResolver` / `terminalAgentProvider`：它们在 2026.3 标记为 internal，会被 plugin verifier 拦下
- **工具窗首页是会话列表**（`SessionsPanel` 渲染 `OpenCodeSessionsStore`）：store 在后台执行
  `opencode session list -n 100000 --format json`（`ProcessBuilder`，10s 超时；CLI 默认只有 100 条，传大 `-n` 取全部），
  按 `updated` 倒序，过滤 `id` 不是 `ses…` 开头的；搜索框按标题/ID 过滤；
  点击某条 → 在本工具窗 ContentManager 新开终端 tab `opencode --session <id>`（tab 名取会话标题前 20 字，可关闭）；
  每行右侧删除按钮 → `opencode session delete <id>`（`OpenCodeSessions.deleteSession`，成功后从列表移除，失败弹通知）；
  `New session` 链接 → 普通 `opencode`
- **列表数据**：`OpenCodeSessions.allSessions()` 返回 `OpenCodeSession(id,title,updated)`，CLI 不可用/超时/失败返回
  `null`（store 保留旧列表）；空列表时显示 `No sessions in this project yet`，但 `New session` 仍可点
- **终端命令**：非 Windows 用 `$SHELL -lc "exec env OPENCODE_CLI_CONFIG_CONTENT='{"tabs":{"mode":"off"}}' <opencode> [--session <id>]"`；
  Windows 用 `cmd.exe /c "set OPENCODE_CLI_CONFIG_CONTENT=... && <opencode>"`；路径含空格加单引号。
  `OPENCODE_CLI_CONFIG_CONTENT` 用来关掉 TUI 自带的二级会话 tab 条（外层工具窗已经有 tab）；
  **不传 `--continue`**（opencode 2.5.1 上游 bug：TUI 用占位 sessionID `dummy` 建路由导致 schema 报错）
- **Send note 等待 TUI 就绪**（`CodeNotesSender`）：新开终端 Send 时不能只靠固定 sleep；
  用退避轮询（500ms → 1s → 2s → 2s …，最长 180s）等 `sessionState` Running 且终端文本模型
  （`tab.view.outputModels.active.value`，在 EDT 读取）已有首屏输出、连续两次轮询输出未变化才发送，
  否则 opencode 启动慢时输入会被吞或报错
- **工具窗内建 tab**：`TerminalLauncher.createTab` 用 `createTabBuilder().contentManager(toolWindow.contentManager).requestFocus(false)`；
  `requestFocus` 必须 false，否则 Terminal 插件会去激活它自己的工具窗；`canCloseContents="true"`，终端 tab 可关闭；
  `deferSessionStartUntilUiShown(true)` 必须保持：等终端组件显示并布局后才启动 PTY 才能拿到正确网格尺寸，
  设成 false 会以默认 80x20 启动，opencode TUI 首次打开只占工具窗一部分（开关一次窗口才恢复）
- **快捷键开关工具窗**：`ToggleOpenCodeToolWindowAction` 继承 `ActivateToolWindowAction("OpenCodeWeb")` +
  `ActionPromoter`，只在本次按键同时命中本工具窗 action 时压掉 `ActivateBookmarksToolWindow` 与 Air 的 `air.threads` 激活 action，不碰 Bookmarks 的其他快捷键或其他 action（keymap 接管只改 Bookmarks，不动 Air）；
  `plugin.xml` 声明 `$default: alt 2`、`Mac OS X / 10.5+: meta 2 replace-all`（`replace-all` 只清掉本插件 action 自己的默认键，保证 Mac 上只有 Cmd+2 没有 Alt+2，不影响其他 action），action id `ActivateOpenCodeWebToolWindow`
- **快捷键接管（照 Air，但只接管一个键）**：`OpenCodeShortcutTakeover` 在项目启动（`OpenCodeShortcutStartupActivity`，`postStartupActivity`）/ active keymap 变化时，
  只检查 `takeoverShortcut()`（Mac `Cmd+2` / 其它 `Alt+2`）：如果本插件 action 和 Bookmarks 都绑定了它 →
  `editableActiveKeymap()`（不可改时派生 `<name> copy`）→ **只把这个快捷键**从 `ActivateBookmarksToolWindow` 移除；
  首次弹通知 `Got It` / `Revert`。`Got It` 保留并记录 `answered=true, reverted=false`；
  `Revert` 完全还原：只从本插件 action 移除这一个键、把它还给 Bookmarks，并记录 `reverted=true`
  （之后切 keymap / 重启不再自动接管；切到别的 keymap 时 `applyTakeover` 也会清掉本插件的这个键，
  `ActionPromoter` 在 `reverted` 时反过来压掉本插件 action，让 Bookmarks/Air 按原样竞争）。
  状态存 `options/opencodeTui.xml`（`OpenCodeShortcutSettings`）
- **卸载/禁用不会自动还原 keymap**（和 Air 一样，仅限 Got It 后）：用户需在 `Settings | Keymap` 里给
  "Activate Bookmarks Tool Window" 恢复 Cmd+2 / Reset Shortcuts
- **手动唤出提示**：`OpenCodeTuiOnboardingAction`（Tools 菜单 **OpenCode TUI Onboard**）调用
  `OpenCodeShortcutTakeover.showNotice()`，不受 `answered/noticeShown` 限制；Got It 会确保接管生效，
  Revert 会完全还原并把快捷键还给 Bookmarks
- **兼容性**：插件 id 保持 `com.shenyuanlaolarou.opencodewebui`（Marketplace 升级靠它，**永远不要改**）；
  显示名 `opencode-tui`

## 踩坑

- **Reworked Terminal API 是 experimental**：入口是 `TerminalToolWindowTabsManager`，`shellCommand` 传 argv 列表
- **GUI 启动的 IDE PATH 很短**：后台进程直接用 `opencode` 可能找不到；用登录 shell 的 PATH 解析（见上）
- **不要依赖 Air 插件或 Terminal agent 的内部 API**：`com.intellij.air.*` 是 Air 自己的；
  2026.3 的 `TerminalAgent` / `TerminalAgentProvider` / `TerminalAgentResolver` 都是 internal
- **Kotlin 接口默认方法桥接**：`build.gradle.kts` 设置 `-jvm-default=no-compatibility`，避免实现
  `ToolWindowFactory` 等 Kotlin 接口时生成 deprecated/experimental 默认方法的桥接转发（plugin verifier 会误报使用）
- **不要自己判断服务在不在**：`opencode` CLI 的 `ServerConnection.resolve` 会自动连/拉起共享后台服务；
  如果库里出现 `service.json` 读取或 `/api/session` 调用，说明逻辑又写复杂了
- **Kotlin 块注释可嵌套**：注释里写 `/api/*` 会开出新注释层，写成 `/api/…`

## REFERENCES

- Code Notes / 编辑器批注实现与入口增删指南（浮动工具栏、Gutter、弹窗、发送格式）：`docs/code-notes.md`
- 插件开发文档：https://plugins.jetbrains.com/docs/intellij/
- Embedded Terminal API：https://plugins.jetbrains.com/docs/intellij/embedded-terminal.html
- opencode 源码（本机）：`/Users/yutao/IdeaProjects/opencode`
  - CLI 启动/服务解析：`packages/cli/src/commands/handlers/default.ts`
  - 服务发现/拉起：`packages/client/src/effect/service.ts`
