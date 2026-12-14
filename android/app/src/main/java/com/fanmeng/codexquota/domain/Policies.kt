package com.fanmeng.codexquota.domain

/**
 * 需求 §1.6：回到前台只查额度、不发消息，且相近时间要短时去抖（建议 30–60 秒）。
 * 纯逻辑，便于 T9 直接单测。
 */
class RefreshDebouncer(private val windowSeconds: Long = 45L) {
    fun shouldRefresh(lastRefreshAt: Long?, now: Long): Boolean {
        if (lastRefreshAt == null) return true
        return now - lastRefreshAt >= windowSeconds
    }
}

/**
 * 需求 §4.C：只有两套凭据指向 **同一个账户 ID** 时，才允许后台自动故障切换。
 * 账户不同时只能由用户显式切换。
 */
object FailoverPolicy {
    fun canAutoFailover(primaryAccountId: String?, standbyAccountId: String?): Boolean {
        if (primaryAccountId.isNullOrBlank() || standbyAccountId.isNullOrBlank()) return false
        return primaryAccountId == standbyAccountId
    }

    fun nextActive(
        primaryValid: Boolean,
        standbyValid: Boolean,
        sameAccount: Boolean,
        currentActiveId: String?
    ): ActiveChange = when {
        primaryValid -> ActiveChange.KeepPrimary
        standbyValid && sameAccount -> ActiveChange.SwitchToStandby
        else -> ActiveChange.RequireUserAction
    }

    enum class ActiveChange { KeepPrimary, SwitchToStandby, RequireUserAction }
}

/**
 * 需求 §9「系统时间不准」：拿服务端响应里的 Date 头与本地时钟比对，
 * 偏差过大时禁止自动发送，避免整点判断被带偏。
 */
object ClockGuard {
    const val MAX_SKEW_SECONDS = 300L

    fun skewSeconds(serverEpochSeconds: Long?, localNowSeconds: Long): Long? {
        if (serverEpochSeconds == null || serverEpochSeconds <= 0) return null
        return kotlin.math.abs(serverEpochSeconds - localNowSeconds)
    }

    fun isTrustworthy(serverEpochSeconds: Long?, localNowSeconds: Long): Boolean {
        val skew = skewSeconds(serverEpochSeconds, localNowSeconds) ?: return true
        return skew <= MAX_SKEW_SECONDS
    }
}
