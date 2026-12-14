package com.shenyuanlaolarou.opencodewebui.utils

/**
 * 一次 opencode API 调用的结果。
 *
 * - [Success]：拿到了数据（`data` 允许为 null，例如"项目还没有会话"）
 * - [Failure]：服务返回了 4xx/5xx，或响应无法解析（带 code）
 * - [Unavailable]：连不上 / 超时
 * - [Unauthorized]：401，密码被拒
 */
sealed class OpenCodeApiResult<out T> {
    data class Success<T>(val data: T) : OpenCodeApiResult<T>()
    data class Failure(val code: Int, val message: String) : OpenCodeApiResult<Nothing>()
    data object Unavailable : OpenCodeApiResult<Nothing>()
    data object Unauthorized : OpenCodeApiResult<Nothing>()

    companion object {
        /** 响应能读到、但不是预期结构（解析失败）。 */
        const val CODE_PARSE_ERROR = -2
    }
}
