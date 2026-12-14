package com.fanmeng.codexquota.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.util.AppLog
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * 对账执行体。
 *
 * 两种模式：
 *  - **expedited**：闹钟唤醒时用。Doze 下普通 JobScheduler 会被推迟到维护窗口（实测被推迟 2 小时），
 *    所以闹钟路径必须走 expedited（系统按前台服务待遇立即跑），配额用尽时自动降级。
 *  - 普通：开机、网络恢复、配置变更等不紧急的路径。
 */
class ReconcileWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val reason = inputData.getString(KEY_REASON) ?: "worker"
        val startedAt = System.currentTimeMillis()
        AppLog.i("worker 开始 reason=$reason")
        return try {
            ServiceLocator.coordinator(applicationContext).reconcile(reason)
            AppLog.i("worker 完成 reason=$reason 用时=${System.currentTimeMillis() - startedAt}ms")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Exception) {
            AppLog.e("worker 对账失败 reason=$reason: ${t.message}", t)
            if (runAttemptCount >= 3) Result.success() else Result.retry()
        }
    }

    companion object {
        private const val KEY_REASON = "reason"
        private const val UNIQUE_NAME = "codex_quota_reconcile"
        private const val ALARM_WORK_NAME = "codex_quota_alarm_reconcile"

        fun enqueue(context: Context, reason: String, expedited: Boolean = false) {
            val data = Data.Builder().putString(KEY_REASON, reason).build()
            val builder = OneTimeWorkRequestBuilder<ReconcileWorker>()
                .setInputData(data)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)

            if (expedited) {
                builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            val name = if (expedited) ALARM_WORK_NAME else UNIQUE_NAME
            val policy = if (expedited || reason == "network_available") {
                ExistingWorkPolicy.KEEP
            } else {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            }
            WorkManager.getInstance(context).enqueueUniqueWork(name, policy, builder.build())
            AppLog.i("worker 入队 reason=$reason expedited=$expedited")
        }
    }
}
