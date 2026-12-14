package com.fanmeng.codexquota.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun dateLabel(date: LocalDate, today: LocalDate): String {
    val monthDay = "${date.monthValue} 月 ${date.dayOfMonth} 日"
    return if (date.year == today.year) monthDay else "${date.year} 年 $monthDay"
}

internal fun fmtDayTime(seconds: Long?, zoneId: String): String {
    if (seconds == null || seconds <= 0) return "—"
    return "${fmtRelativeDay(seconds, zoneId)} ${fmtClock(seconds, zoneId)}"
}

internal fun fmtRelativeDay(seconds: Long, zoneId: String): String {
    val zone = ZoneId.of(zoneId)
    val date = Instant.ofEpochSecond(seconds).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> dateLabel(date, today)
    }
}

fun fmtEpoch(seconds: Long?, zoneId: String = ZoneId.systemDefault().id): String {
    if (seconds == null || seconds <= 0) return "—"
    return Instant.ofEpochSecond(seconds).atZone(ZoneId.of(zoneId)).format(FULL)
}

fun fmtClock(seconds: Long?, zoneId: String = ZoneId.systemDefault().id): String {
    if (seconds == null || seconds <= 0) return "—"
    return Instant.ofEpochSecond(seconds).atZone(ZoneId.of(zoneId)).format(CLOCK)
}

/** 同一天只显示 HH:mm，跨天补上 MM-dd。 */
fun fmtSmart(seconds: Long?, zoneId: String = ZoneId.systemDefault().id): String {
    if (seconds == null || seconds <= 0) return "—"
    val zone = ZoneId.of(zoneId)
    val target = Instant.ofEpochSecond(seconds).atZone(zone)
    val today = Instant.now().atZone(zone).toLocalDate()
    return if (target.toLocalDate() == today) target.format(CLOCK)
    else target.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}

fun fmtRemaining(target: Long?, now: Long = System.currentTimeMillis() / 1000): String {
    if (target == null || target <= 0) return "—"
    val delta = target - now
    if (delta <= 0) return "已到期"
    val h = delta / 3600
    val m = (delta % 3600) / 60
    return when {
        h > 0 -> "${h}小时${m}分"
        m > 0 -> "${m}分${delta % 60}秒"
        else -> "${delta}秒"
    }
}

fun stateLabel(state: String): String = when (state) {
    "DISABLED" -> "已关闭"
    "WAITING_START" -> "等待今日开始"
    "CHECKING_QUOTA" -> "查询额度中"
    "WAITING_RESET" -> "等待额度重置"
    "READY_TO_TRIGGER" -> "可以触发"
    "TRIGGERING" -> "发送中"
    "AWAITING_CONFIRMATION" -> "等待确认"
    "PAUSED_WEEKLY_LIMIT" -> "周额度暂停"
    "PAUSED_AUTH_REQUIRED" -> "需要重新登录"
    "RETRY_QUERY" -> "查询失败重试"
    "SKIPPED_CUTOFF" -> "今日已跳过"
    "ERROR" -> "配置错误"
    else -> state
}

fun actionLabel(action: String): String = when (action) {
    "ACTIVATE" -> "激活（真实请求）"
    "CHECK" -> "检查（只查额度）"
    "WAIT_TOMORROW" -> "等待明天"
    else -> "无"
}

fun dataStateLabel(state: String?): String = when (state) {
    "LIVE" -> "实时"
    "CACHE" -> "缓存"
    "STALE" -> "已过期"
    "FAILED" -> "查询失败"
    else -> "未知"
}
