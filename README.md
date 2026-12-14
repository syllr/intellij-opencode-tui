# opencode-tui

在 JetBrains IDE 的 **Terminal 工具窗**里一键打开 OpenCode TUI（`opencode`），并直接续上**当前项目最近的会话**。

> 插件是 opencode 的纯客户端：不启动、不停止、不重启服务，也不另起 server。
> 它只读 opencode 自己写的 `service.json`、查一次最新会话，然后把 `opencode` 交给你 IDE 里的终端。

## 要求

- IDE：**2026.3+**（`since-build 263`），内置 Terminal 插件
- opencode：**2.x**，`opencode` 在 PATH 里（例如 `~/.opencode/bin`），并且后台服务已在运行
  （打开 OpenCode Desktop，或在终端跑一次 `opencode`）
- 插件会读 opencode 自己写的注册文件 `~/.local/state/opencode/service.json`
  （`$XDG_STATE_HOME` 生效时以它为准）来确定服务是否在线、该续哪个会话

## 使用

三种入口：

0. **右侧 OpenCodeWeb 工具窗口**：点开就是 opencode 终端 tab（TUI），并续上当前项目最新会话；
   服务没起时窗口里只显示提示，服务恢复后重新切换一次窗口即可重试
1. **Tools | Open OpenCode in Terminal**（不绑默认快捷键，去 `Settings | Keymap` 自己绑）
   - 后台读 `service.json` + 查当前项目最新会话
   - 在 IDE 终端里新开一个 **OpenCode** tab，工作目录 = 项目根，执行 `opencode --session <最新会话 id>`
   - 项目还没有会话时执行 `opencode`（新会话）；服务没起时只弹一条通知，**不会替你启动服务**
2. **Terminal 工具窗的"新建会话"下拉 → OpenCode**
   - 插件通过平台的 `terminalAgentProvider` 把 opencode 注册成 Terminal agent（和内置的 Claude Code / Codex / Junie 并列）
   - 与 JetBrains 原生终端集成一致，启动的是同一个 `opencode` TUI

## 为什么用终端而不是内嵌页面

3.0.0 及以前插件用 JCEF 在工具窗口里内嵌 opencode 的 Web UI。JCEF 的离屏渲染（OSR）每帧都要从 CEF 拷到 Swing，
在页面持续流式输出时明显不如原生终端流畅（实测 CPU 也高）。4.0.0 起改为终端模式：

- 渲染由 IDE 自己的终端完成，TUI 是纯文本，流畅度与终端原生一致
- 连接、认证、会话切换都交给 `opencode` CLI（它默认读 `service.json` 连**同一个后台服务**）
- 插件本身只剩「读注册文件 + 查一次会话 + 开终端」，没有 JCEF、没有轮询、没有浏览器状态

## 与桌面版实时同步的原因

opencode v2 是 client/server 架构：一个后台服务独占数据库，`/api/event`（SSE）是
**进程内**事件总线。插件的终端 TUI 连的是同一个服务，所以在终端里发的消息，桌面版立刻可见；反之亦然。
插件绝不传 `--standalone`，不会起第二个 server。

<!-- Plugin description -->

## Plugin Description

> **Note:** This is an unofficial plugin for OpenCode, maintained by the community and not affiliated with OpenCode.

Opens the OpenCode TUI in the JetBrains IDE terminal, attached to the **same background service** that
OpenCode Desktop uses. The plugin reads opencode's `service.json`, looks up the current project's latest
session once, and launches `opencode --session <id>` in a terminal tab; it also registers OpenCode as a
Terminal agent so it shows up in the Terminal "New Session" menu.

Requires IntelliJ Platform 2026.3+ and OpenCode 2.x running locally (Desktop or CLI).
The plugin never starts, stops or restarts the OpenCode service, and never passes `--standalone`.

<!-- Plugin description end -->

## 开发

```bash
./gradlew test          # 纯 JUnit 单测
./gradlew runIde        # 起带插件的 IDE，验证终端 tab 与 terminalAgent
./gradlew buildPlugin   # 产物在 build/distributions/
```

开发规则、架构约束与踩坑见 `AGENTS.md`。

## 许可

见 [LICENSE](./LICENSE)。
