package com.fanmeng.codexquota.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 需求 §3 的 12 个状态，名字与文档一一对应。 */
enum class SchedulerState {
    DISABLED,
    WAITING_START,
    CHECKING_QUOTA,
    WAITING_RESET,
    READY_TO_TRIGGER,
    TRIGGERING,
    AWAITING_CONFIRMATION,
    PAUSED_WEEKLY_LIMIT,
    PAUSED_AUTH_REQUIRED,
    RETRY_QUERY,
    SKIPPED_CUTOFF,
    ERROR
}

/** 下一次自动动作的种类：真发请求 / 只查额度 / 等明天。 */
enum class NextActionKind { ACTIVATE, CHECK, WAIT_TOMORROW, NONE }

data class EngineConfig(
    val enabled: Boolean,
    val timezoneId: String,
    val startMinuteOfDay: Int,
    val cutoffMinuteOfDay: Int,
    val bufferSeconds: Int = 90,
    val weeklySafetyThreshold: Int = 95,
    /** SKIP | CATCH_UP */
    val missedExecutionPolicy: String = "CATCH_UP"
) {
    fun nextDailyStartAfter(nowSec: Long): Long? {
        if (!enabled || startMinuteOfDay >= cutoffMinuteOfDay) return null
        val zone = ZoneId.of(timezoneId)
        val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
        val startToday = today.epochAtMinute(startMinuteOfDay, zone)
        return if (startToday > nowSec) startToday else today.plusDays(1).epochAtMinute(startMinuteOfDay, zone)
    }
}

private fun LocalDate.epochAtMinute(minute: Int, zone: ZoneId): Long =
    atTime(LocalTime.ofSecondOfDay(minute * 60L)).atZone(zone).toEpochSecond()

/** 一次官方额度读取的判定视图（全部 Unix 秒）。 */
data class QuotaView(
    val allowed: Boolean,
    val limitReached: Boolean,
    val primaryUsedPercent: Int,
    val primaryResetsAt: Long?,
    val secondaryUsedPercent: Int,
    val secondaryResetsAt: Long?,
    val fetchedAt: Long,
    /** 五小时窗口长度（秒）：limit_window_seconds */
    val primaryWindowSeconds: Int = 0
) {
    /**
     * 服务端在"当前没有活跃五小时窗口"时会返回一个占位窗口：
     * used_percent=0 且 reset_at ≈ 查询时间 + 窗口长度（每查一次就往前滚一次）。
     * 这种"窗口"不能当成真窗口，否则会永远停在 WAITING_RESET，永远不会触发。
     * 判定：0% 用量 + reset_at 与 (fetchedAt + 窗口长度) 相差 **不超过 30 秒**。
     * 实测占位窗口是"秒级对齐"的（12:14:24 → 17:14:24）；容差放大到 180s 会把
     * 刚开始 2 分钟的真窗口误判成占位（12:34:20 查询，真窗口 resetsAt 17:32:09，差 131s）。
     */
    fun isPlaceholderWindow(toleranceSeconds: Long = 30L): Boolean {
        val resets = primaryResetsAt ?: return false
        if (primaryUsedPercent != 0) return false
        if (primaryWindowSeconds <= 0) return false
        val expected = fetchedAt + primaryWindowSeconds
        return kotlin.math.abs(resets - expected) <= toleranceSeconds
    }
}

sealed interface QuotaResult {
    data class Ok(val view: QuotaView) : QuotaResult
    data class Failed(val retryable: Boolean, val reason: String) : QuotaResult
    data object AuthRequired : QuotaResult
}

data class AttemptContext(
    /** 上一轮已知的服务端窗口键：`accountId:resetsAt`，null 表示还没建立窗口 */
    val windowKey: String? = null,
    val hasInFlight: Boolean = false,
    /** 该窗口是否已经成功发过并持久化 */
    val hasSuccessInWindow: Boolean = false,
    /** 本窗口内的失败重查次数（用于 5/15/30 分钟退避） */
    val retryCount: Int = 0,
    /** 距离上一次发送尝试的秒数（null = 从未发送过）；用于发送冷却，防重复触发 */
    val lastAttemptAgeSeconds: Long? = null
)

data class Decision(
    val state: SchedulerState,
    val action: NextActionKind,
    /** Unix 秒；null 表示不需要闹钟 */
    val nextAt: Long?,
    val reason: String
)

/**
 * 纯函数状态机：不碰数据库、不碰网络、不碰时钟，全部由入参决定。
 * 这样 T1–T10 才能用假时钟 + 假服务端稳定复跑。
 */
class ReconcileEngine(private val config: EngineConfig) {

    fun zone(): ZoneId = ZoneId.of(config.timezoneId)

    fun reconcile(nowSec: Long, quota: QuotaResult?, attempts: AttemptContext): Decision {
        if (!config.enabled) {
            return Decision(SchedulerState.DISABLED, NextActionKind.NONE, null, "自动循环已关闭")
        }
        if (config.startMinuteOfDay >= config.cutoffMinuteOfDay) {
            return Decision(SchedulerState.ERROR, NextActionKind.NONE, null, "开始时间必须早于截止时间")
        }

        val zone = zone()
        val now = Instant.ofEpochSecond(nowSec)
        val today = now.atZone(zone).toLocalDate()
        val startToday = today.epochAtMinute(config.startMinuteOfDay, zone)
        val cutoffToday = today.epochAtMinute(config.cutoffMinuteOfDay, zone)
        val tomorrowStart = today.plusDays(1).epochAtMinute(config.startMinuteOfDay, zone)

        // 1) 今日开始前
        if (nowSec < startToday) {
            return Decision(SchedulerState.WAITING_START, NextActionKind.CHECK, startToday, "未到今日开始时间")
        }

        // 2) 今日截止后（严格大于才跳过；等于截止仍允许）
        if (nowSec > cutoffToday) {
            return Decision(
                SchedulerState.SKIPPED_CUTOFF,
                NextActionKind.WAIT_TOMORROW,
                tomorrowStart,
                "已过今日截止时间，排明日开始时间"
            )
        }

        // 3) 额度未知 → 有限重查
        val result = quota
            ?: return retryQuery(nowSec, cutoffToday, tomorrowStart, attempts.retryCount, "尚无额度数据")

        return when (result) {
            is QuotaResult.AuthRequired -> Decision(
                SchedulerState.PAUSED_AUTH_REQUIRED,
                NextActionKind.NONE,
                null,
                "凭据失效，停止自动请求"
            )

            is QuotaResult.Failed -> retryQuery(
                nowSec, cutoffToday, tomorrowStart, attempts.retryCount, result.reason
            )

            is QuotaResult.Ok -> {
                val view = result.view

                // 4) 周额度保护：服务端明确禁止 / 限流 / 周用量触顶
                if (view.limitReached || !view.allowed) {
                    val next = view.secondaryResetsAt?.takeIf { it > nowSec } ?: (nowSec + RETRY_AFTER_LIMIT)
                    return Decision(
                        SchedulerState.PAUSED_WEEKLY_LIMIT,
                        NextActionKind.CHECK,
                        next,
                        "服务端拒绝或无额度（limitReached=${view.limitReached}, allowed=${view.allowed}）"
                    )
                }
                if (view.secondaryUsedPercent >= config.weeklySafetyThreshold) {
                    val next = view.secondaryResetsAt?.takeIf { it > nowSec } ?: (nowSec + RETRY_AFTER_LIMIT)
                    return Decision(
                        SchedulerState.PAUSED_WEEKLY_LIMIT,
                        NextActionKind.CHECK,
                        next,
                        "周额度 ${view.secondaryUsedPercent}% 已过安全阈值 ${config.weeklySafetyThreshold}%"
                    )
                }

                // 5) 五小时窗口仍活跃 → 只在 resetsAt + 缓冲 复查，绝不本地 +5h
                //    但"占位窗口"（0% + resetsAt≈查询时刻+窗口长度）不是真窗口，必须当没有窗口处理
                val resetsAt = view.primaryResetsAt?.takeUnless { view.isPlaceholderWindow() }
                if (resetsAt != null && resetsAt > nowSec) {
                    val candidate = resetsAt + config.bufferSeconds
                    if (candidate > cutoffToday) {
                        return Decision(
                            SchedulerState.SKIPPED_CUTOFF,
                            NextActionKind.WAIT_TOMORROW,
                            tomorrowStart,
                            "下一次计划 ${fmtClock(candidate)} 越今日截止 ${fmtClock(cutoffToday)}，跳过"
                        )
                    }
                    return Decision(
                        SchedulerState.WAITING_RESET,
                        NextActionKind.CHECK,
                        candidate,
                        "五小时窗口未结束，等官方 resetsAt + ${config.bufferSeconds}s"
                    )
                }

                // 6) 窗口已结束 / 没有活跃窗口
                //    发送冷却：刚发过就不许立刻再发（占位窗口滚动会换 key，靠这条兜底）
                val lastAge = attempts.lastAttemptAgeSeconds
                if (lastAge != null && lastAge < TRIGGER_COOLDOWN) {
                    return Decision(
                        SchedulerState.AWAITING_CONFIRMATION,
                        NextActionKind.CHECK,
                        nowSec + CONFIRMATION_DELAY,
                        "距上次发送仅 ${lastAge}s，冷却中（${TRIGGER_COOLDOWN}s）"
                    )
                }
                if (attempts.hasInFlight) {
                    return Decision(
                        SchedulerState.AWAITING_CONFIRMATION,
                        NextActionKind.CHECK,
                        nowSec + CONFIRMATION_DELAY,
                        "本窗口已有发送中的请求，只复查不重发"
                    )
                }
                if (attempts.hasSuccessInWindow) {
                    return Decision(
                        SchedulerState.AWAITING_CONFIRMATION,
                        NextActionKind.CHECK,
                        nowSec + CONFIRMATION_DELAY,
                        "本窗口已发送成功，等 resetsAt 更新"
                    )
                }

                // 7) 可以发一次最小请求
                if (config.missedExecutionPolicy == "SKIP" && nowSec > startToday + MISSED_GRACE) {
                    return Decision(
                        SchedulerState.WAITING_RESET,
                        NextActionKind.CHECK,
                        tomorrowStart,
                        "错过后按 SKIP 策略不再补执行"
                    )
                }

                return Decision(
                    SchedulerState.READY_TO_TRIGGER,
                    NextActionKind.ACTIVATE,
                    nowSec,
                    "窗口已结束且允许请求，准备发送一次最小请求"
                )
            }
        }
    }

    private fun retryQuery(
        nowSec: Long,
        cutoffToday: Long,
        tomorrowStart: Long,
        retryCount: Int,
        reason: String
    ): Decision {
        val delay = RETRY_BACKOFF.getOrElse(retryCount) { RETRY_BACKOFF.last() }
        val next = nowSec + delay
        if (next > cutoffToday) {
            return Decision(
                SchedulerState.SKIPPED_CUTOFF,
                NextActionKind.WAIT_TOMORROW,
                tomorrowStart,
                "重查时间越截止，排明日开始（$reason）"
            )
        }
        return Decision(
            SchedulerState.RETRY_QUERY,
            NextActionKind.CHECK,
            next,
            "额度不可用，$delay 秒后重查（$reason）"
        )
    }

    private fun fmtClock(epochSeconds: Long): String =
        Instant.ofEpochSecond(epochSeconds).atZone(zone())
            .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))

    companion object {
        /** 5 / 15 / 30 分钟退避，之后固定 30 分钟；不允许高频轮询。 */
        val RETRY_BACKOFF = longArrayOf(300L, 900L, 1800L)
        const val CONFIRMATION_DELAY = 60L
        const val RETRY_AFTER_LIMIT = 1800L
        const val MISSED_GRACE = 3600L
        /** 发送冷却：同一账号 10 分钟内不重复发送 */
        const val TRIGGER_COOLDOWN = 300L
    }
}
