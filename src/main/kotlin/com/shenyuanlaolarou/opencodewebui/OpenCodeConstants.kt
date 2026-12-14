package com.shenyuanlaolarou.opencodewebui

/**
 * 全局常量。
 *
 * opencode v2 起**没有"插件自己的端口"**：服务地址由 opencode 的注册文件给出
 * （见 [com.shenyuanlaolarou.opencodewebui.service.ServiceLocator]），
 * 所以这里没有任何 host / port 常量，也没有"启动服务"相关超时——插件不起服务。
 */

/** opencode 服务注册文件名（`$XDG_STATE_HOME/opencode/service.json`）。 */
const val SERVICE_REGISTRATION_FILE = "service.json"

/** 服务探活（`GET /api/session` 查询项目会话）的 HTTP 超时；本地回环，短超时即可。 */
const val SERVICE_PROBE_TIMEOUT_MS = 1500

/** 工具窗口自动核对间隔（只在窗口存在时跑，纯本地回环请求）。 */
const val SERVICE_STATUS_POLL_INTERVAL_MS = 5_000L
