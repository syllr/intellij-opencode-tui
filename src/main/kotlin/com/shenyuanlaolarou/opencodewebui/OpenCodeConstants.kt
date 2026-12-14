package com.shenyuanlaolarou.opencodewebui

/**
 * 全局常量。
 *
 * 插件不再内嵌浏览器：没有端口、没有页面、没有轮询。这里只剩"找到服务"和"问一次会话"需要的常量。
 */

/** opencode 服务注册文件名（`$XDG_STATE_HOME/opencode/service.json`）。 */
const val SERVICE_REGISTRATION_FILE = "service.json"

/** 查询项目会话（`GET /api/session`）的 HTTP 超时；本地回环，短超时即可。 */
const val SERVICE_PROBE_TIMEOUT_MS = 1500
