# SPEC.md — IntelliJ OpenCode Web 插件规格

> **定位**：系统必须满足什么（行为契约、红线、安全约束）。实现细节见 `DESIGN.md`，
> 开发流程见 `AGENTS.md`。
>
> 适用版本：插件 3.0.0+ / IDE 2026.3+ / opencode 2.x（桌面版或 `opencode` CLI 起的共享服务）

---

## 0. 系统概览

本插件是 **opencode background service 的纯客户端**：

- 输入：`$XDG_STATE_HOME/opencode/service.json`（opencode 写的注册文件）
- 输出：IDE 右侧工具窗口里的 opencode Web UI（JCEF）
- **不拥有任何服务端资源**：不启动、不停止、不重启、不管理 opencode 进程与数据库

### 0.1 必须满足的前提

1. opencode 服务由用户侧（desktop 或 CLI）启动
2. 服务在本机回环地址可达，且注册文件可读（0600，当前用户）
3. IDE 携带 JCEF 能力（2026.3 起为 bundled plugin `com.intellij.modules.jcef`）

前提不满足 → **提示用户**，插件不做任何"自愈"。

---

## 1. 红线（违反即缺陷）

| 编号 | 约束 |
| --- | --- |
| R1 | **不得**调用 `opencode service start/stop/restart` |
| R2 | **不得** spawn `opencode serve`（任何端口/depth） |
| R3 | **不得**杀 `opencode` 进程，**不得**在 IDE 退出时操作服务 |
| R4 | **不得**硬编码服务端口/地址；一律读注册文件 |
| R5 | **不得**使用 v1 端点（`/global/health`、`/session`、`/event`）；只用 `/api/…` |
| R6 | **不得**把密码写入日志、异常消息、`toString`、指标 |
| R7 | **不得**把密码持久化到插件自己的配置文件 |

> R7 说明：`?auth_token=` 只出现在导航地址里，由 Web UI 自己消化成登录态；
> 插件不把密码/token 写进任何配置文件，密码只存在于内存与 opencode 自己的 `service.json`。

---

## 2. 服务发现契约

### 2.1 输入

- 状态目录：`$XDG_STATE_HOME/opencode`，缺省 `~/.local/state/opencode`
- 候选文件：`service.json` 优先，其后 `service-<channel>.json`（按修改时间倒序）
- 必需字段：`url`（绝对 http/https）、`password`（非空）；`pid`/`version` 仅展示

### 2.2 探活 = 查一次会话

探活不单独做，**查询本身就是探活**：

```
GET <url>/api/session?limit=1&order=desc
    &directory=<项目绝对路径>
    &location[directory]=<项目绝对路径>
Authorization: Basic base64("opencode:<password>")
```

`location[directory]` 不是可选项：它决定这次请求的 location（opencode 的解析顺序是
`location[directory]` > `x-opencode-directory` > `process.cwd()`），而解析 location 会
`project.resolve(..., { persist: true })`。少了它，请求会落到服务进程的 cwd，并把那个目录
（通常是家目录）反复登记成项目。

| 响应 | 含义 | 插件行为 |
| --- | --- | --- |
| `2xx` + 一条会话 | 服务可用，项目有会话 | 打开该会话 |
| `2xx` + `data: []` | 服务可用，项目还没有会话 | 打开 Web UI 根地址 |
| `401` | 服务在、凭据被拒（密码轮换/文件被改） | 提示重启 opencode，**不**说"没启动" |
| 其它 `4xx/5xx` | 接口异常 | 展示状态码与响应片段 |
| 连接失败/超时 | 服务不在 | 提示打开 opencode desktop |

没有项目上下文（欢迎页/默认项目）时**不查会话**：只 `GET <url>/` 探活（页面骨架不认证、也不解析
location），然后打开 Web UI 根地址。

不做额外的 `/api/info` 请求：这个查询已经回答了"服务是否活着"和"该打开哪个会话"。

### 2.3 失败话术（用户可见）

| 情况 | 必须包含的信息 |
| --- | --- |
| 没有注册文件 | 服务未运行 + 让用户打开 opencode desktop |
| 有文件但连不上 | 显示失效地址 + 让用户打开 opencode desktop |
| 401 | 显示地址 + 说明密码被拒 + 让用户重启 opencode 以重写注册文件 |

---

## 3. 认证契约

### 3.1 入口

内嵌 Web UI 的导航地址必须是：

```
<baseUrl>/?auth_token=<urlencode(base64("opencode:" + password))>
```

- `baseUrl` 来自注册文件的 `url`（去尾斜杠），**不写死端口**
- token 与 `Authorization: Basic` 头里的 base64 **完全相同**（opencode `AUTH_TOKEN_QUERY`）
- 必须 URL 编码（base64 可能含 `+` `/` `=`）

Web UI 读到 token 后自行清除地址栏参数并持有登录态；插件不写 cookie、不注 JS。

### 3.2 禁止的认证方式

- 写 `opencode_session_<port>` cookie（`JBCefCookieManager` 在 CEF 未就绪时会失败，实测不可靠）
- 往 localStorage 写含密码的 server 条目（密码落盘，且需要额外重载）
- 用 `opencode pair` 换 token（要 spawn CLI；`auth_token` 已足够）

### 3.3 Basic 兜底

`CefRequestHandler.getAuthCredentials` 只在 `host`/`port` 与注册文件完全一致、
`isProxy=false`、且为回环地址时返回 `opencode` + 密码；其它一律拒绝。

### 3.4 外部链接

非服务源（不以 `<baseUrl>` 开头）的导航请求 → 交给系统浏览器，不在 IDE 内打开。

## 4. 界面契约

工具窗口**只有 Web UI**：没有状态条、没有按钮、没有自建列表。

| 状态 | 界面 |
| --- | --- |
| 服务可用 | JCEF 全屏显示 opencode Web UI：项目有会话时直接打开**最近更新的那个会话**，否则打开根地址 |
| 服务不可用（从未连上） | 一段纯文本说明（含"打开 opencode desktop"），并每 5s 自动重试 |
| 服务从可用变为不可用 | 页面保持不变（Web UI 自己显示断线），只记日志 |
| 服务恢复 | 重载一次页面 |
| 服务地址变化（换端口） | 销毁旧浏览器、按新地址重建（并重新定位最新会话） |

**禁止**：自建会话列表、状态条、Start/Stop/Restart 按钮、"自动重启服务"行为。

### 4.1 自动核对（reconcile）

- 间隔 5s，仅在工具窗口存在期间运行；工具窗口释放即取消
- 每轮：读注册文件 → 查本项目会话（探活） → 决定"保持 / 重建 / 显示错误"
- 同一轮不重入（上一轮未结束则跳过）
- **端口变化无需用户操作**：`opencode service set port` 会重启服务并改写注册文件，
  下一轮 reconcile 读到新 `url` 即重建

---

## 5. 安全规范

| 项 | 要求 |
| --- | --- |
| 包名/插件 id | `com.shenyuanlaolarou.opencodewebui`（保持不变） |
| HTTP | 只发往回环地址；不对非回环地址发送密码 |
| 日志 | 密码、`auth_token`、Authorization 头**永不**入日志 |
| JSON | 统一 Gson 解析；禁止 Regex/字符串切割 |
| 静态状态 | 禁止 `object` 内的可变全局状态 |
| 类型 | 禁止 `as Any` / type erase 绕过 / 滥用 `!!` |

---

## 6. 性能与资源

| 指标 | 目标 |
| --- | --- |
| 工具窗口首屏（服务已就绪） | ≤ 2s 到 Web UI 可交互（JCEF 冷启动除外） |
| 探活单次耗时 | ≤ 1.5s（超时即判失败，不重试） |
| 空闲 CPU | 一次 5s 的本地 HTTP 请求，可忽略 |
| 内存 | 每项目一个 JCEF 实例（与浏览器共享进程内缓存） |

`/api/session` 每 5s 只发一次（`limit=1`，本地回环），这是唯一的定时请求。
**禁止**为了"更快"再加别的轮询端点——会话内容、消息流由 Web UI 自己拉。

---

## 7. 兼容性

| 维度 | 要求 |
| --- | --- |
| IDE | 2026.3+（`pluginSinceBuild=263`） |
| opencode | 2.x 服务端契约（`/api/session`、`?auth_token=`、`auth.ts` 规则一致） |
| 通道 | `service.json`（stable）与 `service-<channel>.json`（dev/beta/local） |
| 平台 | macOS / Linux / Windows（状态目录按 XDG 规则解析） |

### 7.1 契约漂移的防御

服务端签名规则属于**内部实现**而非公开 API。防御手段固定为三步：
签发 → 探活校验 → 失败降级到 Basic 回调。任何未来的规则变化都只会表现为"退回 Basic"，
不会表现为"插件崩溃"或"界面全 401"。

---

## 8. 失败场景（必须可预期）

| 场景 | 期望行为 |
| --- | --- |
| opencode desktop 没开 | 显示"打开 opencode desktop"提示；每 5s 自动重试 |
| 桌面版关了（IDE 仍开着） | 页面保留最后状态（Web UI 自己显示断线），插件不销毁页面；恢复后重载一次 |
| 用户改了端口（`service set port`） | 下一轮 reconcile 读到新地址 → 自动重建浏览器，并按新地址重新拼 `?auth_token=` |
| 密码轮换 | 探活 401 → 提示重启 opencode；重启后下一轮 reconcile 自动恢复 |
| JCEF 不可用 | 显示纯文本提示（该 IDE 发行版不带 JCEF） |
| 注册文件损坏（写了一半） | 跳过该候选文件，继续尝试通道文件；全失败则提示未运行 |
