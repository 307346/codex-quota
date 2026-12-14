package com.fanmeng.codexquota.data

import android.content.Context

internal data class DailyWake(val plannedAt: Long, val receivedAt: Long)

internal object DailyWakeStore {
    private const val NAME = "daily_alarm"
    private const val PLANNED = "planned_at"
    private const val RECEIVED = "received_at"

    fun record(context: Context, plannedAt: Long, receivedAt: Long) {
        if (plannedAt <= 0 || receivedAt <= 0) return
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
            .putLong(PLANNED, plannedAt)
            .putLong(RECEIVED, receivedAt)
            .apply()
    }

    fun latest(context: Context): DailyWake? {
        val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        val values = prefs.all
        val plannedAt = values[PLANNED] as? Long ?: return null
        val receivedAt = values[RECEIVED] as? Long ?: return null
        return DailyWake(plannedAt, receivedAt)
    }
}
