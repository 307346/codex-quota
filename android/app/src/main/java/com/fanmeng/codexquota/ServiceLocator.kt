package com.fanmeng.codexquota

import android.content.Context
import com.fanmeng.codexquota.data.CredentialRepository
import com.fanmeng.codexquota.data.CredentialStore
import com.fanmeng.codexquota.data.QuotaRepository
import com.fanmeng.codexquota.data.db.AppDatabase
import com.fanmeng.codexquota.domain.SchedulerCoordinator
import com.fanmeng.codexquota.platform.AlarmScheduler
import com.fanmeng.codexquota.platform.Notifier

/**
 * 极简服务定位器：只有一个进程、一个数据库、一个协调器。
 * 目的不是"架构好看"，而是让 Activity / Worker / Receiver 拿到同一份实例，避免并发重复提交。
 */
object ServiceLocator {

    @Volatile
    private var coordinator: SchedulerCoordinator? = null

    @Volatile
    private var notifier: Notifier? = null

    @Volatile
    private var alarmScheduler: AlarmScheduler? = null

    fun database(context: Context): AppDatabase = AppDatabase.get(context)

    fun credentialStore(context: Context): CredentialStore = CredentialStore(context)

    fun credentialRepository(context: Context): CredentialRepository =
        CredentialRepository(credentialStore(context), database(context).credentialDao())

    fun quotaRepository(context: Context): QuotaRepository = QuotaRepository(database(context))

    fun notifierInstance(context: Context): Notifier =
        notifier ?: synchronized(this) { notifier ?: Notifier(context.applicationContext).also { notifier = it } }

    fun alarmInstance(context: Context): AlarmScheduler =
        alarmScheduler ?: synchronized(this) {
            alarmScheduler ?: AlarmScheduler(context.applicationContext).also { alarmScheduler = it }
        }

    fun coordinator(context: Context): SchedulerCoordinator =
        coordinator ?: synchronized(this) {
            coordinator ?: SchedulerCoordinator(
                db = database(context),
                credentials = credentialRepository(context),
                quota = quotaRepository(context),
                scheduleSink = alarmInstance(context),
                notifySink = notifierInstance(context)
            ).also { coordinator = it }
        }
}
