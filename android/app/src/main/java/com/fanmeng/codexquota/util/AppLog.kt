package com.fanmeng.codexquota.util

import android.util.Log
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * 统一日志出口：同时写 logcat（tag=CodexQuota）与内存环形缓冲（UI 可看）。
 * 只记录非敏感信息：账户摘要、百分比、Unix 时间戳、HTTP 状态码；令牌一律不进日志。
 */
object AppLog {
    const val TAG = "CodexQuota"
    private const val CAPACITY = 200
    private val buffer = ArrayDeque<String>(CAPACITY)
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun i(message: String) = append("I", message, null)

    fun w(message: String, error: Throwable? = null) = append("W", message, error)

    fun e(message: String, error: Throwable? = null) = append("E", message, error)

    private fun append(level: String, message: String, error: Throwable?) {
        val line = "${clock.format(Date())} $level $message"
        synchronized(buffer) {
            buffer.addLast(line)
            while (buffer.size > CAPACITY) buffer.removeFirst()
        }
        if (level == "E") Log.e(TAG, message, error) else Log.i(TAG, message)
    }

    fun dump(): String = synchronized(buffer) { buffer.joinToString("\n") }
}
