package com.fanmeng.codexquota.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.data.DailyWakeStore
import com.fanmeng.codexquota.domain.Decision
import com.fanmeng.codexquota.domain.RefreshDebouncer
import com.fanmeng.codexquota.util.AppLog
import com.fanmeng.codexquota.work.ReconcileWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun DashboardScreen(active: Boolean, onOpenHistory: () -> Unit) {
    val context = LocalContext.current
    val db = remember(context) { ServiceLocator.database(context) }
    val coordinator = remember(context) { ServiceLocator.coordinator(context) }
    val alarms = remember(context) { ServiceLocator.alarmInstance(context) }
    val scope = rememberCoroutineScope()

    val settings by db.settingsDao().observe().collectAsState(null)
    val snapshots by remember(db) { db.snapshotDao().observeRecent(30) }.collectAsState(emptyList())
    val snapshot = snapshots.firstOrNull()
    val schedule by db.scheduleStateDao().observe().collectAsState(null)
    val attempts by db.attemptDao().observeRecent(3).collectAsState(emptyList())
    var lastAutoRefresh by rememberSaveable { mutableStateOf(0L) }
    var busy by remember { mutableStateOf(false) }
    var savingSwitch by remember { mutableStateOf(false) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var exactAlarmAllowed by remember { mutableStateOf(alarms.canScheduleExact()) }

    LifecycleResumeEffect(active) {
        if (active) {
            exactAlarmAllowed = alarms.canScheduleExact()
            scope.launch {
                val now = System.currentTimeMillis() / 1000
                if (RefreshDebouncer(45).shouldRefresh(lastAutoRefresh.takeIf { it > 0 }, now)) {
                    lastAutoRefresh = now
                    val decision = coordinator.refreshQuotaOnly("foreground")
                    AppLog.i("前台自动查询 -> ${decision.state}")
                }
            }
        }
        onPauseOrDispose { }
    }

    fun performAction(action: suspend () -> Decision) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val decision = action()
                message = "${stateLabel(decision.state.name)} · ${decision.reason}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "操作失败，请重试"
                AppLog.e("首页操作失败", e)
            } finally {
                busy = false
            }
        }
    }

    val zoneId = settings?.timezoneId ?: "Asia/Shanghai"
    val enabled = settings?.enabled == true
    val state = schedule?.state ?: "DISABLED"
    val nextCheck = schedule?.nextCheckAt?.takeIf { enabled && it > 0 }
    val startTime = settings?.startLocalTime ?: "05:00"
    val cutoffTime = settings?.cutoffLocalTime ?: "22:00"

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("额度", Modifier.padding(horizontal = 16.dp)) {
            IconButton(
                onClick = { performAction { coordinator.refreshQuotaOnly("manual_refresh") } },
                enabled = !busy
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "查额度", tint = MaterialTheme.colorScheme.primary)
            }
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ScheduleCard(
                active = active,
                enabled = enabled,
                canToggle = settings != null && !savingSwitch,
                status = stateLabel(state),
                nextCheck = nextCheck,
                zoneId = zoneId,
                startTime = startTime,
                cutoffTime = cutoffTime,
                onOpenDetails = { detailsOpen = true },
                onToggle = { checked ->
                    savingSwitch = true
                    scope.launch {
                        try {
                            val current = db.settingsDao().get() ?: return@launch
                            db.settingsDao().upsert(
                                current.copy(enabled = checked, updatedAt = System.currentTimeMillis() / 1000)
                            )
                            if (checked) {
                                alarms.restoreDailyStart()
                                ReconcileWorker.enqueue(context, reason = "enabled")
                            } else {
                                alarms.cancelAll()
                            }
                            message = if (checked) "自动循环已开启" else "自动循环已关闭"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = "更新自动循环失败，请重试"
                            AppLog.e("更新自动循环失败", e)
                        } finally {
                            savingSwitch = false
                        }
                    }
                }
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UsageCard(
                    "五小时额度", snapshot?.primaryUsedPercent, snapshot?.primaryResetsAt, snapshot?.fetchedAt,
                    zoneId, MaterialTheme.colorScheme.primary, Modifier.weight(1f)
                )
                UsageCard(
                    "每周额度", snapshot?.secondaryUsedPercent, snapshot?.secondaryResetsAt, snapshot?.fetchedAt,
                    zoneId, MaterialTheme.colorScheme.secondary, Modifier.weight(1f)
                )
            }
            snapshot?.dataState?.takeIf { it != "LIVE" }?.let { InlineMessage(dataStateLabel(it)) }

            QuotaTrendCard(snapshots, zoneId)
            GroupedRows {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    SectionHeading("最近执行记录") {
                        TextButton(onClick = onOpenHistory) {
                            Text("查看全部")
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                if (attempts.isEmpty()) DetailRow("暂无触发记录")
                attempts.forEachIndexed { index, attempt ->
                    if (index > 0) RowDivider()
                    AttemptRow(attempt, zoneId, compact = true)
                }
            }

            if (message.isNotBlank()) InlineMessage(message)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val padding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    contentPadding = padding,
                    enabled = !busy,
                    onClick = { performAction { coordinator.refreshQuotaOnly("manual_refresh") } }
                ) { Text("查额度") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    contentPadding = padding,
                    enabled = !busy,
                    onClick = { performAction { coordinator.reconcile("manual") } }
                ) { Text("手动对账") }
                Button(
                    modifier = Modifier.weight(1f),
                    contentPadding = padding,
                    enabled = !busy,
                    onClick = { performAction { coordinator.forceTrigger() } }
                ) { Text("强制请求") }
            }
            TextButton(onClick = { detailsOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("额度与调度详情")
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(16.dp))
            }
        }
    }

    if (detailsOpen) {
        val lastWake = remember(context) { DailyWakeStore.latest(context) }
        AlertDialog(
            onDismissRequest = { detailsOpen = false },
            title = { Text("额度与调度详情") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("上次每日闹钟", style = MaterialTheme.typography.titleMedium)
                    if (lastWake == null) {
                        Text("暂无到达记录")
                    } else {
                        Text("计划 · ${fmtEpoch(lastWake.plannedAt, zoneId)}")
                        Text("实际收到 · ${fmtEpoch(lastWake.receivedAt, zoneId)}")
                    }
                    snapshot?.let {
                        Text("订阅计划 · ${it.planType}")
                        Text(if (it.ordinaryAllowed) "服务端允许请求" else "服务端暂未开放额度")
                    }
                    Text(if (exactAlarmAllowed) "精确闹钟已允许" else "精确闹钟待授权")
                    settings?.let {
                        Text("重置缓冲 · ${it.bufferSeconds} 秒")
                        Text("周用量阈值 · ${it.weeklySafetyThreshold}%")
                        Text(if (it.missedExecutionPolicy == "CATCH_UP") "错过补跑已开启" else "错过补跑已关闭")
                    }
                    schedule?.let {
                        Text("下次动作 · ${actionLabel(it.nextActionKind)}")
                        Text("上次对账 · ${fmtEpoch(it.lastReconcileAt, zoneId)}")
                        if (it.reason.isNotBlank()) Text(it.reason)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detailsOpen = false }) { Text("完成") } }
        )
    }
}
