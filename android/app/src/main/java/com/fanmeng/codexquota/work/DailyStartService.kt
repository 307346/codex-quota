package com.fanmeng.codexquota.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.fanmeng.codexquota.R
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 每日精确闹钟唤醒后立即检查，避免把首轮检查留在后台任务队列里。 */
class DailyStartService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_NOT_STICKY
        val planned = intent?.getLongExtra(EXTRA_PLANNED, 0) ?: 0
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, runningNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } catch (e: RuntimeException) {
            AppLog.w("每日检查前台服务不可用，转交加急任务：${e.javaClass.simpleName}")
            fallback()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        running = true
        scope.launch {
            val powerManager = getSystemService(POWER_SERVICE) as PowerManager
            val wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "CodexQuota:DailyStart"
            )
            try {
                wakeLock.acquire(120_000L)
                AppLog.i("每日检查开始 planned=$planned started=${System.currentTimeMillis() / 1000}")
                val decision = ServiceLocator.coordinator(this@DailyStartService).reconcile("alarm:DAILY_START")
                AppLog.i("每日检查完成 state=${decision.state} next=${decision.nextAt}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("每日检查异常，转交加急任务", e)
                fallback()
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun fallback() =
        ReconcileWorker.enqueue(this, reason = "alarm:DAILY_START", expedited = true)

    private fun runningNotification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "每日额度检查", NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_quota)
            .setContentTitle("正在检查 Codex 额度")
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "codex_quota_daily_check"
        private const val NOTIFICATION_ID = 900
        private const val EXTRA_PLANNED = "planned"

        fun start(context: Context, planned: Long): Boolean {
            val service = Intent(context, DailyStartService::class.java).putExtra(EXTRA_PLANNED, planned)
            return try {
                context.startForegroundService(service) != null
            } catch (e: RuntimeException) {
                AppLog.w("无法启动每日检查服务，转交加急任务：${e.javaClass.simpleName}")
                false
            }
        }
    }
}
