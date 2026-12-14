package com.fanmeng.codexquota.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fanmeng.codexquota.util.AppLog
import com.fanmeng.codexquota.work.ReconcileWorker

/**
 * 用户改系统时间 / 换时区（需求 §6、§9）。
 * 每日开始与截止都按配置时区计算，所以时区一变必须立刻重排。
 */
class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" -> {
                AppLog.i("时间/时区变化 action=${intent.action}，重新对账")
                restoreDailyAlarm(context) { ReconcileWorker.enqueue(context, reason = "time_changed") }
            }
        }
    }
}
