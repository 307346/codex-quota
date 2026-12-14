package com.fanmeng.codexquota.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fanmeng.codexquota.data.db.RateLimitSnapshotEntity
import com.fanmeng.codexquota.data.db.TriggerAttemptEntity
import com.fanmeng.codexquota.net.CodexApi

@Composable
internal fun AttemptRequestDetails(attempt: TriggerAttemptEntity, zoneId: String, onDismiss: () -> Unit) {
    val httpStatus = attempt.exitStatus?.let { HTTP_STATUS.find(it.trim())?.groupValues?.get(1)?.toIntOrNull() }
    val elapsed = attempt.finishedAt?.minus(attempt.startedAt)?.takeIf { it >= 0 }
    val originalReset = attempt.serverWindowKey.substringAfterLast(':').toLongOrNull()?.takeIf { it > 0 }
    val issue = attemptIssue(attempt, httpStatus)

    RequestDetailsDialog("触发请求详情", "POST", CodexApi.RESPONSES_ENDPOINT, onDismiss) {
        RequestDetailField("触发方式", attemptSourceLabel(attempt.source))
        RequestDetailField("请求结果", attemptResultLabel(attempt.result))
        RequestDetailField("HTTP 状态", httpStatus?.toString() ?: "未记录")
        issue?.let { RequestDetailField("异常说明", it) }
        if (attempt.scheduledAt > 0 && attempt.scheduledAt != attempt.startedAt) {
            RequestDetailField("本次计划时间", fmtEpoch(attempt.scheduledAt, zoneId))
        }
        RequestDetailField("触发开始", fmtEpoch(attempt.startedAt, zoneId))
        RequestDetailField("记录结束", fmtEpoch(attempt.finishedAt, zoneId))
        elapsed?.let { RequestDetailField("处理耗时", "$it 秒") }
        originalReset?.let { RequestDetailField("触发前返回的重置时间", fmtEpoch(it, zoneId)) }
        attempt.confirmedResetAt?.takeIf { it > 0 }?.let {
            RequestDetailField("响应确认的重置时间", fmtEpoch(it, zoneId))
        }
    }
}

@Composable
internal fun SnapshotRequestDetails(snapshot: RateLimitSnapshotEntity, zoneId: String, onDismiss: () -> Unit) {
    RequestDetailsDialog("额度查询详情", "GET", CodexApi.USAGE_ENDPOINT, onDismiss) {
        RequestDetailField("快照时间", fmtEpoch(snapshot.fetchedAt, zoneId))
        RequestDetailField("数据状态", dataStateLabel(snapshot.dataState))
        RequestDetailField("订阅计划", snapshot.planType.ifBlank { "未记录" })
        RequestDetailField("五小时用量", formatUsage(snapshot.primaryUsedPercent))
        RequestDetailField("五小时重置", fmtEpoch(snapshot.primaryResetsAt, zoneId))
        RequestDetailField("每周用量", formatUsage(snapshot.secondaryUsedPercent))
        RequestDetailField("每周重置", fmtEpoch(snapshot.secondaryResetsAt, zoneId))
        RequestDetailField("服务端允许请求", if (snapshot.ordinaryAllowed) "是" else "否")
        RequestDetailField("服务端标记限额", if (snapshot.limitReached) "是" else "否")
    }
}

@Composable
private fun RequestDetailsDialog(
    title: String,
    method: String,
    endpoint: String,
    onDismiss: () -> Unit,
    fields: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(method, style = MaterialTheme.typography.titleMedium)
                        SelectionContainer { Text(endpoint, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                fields()
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}

@Composable
private fun RequestDetailField(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label, Modifier.weight(0.42f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value, Modifier.weight(0.58f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End
        )
    }
}

internal fun attemptSourceLabel(source: String): String = when (source) {
    "AUTO" -> "自动触发"
    "MANUAL" -> "手动触发"
    else -> source
}

internal fun attemptResultLabel(result: String): String = when (result) {
    "SUCCESS" -> "成功"
    "IN_FLIGHT" -> "进行中"
    "HTTP_ERROR" -> "失败"
    "NETWORK_ERROR" -> "网络错误"
    "SKIPPED" -> "已跳过"
    "REJECTED" -> "已拒绝"
    else -> result
}

private val HTTP_STATUS = Regex("^HTTP(?:/\\d+(?:\\.\\d+)?)?\\s+([1-5]\\d{2})(?:\\s|$)", RegexOption.IGNORE_CASE)

private fun attemptIssue(attempt: TriggerAttemptEntity, httpStatus: Int?): String? {
    if (attempt.result == "NETWORK_ERROR") {
        val error = attempt.errorCode.orEmpty().lowercase()
        return when {
            error == "process_died" -> "应用进程中断，未取得请求结果"
            "timeout" in error || "timed out" in error -> "网络连接或读取响应超时"
            "unable to resolve host" in error || "no address associated" in error -> "域名解析失败"
            "failed to connect" in error || "network is unreachable" in error -> "无法连接到服务端"
            "connection reset" in error -> "连接已中断"
            else -> "未取得可用的网络响应"
        }
    }
    return when {
        httpStatus == 401 -> "服务端要求重新认证"
        httpStatus == 403 -> "服务端拒绝访问"
        httpStatus == 429 -> "服务端限制了当前请求"
        httpStatus != null && httpStatus >= 500 -> "服务端返回错误"
        attempt.result == "HTTP_ERROR" || attempt.result == "REJECTED" -> "请求未成功完成"
        else -> null
    }
}
