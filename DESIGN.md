# DESIGN.md — IntelliJ OpenCode Web 插件设计文档

> **定位**：架构设计与关键决策。回答"为什么这么做"，不写操作步骤。
>
> 三元组：`AGENTS.md`（怎么开发）· `SPEC.md`（必须满足什么）· `DESIGN.md`（怎么实现，本文）

---

## 0. 一句话架构

```
opencode desktop / CLI
        │  spawn `opencode serve --service`（固定端口、写注册文件）
        ▼
  background service  ──── 独占 ~/.local/share/opencode/opencode.db
        │                 进程内事件总线（/api/event）
        │  http://127.0.0.1:<port>（Basic 认证）
        ├────────────────────────────┐
        ▼                            ▼
  opencode 自己的 Web UI       本插件（纯客户端）
  （浏览器打开 / 桌面版窗口）      │ 读 service.json → 探活 → JCEF 内嵌
                                 ▼
                          IntelliJ 右侧工具窗口
```

**插件不是服务端**。IDE 里看到的一切（会话列表、消息流、diff、终端）都是
opencode Web UI 自己渲染的，插件只做三件事：发现服务、登录、显示。

---

## 1. 为什么必须是"同一个进程"

opencode v2 是 client/server 架构，`/api/event`（SSE）是**进程内**事件总线：

- `packages/server/src/event-feed.ts`：事件按进程内的 `Map<Queue>` 分发给订阅者
- 两个 server 共享同一个 `opencode.db` 时，`GET /api/session` 的结果一致，
  但 A 进程的写入**不会**推送给连 B 进程的客户端

所以"再起一个 server 然后指过去"必然出现"界面看着不更新"。这决定了：

- 插件**只连接**已有服务，绝不 spawn 自己的 server（v1 做过，是这次改造要删掉的核心原因）
- 地址从注册文件读，不写死端口

---

## 2. 服务发现

唯一发现契约：`$XDG_STATE_HOME/opencode/service.json`（缺省 `~/.local/state/opencode/`），
权限 0600，内容：

```json
{ "id": "…", "version": "2.5.1", "url": "http://127.0.0.1:49374", "pid": 1277, "password": "…" }
```

来源：opencode `packages/client/src/effect/service.ts`（注释原话：*"That file is the complete
discovery contract — reading it is all a client needs to connect."*）。

`ServiceLocator` 行为：

1. 候选列表 = `service.json` + `service-<channel>.json`（dev/beta/local 通道不会写 `service.json`）
2. **查一次本项目的会话**：`GET /api/session?directory=<项目>&limit=1&order=desc`
   - 这一次请求同时就是探活：有响应说明服务活着；空数组说明项目还没会话
   - 顺带拿到「该项目最近更新的一条会话」，用于打开时直接定位
3. 失败分三种，话术不同：**401**（服务在、密码被拒）、**连不上**（没进程）、**其它 HTTP 错误**
4. 都不通 → 提示用户打开 opencode desktop；**插件不代劳启动**

没有项目上下文（欢迎页/默认项目）时只 `GET <baseUrl>/` 探活：页面骨架不认证、不解析 location，
不会碰到任何项目；随后打开根地址。正常项目路径下也只发这一个 `/api/session` 查询，不额外调
`/api/info`。

---

## 3. 认证（嵌入 Web UI 的关键）

服务端的资源分两类：

| 路径 | 认证 |
| --- | --- |
| `/`、`/_assets/…`（页面骨架） | **不需要**（opencode `packages/cli/src/services/web-ui.ts` 有意先发页面） |
| `/api/…` | 需要凭据：`Authorization: Basic base64("opencode:<password>")` 或 `?auth_token=<同一串 base64>` |

桌面版的做法（`packages/desktop/src/main/windows/security.ts`）：渲染进程**不持有密码**，
主进程在 `onBeforeSendHeaders` 给发往回环的请求统一注入 Basic 头。

### 3.1 JCEF 上没有 `onBeforeSendHeaders`（但有等价钩子）

JCEF 没有 Electron 同名 API，但有 CEF 的等价钩子
`CefRequestHandler.getResourceRequestHandler(…).onBeforeResourceLoad(browser, frame, request)`：
`org.cef.network.CefRequest` 提供 `setHeaderByName(name, value, overwrite)` / `setHeaderMap` / `isReadOnly`
（已对 2026.3 自带 `jcef-plugin/lib/modules/intellij.libraries.jcef.jar` 用 javap 核实）。
也就是说"逐请求注 Header"在 JCEF 上**技术上可行**，只是本插件没走这条路（`?auth_token=` 更简单、零成本）。
注意：该回调在 IO 线程、每个资源请求都会进一次，且要处理 `isReadOnly()` 为 true 的情况。

| 方案 | 可行性 | 结论 |
| --- | --- | --- |
| 逐请求注 `Authorization`（`onBeforeResourceLoad`） | 技术上可行（每请求一次 JNI，需处理只读请求） | 不用（有更简单的 `?auth_token=`） |
| 写 `opencode_session_<port>` cookie | `JBCefCookieManager.setCookie` 的 Future 是"轮询直到 cookie 出现"，CEF 未就绪时报 `connection with cef_server wasn't established yet`；实测不稳定 | ✗（已放弃，不要再试） |
| 往 localStorage 写 `opencode.global.dat:server`（含密码） | 可行，但要注 JS + 重载，且把密码落到浏览器存储 | 备选 |
| **`?auth_token=` 查询参数** | opencode 官方入口，服务端与 Web UI 双端都认 | **采用** |
| `getAuthCredentials` 回 Basic | 对 fetch/XHR 的触发不保证 | 兜底 |

### 3.2 采用的方案：`?auth_token=`

opencode 自己就把凭据这样交给 Web UI：

- 服务端：`packages/server/src/middleware/authorization.ts` 的 `AUTH_TOKEN_QUERY = "auth_token"`，
  值与 Basic 头里的 base64 完全相同（`base64("opencode:<password>")`）
- Web UI：`packages/app/src/entry.tsx` 启动时读 `location.search` 的 `auth_token`，
  解出密码填进"同源服务器"条目（`packages/app/src/runtime/server/api.ts#authFromToken`），
  随后 `clearAuthToken()` 把它从地址栏抹掉

于是插件只需用 `ServiceEndpoint.webUiUrl()`（`<baseUrl>/?auth_token=<urlencoded base64>`）导航：
页面一启动就是登录态，之后由 Web UI 自己发 Basic。

这条路的三个好处：

1. **零 JCEF 依赖**：不碰 cookie / JS，CEF 子进程何时就绪都不影响
2. **零持久化**：密码不落盘，每次启动重新拼 token（`service.json` 改了地址或密码都自动跟上）
3. **契约在官方入口上**：不是逆向内部实现，`auth_token` 是服务端公开接受的认证方式

token 含 `+` `/` `=`，必须 URL 编码；日志里只打 origin，不打完整 URL。

### 3.3 兜底

`getAuthCredentials` 对本次服务的 host:port 回 Basic（只在回环地址、且只在
`isProxy=false` 时），覆盖"用户在内嵌页面里又连了别的服务器"的情况。

## 4. 工具窗口

```
┌──────────────────────────────────────────────┐
│                                              │
│            JCEF（opencode Web UI）            │
│                                              │
└──────────────────────────────────────────────┘
```

工具窗口里**只有 Web UI**：没有状态条、按钮、自建会话列表。

打开的目标（只在**新建浏览器**时决定，之后不抢用户导航）：

| 查到的最新会话 | 打开 |
| --- | --- |
| 有 | `/server/<base64url(服务 url)>/session/<id>?auth_token=…`（opencode Web UI 自己的会话路由） |
| 没有 | `/?auth_token=…`（根地址，让用户在里面新建会话） |

自动核对（5s，仅窗口存在期间）：

| 观察到 | 动作 |
| --- | --- |
| 服务可用、地址未变、浏览器已在 | 什么都不做（即使"最新会话"变了也不动，避免顶掉用户正在看的会话） |
| 服务可用、还没有浏览器 | 建浏览器，落到该项目最近会话（没有会话则落到根地址） |
| 服务可用、地址变了（换端口） | 销毁旧浏览器，按新地址重建 |
| 服务掉线（已有浏览器） | 保持页面，只记日志（Web UI 自己显示断线） |
| 掉线后恢复（地址未变） | 重载一次 |
| 掉线且从未连上 | 显示一段说明（"打开 opencode desktop"），继续重试 |

多项目：每个项目一个工具窗口、一个 JCEF 实例，共用同一个服务与同一套认证。

### 4.2 键盘

v1（JCEF 时代）验证过的两条行为在 v2 恢复，**方向按 opencode v2 的实际绑定重新定过**：

| 按键 | 归属 | 做法 |
| --- | --- | --- |
| `ESC` | 页面 | `JcefKeyboardInterceptor` 在 JCEF 组件上注册空动作消耗 ESC，避免 IDE 抢走后焦点飞离页面 |
| `Ctrl+N` / `Ctrl+P` / `Ctrl+E` / `Ctrl+A` / `Ctrl+B` / `Ctrl+F` | 页面（合成成方向键/行首行尾） | `EmacsKeyHandler`：全局 `KeyEventDispatcher`，焦点在浏览器内才拦截 |
| `Ctrl+W` | 页面（删除上一个单词） | 同上；Mac 上合成为 `Option+Backspace` |
| `Cmd+K` | 页面 | 不拦。opencode v2 把 `mod+k` 绑成命令面板（`DEFAULT_PALETTE_KEYBIND`） |
| `Cmd+,` | **IDEA（Settings）** | `IdeShortcutBridge`：JCEF 有焦点时页面会吃掉它，IDE 的 keymap 拿不到；桥接按活动 keymap 找到绑定 action 执行，找不到兜底执行 `ShowSettings` |

实现细节（踩过的坑）：

- 组件级 `KeyListener` 在 JCEF 里不可靠（焦点在 `MyPanel` ↔ JCEF 组件之间异步传递），
  所以 Emacs 走 `KeyboardFocusManager.addKeyEventDispatcher`，并用
  `SwingUtilities.isDescendingFrom(focusOwner, root)` 判断"焦点是否在浏览器里"
- `install/uninstall` 成对：浏览器重建（换端口）与工具窗口 dispose 都必须 `uninstall`，否则 dispatcher 泄漏
- **不做 JS 注入**：v1 曾用 DOM capture 阶段拦 `Cmd+K`，v2 已无必要且有害
- 桥接只放行**一个**键位（Settings）：放行越多，越容易砸掉页面自己的键位；判定用
  "恰好 Settings 修饰键 + 逗号"（`Cmd+Shift+,` 是 opencode 的"新窗口打开设置"，不能抢）
- `EmacsKeyHandler` 是 `object`，持有 `ConcurrentHashMap` + `AtomicBoolean`（dispatcher 注册表）：
  属于"禁止静态可变状态"的**明确例外**，理由是没有它就无法做全局拦截；集合线程安全、入口只有
  install/uninstall、且必须成对调用

### 4.1 线程模型

| 动作 | 线程 |
| --- | --- |
| 创建 `MyToolWindow` / `WebUiBrowser` / Swing 更新 | EDT 或 `invokeLater` |
| `ServiceLocator.resolve()`（读注册文件 + 查项目会话） | `AppExecutorUtil` 后台线程 |
| 建/重建 JCEF 浏览器、`loadURL` | EDT（`invokeLater`） |
| 自动核对（读注册文件 + 查项目会话） | `AppScheduledExecutorService` 的 5s 定时任务 |
| 键盘：`EmacsKeyHandler` 的 dispatcher | EDT（`KeyEventDispatcher`），合成事件在原线程派发 |

---

## 5. 与 v1 的差异（删掉的东西与理由）

| v1 行为 | 为什么删 |
| --- | --- |
| 插件自起 `opencode serve`（自带端口 12396） | 第二个进程 = 事件总线隔离，界面永不更新 |
| IDE 退出时 `stopServer` / 端口杀进程 | 会杀掉桌面版正在用的服务，破坏性 |
| SSE 消费（`/event`）+ 文件刷新协调 + Bash 事件解析 | v1 事件契约；v2 用 `filesystem.changed` 且服务端不保证推送工作区文件变更；IDE 自身有外部文件变更监听 |
| Swing Dashboard（会话列表、Stop/Restart、CLI 路径配置） | 与服务生命周期绑定；会话列表由 Web UI 提供；插件不再 spawn CLI，路径配置失去意义 |
| Edge `--app` 启动器 + Edge 扩展注入通知权限 | 改为 JCEF 内嵌；不再需要外部浏览器与扩展 |
| 健康检查轮询 + 自愈重启 | 只保留只读探活，不自愈 |
| in-IDE 通知（v2.0.0 已拆） | 通知由 Web UI 自己负责 |

> 设计取舍：v1 的"文件变更后刷新 IDE 视图"没有平移到 v2。v2 的可靠文件事件是
> `filesystem.changed`，但它由服务端按需 watch 触发（VCS HEAD 或显式 `fs watch`），
> 并不覆盖 agent 直接改工作区文件的场景；与其保留一个不可靠的触发源，
> 不如依赖 IDE 自带的外部变更检测。

---

## 6. 关键决策表

| 决策 | 选择 | 理由 |
| --- | --- | --- |
| 服务生命周期 | 只连接，不管理 | 唯一能保证与桌面版实时同步的方式 |
| 端口来源 | 注册文件 | `service set port` 会换端口 |
| API 版本 | 只用 `/api/…` | v1 是兼容层，字段语义已变 |
| 认证主路径 | `?auth_token=`（opencode `AUTH_TOKEN_QUERY`） | JCEF 没有请求头注入钩子；cookie 写入不可靠 |
| 认证兜底 | `getAuthCredentials` → Basic（仅回环 + 端口一致） | 覆盖 token 之外的 401 挑战 |
| UI 形态 | 整块 JCEF，无状态条/按钮 | 会话列表与状态都由 Web UI 自己呈现，避免双份实现 |
| 端口变化 | 自动跟随注册文件 | `service set port` 会换端口，用户不该为此手动操作 |
| 断链处理 | 只提示，不自动重连/重启 | 自愈容易踩"停掉桌面版服务"的红线 |
| 最低 IDE | 2026.3（263） | JCEF 在此版本前是平台核心、之后是 bundled plugin，只维护一条线 |
