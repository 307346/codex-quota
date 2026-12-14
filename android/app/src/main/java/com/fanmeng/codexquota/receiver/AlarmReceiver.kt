package com.fanmeng.codexquota.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.data.DailyWakeStore
import com.fanmeng.codexquota.util.AppLog
import com.fanmeng.codexquota.work.DailyStartService
import com.fanmeng.codexquota.work.ReconcileWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 每日开始闹钟先交给短时服务，再重排次日闹钟。额度复查仍交给 WorkManager。
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduledAt = intent.getLongExtra(EXTRA_AT, 0)
        val receivedAt = System.currentTimeMillis() / 1000
        if (intent.action == ACTION_DAILY_START) {
            DailyWakeStore.record(context, scheduledAt, receivedAt)
            AppLog.i("每日开始闹钟收到 planned=$scheduledAt received=$receivedAt")
            if (!intent.getBooleanExtra(EXTRA_EXACT, false) || !DailyStartService.start(context, scheduledAt)) {
                ReconcileWorker.enqueue(context, reason = "alarm:DAILY_START", expedited = true)
            }
            restoreDailyAlarm(context)
            return
        }
        val kind = intent.getStringExtra(EXTRA_KIND) ?: "CHECK"
        AppLog.i("闹钟触发 kind=$kind planned=$scheduledAt received=$receivedAt")
        ReconcileWorker.enqueue(context, reason = "alarm:$kind", expedited = true)
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_AT = "scheduled_at"
        const val EXTRA_EXACT = "exact"
        const val ACTION_DAILY_START = "com.fanmeng.codexquota.action.DAILY_START"
    }
}

internal fun BroadcastReceiver.restoreDailyAlarm(context: Context, onRestored: () -> Unit = {}) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
        try {
            ServiceLocator.alarmInstance(context.applicationContext).restoreDailyStart()
        } catch (e: Exception) {
            AppLog.e("恢复每日开始闹钟失败", e)
        } finally {
            try {
                onRestored()
            } finally {
                pending.finish()
            }
        }
    }
}
