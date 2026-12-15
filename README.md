# opencode-tui

在 JetBrains IDE 里一键打开 OpenCode TUI（`opencode`）：

- 右侧 **OpenCode** 工具窗口（`Cmd+2` 开关）：首页是当前项目**全部会话**的列表（带搜索框，多了也能过滤定位），
  点哪条就在工具窗里开 `opencode --session <id>` 终端；顶部 `New session` 开普通 `opencode`
- `Tools | OpenCode TUI Onboard`：随时唤出快捷键选择提示（Got It / Revert）

插件**只做一件事**：找到 `opencode` 可执行文件，在当前项目目录里执行 `opencode`。
它不启动/停止服务、不做端口探测、也不调用任何 opencode API。

## 要求

- IDE：**2026.3+**（`since-build 263`），内置 Terminal 插件
- `opencode`：**2.x**，位于已知目录（如 `~/.opencode/bin`、`~/.local/bin`、`/usr/local/bin`、`/opt/homebrew/bin`）或 PATH 中
- 不需要提前打开 OpenCode Desktop：`opencode` CLI 默认会连接本机后台服务，**没有就自己拉起共享的 background server**
  （插件不会传 `--standalone`，不会起私有 server）

## 使用

- **快捷键**：`Cmd+2`（Mac）/ `Alt+2`（其它平台）打开或关闭 OpenCode 工具窗口（Find Action 里显示为 `OpenCode ⌘2`）
  - 只覆盖 Bookmarks 的这一个快捷键（`Cmd+2` / `Alt+2`），不改 Bookmarks 的其它快捷键
    （ActionPromoter 只在按键同时命中本插件的快捷键时，压掉 Bookmarks 与 Air 的 `air.threads` 激活 action；
    keymap 接管只改 Bookmarks，不动 Air 的快捷键）
  - 首次会弹通知："OpenCode now opens with ⌘2 instead of Bookmarks" —— 点 **Got It** 保留，点 **Revert**
    **完全还原**：只移除本插件 action 上的这一个快捷键、把 `Cmd+2`/`Alt+2` 还给 Bookmarks，并持久记录 `reverted`，
    之后切换 keymap 或重启 IDE 都不会再自动接管
  - 本插件每个平台只占一个快捷键（Mac 仅 `Cmd+2`，其他平台仅 `Alt+2`）
  - Got It 和 Air 一样会修改当前 keymap（必要时派生出 `xxx copy`）；**卸载插件不会自动还原**，
    在 `Settings | Keymap` 里给 "Activate Bookmarks Tool Window" 恢复 Cmd+2 即可
  - 之后想改主意：`Tools | OpenCode TUI Onboard`（或 Find Action 搜同名）可以随时重新唤出这个提示，
    重新选 Got It / Revert
- **工具窗口**：右侧栏 **OpenCode** 图标 → 先看到 **Sessions** 列表（当前项目全部会话，按最近使用排序）
  - 顶部搜索框按标题/会话 ID 过滤；标题行显示 `All sessions (N)` / `x of N sessions`
  - 点某条会话 → 在本工具窗新开终端 tab，执行 `opencode --session <id>`；终端 tab 可关闭，Sessions 页常驻
  - 每条会话右侧有删除按钮 → 直接执行 `opencode session delete <id>` 并刷新列表
  - 会话行右键 → `Copy Session Info` 复制会话 ID 与标题
  - 点 `New session` → 执行普通 `opencode`
  - 列表数据来自 `opencode session list -n 100000 --format json`（CLI 默认只返回 100 条，传大 `-n` 取全部；CLI 自己处理服务发现/后台服务）
  - 启动时通过 `OPENCODE_CLI_CONFIG_CONTENT='{"tabs":{"mode":"off"}}'` 关掉 TUI 自带的二级会话 tab 条（外层工具窗已经有 tab）
  - 不传 `--continue`：opencode 2.5.1 的 `--continue` 有上游 bug，会用占位 sessionID `dummy` 触发 schema 报错
- **Code Notes**：
  - 编辑器 Gutter 悬停图标或右键 `Add Note for Agent` 给选中行/选区加批注；点击已有批注图标查看/删除
  - Project 目录树右键 `Add Note for Agent (This File / This Folder / Selected Items)` 给选中的文件/目录（支持多选和混合选择）加路径级批注，目录路径以 `/` 结尾，发送时不带文件内容
  - Add Note 弹窗支持 `Send to TUI`（立即发送到目标 session）或先加入 Code Notes，之后再批量 `Send`
  - Sessions 页底部按目标 session 分组发送到 OpenCode TUI 终端；发送后自动切到对应终端 tab
- **`Ctrl+\` 上下文动作**：编辑器有选区 → `Copy as Prompt`；Project 目录树选中路径 → 添加路径级 Code Note
- 编辑器右键 `Copy / Paste Special` 子菜单：`Copy as Prompt`、`Copy Diagnostics as Prompt`（迁移自 idea-mcp-enhance）

## 为什么是终端而不是内嵌 Web UI

3.0.0 及以前插件用 JCEF 在工具窗口里内嵌 opencode Web UI。JCEF 的离屏渲染（OSR）每帧都要从 CEF 拷到 Swing，
在页面持续流式输出时明显掉帧、CPU 也高。2.0.6 起改为终端模式：

- 渲染交给 IDE 自带终端，TUI 是纯文本，流畅度与原生终端一致
- 服务发现、共享后台服务、认证/更新全部由 `opencode` CLI 自己处理
- 插件只剩「解析可执行文件 + 用 `opencode session list` 查会话列表 + 开终端」，没有任何 HTTP/浏览器逻辑

### 可执行文件怎么找

先用登录 shell 的 PATH 解析（`$SHELL -lc 'command -v opencode'`，Windows `where opencode`），
失败再查常见安装目录（`~/.opencode/bin`、`~/.local/bin`、`/usr/local/bin`、`/opt/homebrew/bin` 等）。
本机解析到的是 `/Users/yutao/.opencode/bin/opencode`。

<!-- Plugin description -->

## Plugin Description

> **Note:** This is an unofficial plugin for OpenCode, maintained by the community and not affiliated with OpenCode.

Opens the OpenCode TUI in the JetBrains IDE: a dedicated OpenCode tool window lists the project's sessions
(with search) and opens the chosen session in an `opencode` terminal tab, with a Cmd+2 toggle and an
`OpenCode TUI Onboard` action for the shortcut onboarding prompt. Code Notes let you attach line/selection
or file/folder path notes and send them to a session, and `Ctrl+\` copies a selected snippet as a prompt
or creates a path note in the Project view.

Requires IntelliJ Platform 2026.3+ and OpenCode 2.x installed locally. The plugin resolves the `opencode`
executable via the login shell PATH and common install directories, and never starts a private (`--standalone`) server.

<!-- Plugin description end -->

## 开发

```bash
./gradlew test          # 纯 JUnit 单测
./gradlew runIde        # 起带插件的 IDE
./gradlew buildPlugin   # 产物在 build/distributions/
```

开发规则、架构约束与踩坑见 `AGENTS.md`。

## 许可

见 [LICENSE](./LICENSE)。
