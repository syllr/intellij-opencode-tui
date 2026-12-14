# opencode-web-ui

![Build](https://github.com/syllr/intellij-opencode-web/workflows/Build/badge.svg)

把 **opencode 的 Web UI** 直接嵌进 JetBrains IDE 的右侧工具窗口，和 opencode 桌面版/终端
用的是**同一个服务**——在 IDE 里发的消息，桌面版立刻可见；反之亦然。

> 插件是 opencode 的纯客户端：不启动、不停止、不重启服务，也不碰 `opencode.db`。

## 要求

- IDE：**2026.3+**（`since-build 263`）
- opencode：**2.x**，并且服务已在运行（打开 opencode 桌面版，或在终端跑一次 `opencode` 即可）
- 插件会读 opencode 自己写的注册文件 `~/.local/state/opencode/service.json`
  （`$XDG_STATE_HOME` 生效时以它为准）来确定地址与凭据

## 使用

1. 先打开 opencode（桌面版或任意 TUI 会话），确保后台服务在跑
2. IDE 右侧打开 **OpenCodeWeb** 工具窗口：它会连上服务、查询**当前项目**的会话，
   并直接打开最近更新的那个会话（项目还没有会话时落在 Web UI 首页）

工具窗口里没有状态条也没有按钮：服务地址、端口、登录态都由插件自动维护。
如果服务没起，窗口里会提示你去打开 opencode desktop，并每 5 秒自动重试一次；
opencode 换了端口（`opencode service set port`）也会自动跟随。

## 与桌面版实时同步的原因

opencode v2 是 client/server 架构：一个后台服务独占数据库，`/api/event`（SSE）是
**进程内**事件总线。插件因此只连接已有服务，绝不另起一个——否则会出现
"会话列表一致、界面不更新"的经典症状。

## 登录是怎么做的

服务端页面骨架不需要认证，`/api/…` 需要凭据。插件用内置浏览器打开
`http://127.0.0.1:<port>/?auth_token=<base64("opencode:<password>")>`——这是 opencode 服务端
自己接受的认证参数（`AUTH_TOKEN_QUERY`），Web UI 启动时读取它并清掉地址栏里的 token。

密码只从 `service.json` 派生、不落盘，也不会出现在日志里。

## 功能

- 内嵌 opencode Web UI（JCEF），随 IDE 主题使用
- **键盘**：`ESC` 交给页面（不再"按一下焦点就飞走"）；`Ctrl+N/P/E/A/B/F` 走 Emacs 风格
  （下/上/行尾/行首/左/右），`Ctrl+W` 删除上一个单词；`Cmd+,` 归 IDEA（打开 IDE 设置），
  `Cmd+K` 等 opencode 自己的键位留在页面
- 外部链接走系统浏览器
- **Copy as Prompt**：编辑器里选中代码 → 右键 → 复制为带文件路径与行号的 prompt 文本
- **打开工具窗口的 Action**：`Open OpenCode Web UI`（不绑默认快捷键，去
  `Settings | Keymap` 搜这个名字自己绑）

<!-- Plugin description -->

## Plugin Description

> **Note:** This is an unofficial plugin for OpenCode, maintained by the community and not affiliated with OpenCode.

Embeds the OpenCode Web UI into a JetBrains IDE tool window, connecting to the **same background
service** that OpenCode Desktop uses — so sessions stay in sync in both directions.

Requires IntelliJ Platform 2026.3+ and OpenCode 2.x running locally (Desktop or CLI).
The plugin never starts, stops or restarts the OpenCode service; it only discovers it through
`service.json` and signs in with the service's own `?auth_token=` parameter.

Also provides **Copy as Prompt**: copy the current selection as a prompt with file path and line numbers.

<!-- Plugin description end -->

## 开发

```bash
./gradlew test          # 纯 JUnit 单测
./gradlew runIde        # 起带插件的 IDE，验证 JCEF 嵌入与登录
./gradlew buildPlugin   # 产物在 build/distributions/
```

架构与决策见 `DESIGN.md`，行为约束见 `SPEC.md`，开发规则见 `AGENTS.md`。

## 许可

见 [LICENSE](./LICENSE)。
