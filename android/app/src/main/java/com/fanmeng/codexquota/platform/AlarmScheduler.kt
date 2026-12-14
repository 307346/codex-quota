package com.fanmeng.codexquota.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.fanmeng.codexquota.MainActivity
import com.fanmeng.codexquota.data.db.AppDatabase
import com.fanmeng.codexquota.domain.NextActionKind
import com.fanmeng.codexquota.domain.ScheduleSink
import com.fanmeng.codexquota.domain.toEngineConfig
import com.fanmeng.codexquota.receiver.AlarmReceiver
import com.fanmeng.codexquota.util.AppLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 一次性 RTC_WAKEUP 闹钟（绝对 UTC 时间戳）。
 * 每日开始使用系统闹钟。额度复查使用独立的后台闹钟。
 * Android 12+ 未获精确闹钟权限时降级为 setAndAllowWhileIdle。
 */
class AlarmScheduler(private val context: Context) : ScheduleSink {

    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val dailyMutex = Mutex()

    override fun scheduleAt(atEpochSeconds: Long, kind: NextActionKind) {
        val intent = Intent(context, AlarmReceiver::class.java)
            .putExtra(AlarmReceiver.EXTRA_KIND, kind.name)
            .putExtra(AlarmReceiver.EXTRA_AT, atEpochSeconds)
        schedule(atEpochSeconds, FOLLOW_UP_REQUEST_CODE, intent, kind.name)
    }

    suspend fun restoreDailyStart() = dailyMutex.withLock {
        val settings = AppDatabase.get(context).settingsDao().get()
        val daily = dailyIntent()
        val at = settings?.toEngineConfig()?.nextDailyStartAfter(System.currentTimeMillis() / 1000)
        if (at == null) {
            cancel(DAILY_REQUEST_CODE, daily)
        } else {
            daily.putExtra(AlarmReceiver.EXTRA_AT, at)
            schedule(at, DAILY_REQUEST_CODE, daily, "DAILY_START")
        }
    }

    private fun schedule(atEpochSeconds: Long, requestCode: Int, intent: Intent, kind: String) {
        val triggerAtMillis = atEpochSeconds * 1000
        if (triggerAtMillis <= System.currentTimeMillis()) {
            AppLog.w("闹钟时间已过期，立即执行一次 kind=$kind")
        }
        val exact = canScheduleExact()
        fun pending(exact: Boolean) = PendingIntent.getBroadcast(
            context, requestCode, intent.putExtra(AlarmReceiver.EXTRA_EXACT, exact),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            val mode = when {
                exact && requestCode == DAILY_REQUEST_CODE -> {
                    val showApp = PendingIntent.getActivity(
                        context,
                        DAILY_REQUEST_CODE,
                        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, showApp), pending(true))
                    "alarm_clock"
                }
                exact -> {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending(true))
                    "exact_idle"
                }
                else -> {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending(false))
                    "inexact_idle"
                }
            }
            AppLog.i("闹钟已排 kind=$kind at=$atEpochSeconds exact=$exact mode=$mode")
        } catch (e: SecurityException) {
            if (!exact) throw e
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending(false))
            AppLog.w("精确闹钟被拒，降级为非精确：${e.message}", e)
        }
    }

    override fun cancelFollowUp() {
        cancel(FOLLOW_UP_REQUEST_CODE, Intent(context, AlarmReceiver::class.java))
    }

    fun cancelAll() {
        cancelFollowUp()
        cancel(DAILY_REQUEST_CODE, dailyIntent())
    }

    private fun cancel(requestCode: Int, intent: Intent) {
        val pending = PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun dailyIntent() = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_DAILY_START)

    companion object {
        private const val FOLLOW_UP_REQUEST_CODE = 4301
        private const val DAILY_REQUEST_CODE = 4302
    }
}
