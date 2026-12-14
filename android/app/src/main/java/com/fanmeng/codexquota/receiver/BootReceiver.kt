package com.fanmeng.codexquota.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fanmeng.codexquota.util.AppLog
import com.fanmeng.codexquota.work.ReconcileWorker

/**
 * 开机恢复（需求 §6 / §9「手机关机、重启」）。
 * 重启后不能假设任何内存状态：全部重新读库、重新查询、重新排闹钟。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        AppLog.i("开机/升级恢复 action=${intent.action}")
        restoreDailyAlarm(context) { ReconcileWorker.enqueue(context, reason = "boot") }
    }
}
