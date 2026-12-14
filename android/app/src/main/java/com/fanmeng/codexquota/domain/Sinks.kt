package com.fanmeng.codexquota.domain

/** 对账后的复查闹钟。每日开始闹钟独立管理。 */
interface ScheduleSink {
    fun scheduleAt(atEpochSeconds: Long, kind: NextActionKind)
    fun cancelFollowUp()
}

/** 通知出口：状态变化与结果。 */
interface NotifySink {
    fun notify(title: String, body: String)
}
