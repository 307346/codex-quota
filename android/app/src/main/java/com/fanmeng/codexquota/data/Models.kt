package com.fanmeng.codexquota.data

/**
 * 凭据来源：用户主动导入的 auth.json，或 ChatGPT 设备码登录。
 * 一旦写入，accessToken 只存在于加密存储里；日志与 UI 只显示摘要。
 */
data class Credential(
    val source: String,
    val accessToken: String,
    val refreshToken: String?,
    val idToken: String?,
    val accountId: String?,
    val planType: String?,
    val lastRefresh: Long
) {
    val accountDigest: String
        get() = accountId?.let { if (it.length > 8) it.substring(0, 8) + "…" + it.takeLast(4) else it } ?: "未知"

    val isUsable: Boolean
        get() = accessToken.isNotBlank()
}

/** 服务端单个额度窗口：used_percent / limit_window_seconds / reset_at(Unix 秒)。 */
data class RateWindow(
    val usedPercent: Int,
    val windowSeconds: Int,
    val resetAfterSeconds: Int,
    val resetsAt: Long
) {
    val windowMinutes: Int get() = if (windowSeconds > 0) windowSeconds / 60 else 0
}

/** 一次官方额度读取的完整结果。fetchedAt 与 resetsAt 都为 Unix 秒。 */
data class RateSnapshot(
    val fetchedAt: Long,
    val planType: String,
    val allowed: Boolean,
    val limitReached: Boolean,
    val primary: RateWindow?,
    val secondary: RateWindow?,
    val rawJson: String,
    /** 服务端 Date 响应头（Unix 秒），用于时钟偏差校验；缺失为 null */
    val serverDate: Long? = null
)

data class Tokens(
    val accessToken: String,
    val refreshToken: String?,
    val idToken: String?,
    val accountId: String?
)

class ApiException(val code: Int, val body: String) : Exception("HTTP $code: ${body.take(300)}")
