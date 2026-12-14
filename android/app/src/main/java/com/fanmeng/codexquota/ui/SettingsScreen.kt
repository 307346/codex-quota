package com.fanmeng.codexquota.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.work.ReconcileWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember(context) { ServiceLocator.database(context) }
    val alarms = remember(context) { ServiceLocator.alarmInstance(context) }
    val scope = rememberCoroutineScope()
    val settings by db.settingsDao().observe().collectAsState(null)

    var start by rememberSaveable(settings?.startLocalTime) { mutableStateOf(settings?.startLocalTime ?: "05:00") }
    var cutoff by rememberSaveable(settings?.cutoffLocalTime) { mutableStateOf(settings?.cutoffLocalTime ?: "22:00") }
    var zone by rememberSaveable(settings?.timezoneId) { mutableStateOf(settings?.timezoneId ?: "Asia/Shanghai") }
    var buffer by rememberSaveable(settings?.bufferSeconds) { mutableIntStateOf(settings?.bufferSeconds ?: 90) }
    var weekly by rememberSaveable(settings?.weeklySafetyThreshold) { mutableIntStateOf(settings?.weeklySafetyThreshold ?: 95) }
    var catchUp by rememberSaveable(settings?.missedExecutionPolicy) {
        mutableStateOf(settings?.missedExecutionPolicy != "SKIP")
    }
    var message by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var editor by rememberSaveable { mutableStateOf<SettingsEditor?>(null) }
    var exactGranted by remember { mutableStateOf(alarms.canScheduleExact()) }
    var exemptFromBatteryOptimization by remember { mutableStateOf(batteryExempt(context)) }

    LifecycleResumeEffect(Unit) {
        exactGranted = alarms.canScheduleExact()
        exemptFromBatteryOptimization = batteryExempt(context)
        onPauseOrDispose { }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val colors = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回额度", tint = colors.primary)
            }
            Text(
                "设置",
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineMedium
            )
            IconButton(onClick = { editor = SettingsEditor.PERMISSIONS }) {
                Icon(Icons.Outlined.Settings, "系统权限", tint = colors.primary)
            }
        }
        CredentialsSection(settings?.activeCredentialId)

        GroupedRows {
            CardHeading("调度设置", Icons.Outlined.DateRange)
            EditableRow("每日开始时间", start, ClockIcon) { editor = SettingsEditor.START }
            RowDivider()
            EditableRow("每日截止时间", cutoff, ClockIcon) { editor = SettingsEditor.CUTOFF }
            RowDivider()
            EditableRow("时区", if (zone == "Asia/Shanghai") "北京时间" else zone, Icons.Outlined.Place) {
                editor = SettingsEditor.ZONE
            }
            RowDivider()
            EditableRow("重置后等待时间", "$buffer 秒", HourglassIcon) { editor = SettingsEditor.BUFFER }
            RowDivider()
            EditableRow("周用量阈值", "$weekly%", QuotaIcon) { editor = SettingsEditor.THRESHOLD }
            RowDivider()
            DetailRow(
                "错过执行时补跑",
                leading = { Icon(Icons.Outlined.Refresh, null, tint = MaterialTheme.colorScheme.primary) }
            ) {
                Switch(checked = catchUp, onCheckedChange = { catchUp = it })
            }
            RowDivider()
            Button(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.small,
                enabled = !saving && settings != null,
                onClick = {
                    val startMinute = SchedulerDefaults.parseMinute(start)
                    val cutoffMinute = SchedulerDefaults.parseMinute(cutoff)
                    if (startMinute == null || cutoffMinute == null || startMinute >= cutoffMinute) {
                        message = "开始时间必须早于截止时间"
                        return@Button
                    }
                    saving = true
                    scope.launch {
                        try {
                            val current = db.settingsDao().get() ?: return@launch
                            db.settingsDao().upsert(
                                current.copy(
                                    startLocalTime = start,
                                    cutoffLocalTime = cutoff,
                                    timezoneId = zone,
                                    bufferSeconds = buffer,
                                    weeklySafetyThreshold = weekly,
                                    missedExecutionPolicy = if (catchUp) "CATCH_UP" else "SKIP",
                                    updatedAt = System.currentTimeMillis() / 1000
                                )
                            )
                            alarms.restoreDailyStart()
                            ReconcileWorker.enqueue(context, reason = "settings_changed")
                            message = "运行计划已保存"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            message = "保存或重排计划失败，请重试"
                        } finally {
                            saving = false
                        }
                    }
                }
            ) { Text(if (saving) "正在保存" else "保存并重排计划") }
        }

        if (message.isNotBlank()) InlineMessage(message)
        GroupedRows {
            CardHeading("权限状态", ShieldIcon)
            PermissionRow("精确闹钟", ClockIcon, exactGranted, "已授权", "待授权")
            RowDivider()
            PermissionRow("电池优化", BatteryIcon, exemptFromBatteryOptimization, "已排除优化", "优化中")
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                shape = MaterialTheme.shapes.small,
                onClick = { editor = SettingsEditor.PERMISSIONS }
            ) { Text("管理系统权限") }
        }
    }

    when (editor) {
        SettingsEditor.START -> WheelTimeDialog("每日开始时间", start, onDismiss = { editor = null }) {
            start = it
            editor = null
        }
        SettingsEditor.CUTOFF -> WheelTimeDialog("每日截止时间", cutoff, onDismiss = { editor = null }) {
            cutoff = it
            editor = null
        }
        SettingsEditor.ZONE -> ZoneDialog(zone, onDismiss = { editor = null }) {
            zone = it
            editor = null
        }
        SettingsEditor.BUFFER -> NumberDialog(
            "重置缓冲", "等待额度重置后，再延迟这段时间复查。", buffer, " 秒", 0..600, 30,
            onDismiss = { editor = null }
        ) {
            buffer = it
            editor = null
        }
        SettingsEditor.THRESHOLD -> NumberDialog(
            "周用量阈值", "达到这个阈值时暂停自动请求。", weekly, "%", 50..100, 5,
            onDismiss = { editor = null }
        ) {
            weekly = it
            editor = null
        }
        SettingsEditor.PERMISSIONS -> AlertDialog(
            onDismissRequest = { editor = null },
            title = { Text("系统权限") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (exactGranted) "精确闹钟已允许" else "精确闹钟待授权")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactGranted) {
                        OutlinedButton(onClick = {
                            openPermission(context, AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                        }) { Text("申请精确闹钟") }
                    }
                    Text(if (exemptFromBatteryOptimization) "已排除电池优化" else "电池优化可能推迟后台任务")
                    if (!exemptFromBatteryOptimization) {
                        OutlinedButton(onClick = {
                            openPermission(context, AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        }) { Text("关闭电池优化") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editor = null }) { Text("完成") } }
        )
        null -> Unit
    }
}

private enum class SettingsEditor { START, CUTOFF, ZONE, BUFFER, THRESHOLD, PERMISSIONS }

@Composable
private fun PermissionRow(title: String, icon: ImageVector, ready: Boolean, readyLabel: String, otherLabel: String) {
    val colors = MaterialTheme.colorScheme
    DetailRow(
        title,
        leading = { Icon(icon, null, tint = if (ready) colors.primary else colors.secondary) }
    ) {
        StatusPill(
            if (ready) readyLabel else otherLabel,
            if (ready) colors.tertiaryContainer else colors.secondaryContainer,
            if (ready) colors.onTertiaryContainer else colors.onSecondaryContainer
        )
    }
}

@Composable
private fun EditableRow(title: String, value: String, icon: ImageVector, onClick: () -> Unit) {
    DetailRow(
        title,
        leading = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.bodyMedium)
            RowArrow()
        }
    }
}

@Composable
private fun RowArrow() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)
    )
}

@Composable
private fun ZoneDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    val valid = remember(value) { runCatching { ZoneId.of(value.trim()) }.isSuccess }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("时区") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("IANA 时区") },
                supportingText = { Text(if (valid) "例如 Asia/Shanghai" else "请输入有效的时区") },
                singleLine = true,
                isError = !valid
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value.trim()) }, enabled = valid) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun NumberDialog(
    title: String, description: String, initial: Int, unit: String, range: IntRange, step: Int,
    onDismiss: () -> Unit, onConfirm: (Int) -> Unit
) {
    var value by rememberSaveable { mutableIntStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(description)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(onClick = { value = (value - step).coerceIn(range) }, enabled = value > range.first) {
                        Text("减少")
                    }
                    Text("$value$unit", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { value = (value + step).coerceIn(range) }, enabled = value < range.last) {
                        Text("增加")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun batteryExempt(context: Context): Boolean =
    (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .isIgnoringBatteryOptimizations(context.packageName)

private fun openPermission(context: Context, action: String) {
    val intent = Intent(action).setData(Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(intent) }
}

object SchedulerDefaults {
    fun parseMinute(text: String): Int? {
        val parts = text.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatMinute(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)
}
