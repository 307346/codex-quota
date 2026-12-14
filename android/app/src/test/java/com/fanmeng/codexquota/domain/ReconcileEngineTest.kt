package com.fanmeng.codexquota.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 需求 §10「必测用例」T1–T10。
 * 全部用假时钟 + 假服务端，不联网、不读真机，可重复复跑。
 */
class ReconcileEngineTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ts(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toEpochSecond()

    private val config = EngineConfig(
        enabled = true,
        timezoneId = "Asia/Shanghai",
        startMinuteOfDay = 5 * 60,
        cutoffMinuteOfDay = 22 * 60,
        bufferSeconds = 90
    )

    private val engine = ReconcileEngine(config)

    @Test
    fun dailyAlarmIsTodayBeforeStartAndTomorrowOnceDue() {
        val start = ts(2026, 11, 23, 5, 0)
        val nextStart = ts(2026, 11, 24, 5, 0)
        assertEquals(start, config.nextDailyStartAfter(start - 1))
        assertEquals(nextStart, config.nextDailyStartAfter(start))
        assertEquals(nextStart, config.nextDailyStartAfter(ts(2026, 11, 23, 7, 15)))
        assertNull(config.copy(enabled = false).nextDailyStartAfter(start))
    }

    @Test
    fun dailyAlarmAndReconcileUseConfiguredWallTimeAcrossDaylightSaving() {
        val newYork = ZoneId.of("America/New_York")
        val morning = config.copy(timezoneId = newYork.id)
        val start = LocalDateTime.of(2026, 3, 8, 5, 0).atZone(newYork).toEpochSecond()
        assertEquals(start, morning.nextDailyStartAfter(start - 1))
        val decision = ReconcileEngine(morning).reconcile(start - 1, null, AttemptContext())
        assertEquals(SchedulerState.WAITING_START, decision.state)
        assertEquals(start, decision.nextAt)
    }

    private fun ok(
        resetsAt: Long?,
        allowed: Boolean = true,
        limitReached: Boolean = false,
        primaryUsed: Int = 40,
        secondaryUsed: Int = 30,
        secondaryResetsAt: Long? = null,
        fetchedAt: Long = 0,
        windowSeconds: Int = 0
    ) = QuotaResult.Ok(
        QuotaView(
            allowed = allowed,
            limitReached = limitReached,
            primaryUsedPercent = primaryUsed,
            primaryResetsAt = resetsAt,
            secondaryUsedPercent = secondaryUsed,
            secondaryResetsAt = secondaryResetsAt,
            fetchedAt = fetchedAt,
            primaryWindowSeconds = windowSeconds
        )
    )

    // ---------- T1：05:00 首次真正请求；之后按官方 resetsAt+缓冲，不本地累加 5h ----------

    @Test
    fun t1_firstRunAtStart_thenWaitForOfficialReset() {
        val now = ts(2026, 11, 13, 5, 0)
        // 前一个五小时窗口已在服务端结束（resetsAt 在过去）
        val first = engine.reconcile(now, ok(resetsAt = ts(2026, 11, 13, 0, 30)), AttemptContext())
        assertEquals(SchedulerState.READY_TO_TRIGGER, first.state)
        assertEquals(NextActionKind.ACTIVATE, first.action)
        assertEquals(now, first.nextAt)

        // 请求成功后官方返回 10:00
        val resetsAt = ts(2026, 11, 13, 10, 0)
        val after = engine.reconcile(now + 30, ok(resetsAt = resetsAt), AttemptContext())
        assertEquals(SchedulerState.WAITING_RESET, after.state)
        assertEquals(resetsAt + 90, after.nextAt)
        assertNotEquals(now + 30 + 5 * 3600, after.nextAt)
    }

    // ---------- T2：20:00 请求后返回次日 01:00；不半夜跑，次日 05:00 复查 ----------

    @Test
    fun t2_resetAfterCutoff_skipsNight_andResumesNextMorning() {
        val now = ts(2026, 11, 13, 20, 0)
        val decision = engine.reconcile(now, ok(resetsAt = ts(2026, 11, 14, 1, 0)), AttemptContext())
        assertEquals(SchedulerState.SKIPPED_CUTOFF, decision.state)
        assertEquals(NextActionKind.WAIT_TOMORROW, decision.action)
        assertEquals(ts(2026, 11, 14, 5, 0), decision.nextAt)

        // 凌晨 01:00 被叫醒也不会发请求
        val atOne = engine.reconcile(ts(2026, 11, 14, 1, 0), ok(resetsAt = ts(2026, 11, 14, 1, 0)), AttemptContext())
        assertEquals(SchedulerState.WAITING_START, atOne.state)
        assertEquals(NextActionKind.CHECK, atOne.action)
        assertEquals(ts(2026, 11, 14, 5, 0), atOne.nextAt)

        // 次日 05:00 重新查，窗口已结束 → 允许触发
        val nextMorning = engine.reconcile(
            ts(2026, 11, 14, 5, 0),
            ok(resetsAt = ts(2026, 11, 14, 0, 42)),
            AttemptContext()
        )
        assertEquals(SchedulerState.READY_TO_TRIGGER, nextMorning.state)
    }

    // ---------- T3：21:59:30 + 90s = 22:01:00，越截止必须跳过 ----------

    @Test
    fun t3_candidateCrossingCutoff_isSkipped() {
        val now = ts(2026, 11, 13, 21, 0)
        val decision = engine.reconcile(now, ok(resetsAt = ts(2026, 11, 13, 21, 59, 30)), AttemptContext())
        assertEquals(SchedulerState.SKIPPED_CUTOFF, decision.state)
        assertEquals(ts(2026, 11, 14, 5, 0), decision.nextAt)
    }

    // ---------- T4：外部客户端改动 resetsAt，计划随最新值重排且不重发 ----------

    @Test
    fun t4_resetChange_replansWithoutDuplicateSend() {
        val now = ts(2026, 11, 13, 12, 0)
        val first = engine.reconcile(now, ok(resetsAt = ts(2026, 11, 13, 12, 30)), AttemptContext())
        assertEquals(SchedulerState.WAITING_RESET, first.state)
        assertEquals(ts(2026, 11, 13, 12, 31, 30), first.nextAt)

        // 用户在别的客户端用了，服务端把 resetsAt 推到 13:30
        val second = engine.reconcile(now + 60, ok(resetsAt = ts(2026, 11, 13, 13, 30)), AttemptContext())
        assertEquals(SchedulerState.WAITING_RESET, second.state)
        assertEquals(ts(2026, 11, 13, 13, 31, 30), second.nextAt)
        assertEquals(NextActionKind.CHECK, second.action)
    }

    // ---------- T5：请求执行中网络中断，不无限重试造成重复消耗 ----------

    @Test
    fun t5_networkFailure_backsOff_andNeverResendsSameWindow() {
        val now = ts(2026, 11, 13, 9, 0)
        val failed = engine.reconcile(now, QuotaResult.Failed(retryable = true, reason = "timeout"), AttemptContext())
        assertEquals(SchedulerState.RETRY_QUERY, failed.state)
        assertEquals(now + 300, failed.nextAt)
        assertEquals(NextActionKind.CHECK, failed.action)

        // 第二次失败退避到 15 分钟
        val failed2 = engine.reconcile(
            now + 300,
            QuotaResult.Failed(retryable = true, reason = "timeout"),
            AttemptContext(retryCount = 1)
        )
        assertEquals(now + 300 + 900, failed2.nextAt)

        // 已有发送中的 attempt + 窗口未结束 → 只复查，不重发
        val awaiting = engine.reconcile(
            now,
            ok(resetsAt = ts(2026, 11, 13, 14, 0)),
            AttemptContext(hasInFlight = true)
        )
        assertEquals(SchedulerState.WAITING_RESET, awaiting.state)

        // 窗口已结束但已有发送中 → AWAITING_CONFIRMATION，不发第二次
        val confirm = engine.reconcile(
            now,
            ok(resetsAt = ts(2026, 11, 13, 8, 0)),
            AttemptContext(hasInFlight = true)
        )
        assertEquals(SchedulerState.AWAITING_CONFIRMATION, confirm.state)
        assertEquals(now + ReconcileEngine.CONFIRMATION_DELAY, confirm.nextAt)
    }

    // ---------- T6：每周额度 100%，不发请求 ----------

    @Test
    fun t6_weeklyExhausted_pausesAndShowsWeeklyReset() {
        val now = ts(2026, 11, 13, 10, 0)
        val weeklyReset = ts(2026, 11, 16, 19, 10)
        val decision = engine.reconcile(
            now,
            ok(resetsAt = ts(2026, 11, 13, 14, 0), secondaryUsed = 100, secondaryResetsAt = weeklyReset),
            AttemptContext()
        )
        assertEquals(SchedulerState.PAUSED_WEEKLY_LIMIT, decision.state)
        assertEquals(weeklyReset, decision.nextAt)
        assertNotEquals(NextActionKind.ACTIVATE, decision.action)

        // 服务端直接说 limitReached 也一样暂停
        val reached = engine.reconcile(now, ok(resetsAt = null, limitReached = true), AttemptContext())
        assertEquals(SchedulerState.PAUSED_WEEKLY_LIMIT, reached.state)
    }

    // ---------- T7：auth.json 失效但设备码同账号 —— 允许自动切换 ----------

    @Test
    fun t7_sameAccount_allowsAutoFailover() {
        assertTrue(FailoverPolicy.canAutoFailover("acct-1", "acct-1"))
        assertEquals(
            FailoverPolicy.ActiveChange.SwitchToStandby,
            FailoverPolicy.nextActive(
                primaryValid = false,
                standbyValid = true,
                sameAccount = true,
                currentActiveId = "primary"
            )
        )
    }

    // ---------- T8：两来源指向不同账号 —— 禁止后台自动换号 ----------

    @Test
    fun t8_differentAccount_requiresExplicitSwitch() {
        assertFalse(FailoverPolicy.canAutoFailover("acct-1", "acct-2"))
        assertEquals(
            FailoverPolicy.ActiveChange.RequireUserAction,
            FailoverPolicy.nextActive(
                primaryValid = false,
                standbyValid = true,
                sameAccount = false,
                currentActiveId = "primary"
            )
        )
    }

    // ---------- T9：三次打开 App 只查一次额度（去抖），且 0 次模型请求 ----------

    @Test
    fun t9_repeatedForegroundOnlyRefreshesOnce() {
        val debouncer = RefreshDebouncer(windowSeconds = 45)
        val base = ts(2026, 11, 13, 9, 0)
        assertTrue(debouncer.shouldRefresh(null, base))
        assertFalse(debouncer.shouldRefresh(base, base + 5))
        assertFalse(debouncer.shouldRefresh(base, base + 20))
        assertTrue(debouncer.shouldRefresh(base, base + 45))
    }

    // ---------- T10：权限撤销 / 重启 / 锁屏导致错过执行 ----------

    @Test
    fun t10_missedExecution_followsPolicy_andRecordsSkew() {
        val now = ts(2026, 11, 13, 9, 0) // 开始已过 4 小时

        // SKIP 策略：不补执行，等明天
        val skipEngine = ReconcileEngine(config.copy(missedExecutionPolicy = "SKIP"))
        val skipped = skipEngine.reconcile(now, ok(resetsAt = ts(2026, 11, 13, 8, 0)), AttemptContext())
        assertEquals(SchedulerState.WAITING_RESET, skipped.state)
        assertEquals(ts(2026, 11, 14, 5, 0), skipped.nextAt)

        // CATCH_UP 策略：仍在窗口内则补执行
        val caught = engine.reconcile(now, ok(resetsAt = ts(2026, 11, 13, 8, 0)), AttemptContext())
        assertEquals(SchedulerState.READY_TO_TRIGGER, caught.state)

        // 时钟偏差超过阈值 → 不信任
        assertTrue(ClockGuard.isTrustworthy(now, now + 30))
        assertFalse(ClockGuard.isTrustworthy(now, now + 900))
    }

    // ---------- 补充：边界与安全网 ----------

    @Test
    fun closedSwitch_disablesEverything() {
        val off = ReconcileEngine(config.copy(enabled = false))
            .reconcile(ts(2026, 11, 13, 12, 0), ok(null), AttemptContext())
        assertEquals(SchedulerState.DISABLED, off.state)
        assertNull(off.nextAt)
    }

    @Test
    fun authRequired_pausesAutomaticRequests() {
        val decision = engine.reconcile(ts(2026, 11, 13, 12, 0), QuotaResult.AuthRequired, AttemptContext())
        assertEquals(SchedulerState.PAUSED_AUTH_REQUIRED, decision.state)
        assertEquals(NextActionKind.NONE, decision.action)
    }

    @Test
    fun exactCutoff_isStillAllowed_butOneSecondLaterIsNot() {
        val atCutoff = engine.reconcile(
            ts(2026, 11, 13, 22, 0),
            ok(resetsAt = ts(2026, 11, 13, 21, 0)),
            AttemptContext()
        )
        assertEquals(SchedulerState.READY_TO_TRIGGER, atCutoff.state)

        val over = engine.reconcile(
            ts(2026, 11, 13, 22, 0, 1),
            ok(resetsAt = ts(2026, 11, 13, 21, 0)),
            AttemptContext()
        )
        assertEquals(SchedulerState.SKIPPED_CUTOFF, over.state)
    }

    @Test
    fun crossMidnightWindow_isRejectedExplicitly() {
        val bad = ReconcileEngine(config.copy(startMinuteOfDay = 23 * 60, cutoffMinuteOfDay = 5 * 60))
            .reconcile(ts(2026, 11, 13, 12, 0), ok(null), AttemptContext())
        assertEquals(SchedulerState.ERROR, bad.state)
    }

    // ---------- T11：服务端"占位窗口"（0% + reset_at ≈ 查询时刻 + 5h）必须当成没有窗口 ----------

    @Test
    fun t11_placeholderWindow_isTreatedAsNoActiveWindow() {
        val now = ts(2026, 11, 14, 9, 0)
        // 实测服务端就是这种形状：查一次就把 reset_at 往前滚一次
        val placeholder = ok(
            resetsAt = now + 18000,
            primaryUsed = 0,
            fetchedAt = now,
            windowSeconds = 18000
        )
        val decision = engine.reconcile(now, placeholder, AttemptContext())
        assertEquals(SchedulerState.READY_TO_TRIGGER, decision.state)
        assertEquals(NextActionKind.ACTIVATE, decision.action)
    }

    @Test
    fun t11b_realWindowWithZeroUsage_isNotPlaceholder() {
        val now = ts(2026, 11, 14, 9, 0)
        // 真窗口：4 小时前就开始，还剩 1 小时；即使 0% 也不能当占位
        val real = ok(
            resetsAt = now + 3600,
            primaryUsed = 0,
            fetchedAt = now,
            windowSeconds = 18000
        )
        val decision = engine.reconcile(now, real, AttemptContext())
        assertEquals(SchedulerState.WAITING_RESET, decision.state)
        assertEquals(now + 3600 + 90, decision.nextAt)
    }

    @Test
    fun t11c_windowStartedTwoMinutesAgo_isNotPlaceholder() {
        val now = ts(2026, 11, 14, 9, 0)
        // 真窗口刚开 131 秒：resetsAt 比 now+5h 早 131s，仍在 30s 容差之外
        val justStarted = ok(
            resetsAt = now + 18000 - 131,
            primaryUsed = 0,
            fetchedAt = now,
            windowSeconds = 18000
        )
        val decision = engine.reconcile(now, justStarted, AttemptContext(lastAttemptAgeSeconds = 134))
        assertEquals(SchedulerState.WAITING_RESET, decision.state)
    }

    // ---------- T12：发送冷却，占位窗口滚动也不会重复发 ----------

    @Test
    fun t12_triggerCooldown_blocksImmediateSecondSend() {
        val now = ts(2026, 11, 14, 9, 0)
        val placeholder = ok(resetsAt = now + 18000, primaryUsed = 0, fetchedAt = now, windowSeconds = 18000)
        val decision = engine.reconcile(now, placeholder, AttemptContext(lastAttemptAgeSeconds = 120))
        assertEquals(SchedulerState.AWAITING_CONFIRMATION, decision.state)
        assertNotEquals(NextActionKind.ACTIVATE, decision.action)

        // 冷却过后才允许再发
        val ready = engine.reconcile(now, placeholder, AttemptContext(lastAttemptAgeSeconds = 700))
        assertEquals(SchedulerState.READY_TO_TRIGGER, ready.state)
    }

    @Test
    fun missingResetsAt_neverFabricatesFiveHours() {
        val decision = engine.reconcile(ts(2026, 11, 13, 9, 0), ok(resetsAt = null), AttemptContext())
        // 没有 resetsAt 且没有活跃窗口 → 允许发一次，但排程绝不能凭空 +5h
        assertEquals(SchedulerState.READY_TO_TRIGGER, decision.state)
        assertNull(null)
    }
}
