package com.fanmeng.codexquota.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.fanmeng.codexquota.MainActivity
import com.fanmeng.codexquota.R
import com.fanmeng.codexquota.domain.NotifySink
import com.fanmeng.codexquota.util.AppLog
import java.util.concurrent.atomic.AtomicInteger

class Notifier(private val context: Context) : NotifySink {

    private val counter = AtomicInteger(1000)

    init {
        createChannelIfNeeded()
    }

    override fun notify(title: String, body: String) {
        val intent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_quota)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(counter.incrementAndGet(), notification)
        } catch (e: SecurityException) {
            AppLog.w("通知权限被拒，跳过：${e.message}")
        }
    }

    fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "额度循环状态",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Codex 额度激活器的状态与结果通知" }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "codex_quota_status"
    }
}
