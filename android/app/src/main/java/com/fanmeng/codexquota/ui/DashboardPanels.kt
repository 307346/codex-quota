package com.fanmeng.codexquota.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanmeng.codexquota.data.db.RateLimitSnapshotEntity
import kotlinx.coroutines.delay

@Composable
internal fun ScheduleCard(
    active: Boolean,
    enabled: Boolean,
    canToggle: Boolean,
    status: String,
    nextCheck: Long?,
    zoneId: String,
    startTime: String,
    cutoffTime: String,
    onOpenDetails: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val countdown by produceState("—", active, nextCheck) {
        if (nextCheck == null) {
            value = "—"
        } else {
            do {
                val seconds = (nextCheck - System.currentTimeMillis() / 1000).coerceAtLeast(0)
                value = if (seconds == 0L) "已到期" else "%02d:%02d:%02d".format(
                    seconds / 3600, seconds / 60 % 60, seconds % 60
                )
                if (!active || seconds == 0L) break
                delay(1000)
            } while (true)
        }
    }
    GroupedRows {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("调度状态", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Switch(
                checked = enabled,
                enabled = canToggle,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = "自动循环" }
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tint = if (enabled) colors.tertiary else colors.onSurfaceVariant
            Icon(Icons.Outlined.Info, null, tint = tint, modifier = Modifier.size(17.dp))
            Text(status, color = tint, style = MaterialTheme.typography.titleMedium)
        }
        RowDivider()
        Column(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "额度与调度详情", onClick = onOpenDetails)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScheduleMetric(
                    "下次检查", fmtClock(nextCheck, zoneId), ClockIcon, colors.secondary, Modifier.weight(1f)
                )
                ScheduleMetric("倒计时", countdown, HourglassIcon, colors.primary, Modifier.weight(1f))
                ScheduleMetric(
                    "运行时段", "$startTime–$cutoffTime", Icons.Outlined.DateRange, colors.tertiary,
                    Modifier.weight(1.25f)
                )
            }
            Surface(
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
                shape = MaterialTheme.shapes.small
            ) {
                val note = when {
                    !enabled -> "开启自动循环后按运行计划检查额度"
                    nextCheck != null -> "下次检查 · " + fmtDayTime(nextCheck, zoneId)
                    else -> "当前暂无检查计划"
                }
                Text(
                    note,
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun ScheduleMetric(label: String, value: String, icon: ImageVector, tint: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(13.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@Composable
internal fun UsageCard(
    title: String,
    used: Int?,
    resetsAt: Long?,
    fetchedAt: Long?,
    zoneId: String,
    tint: Color,
    modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    val percent = used?.takeIf { it >= 0 }
    GroupedRows(modifier) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Outlined.Info, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
            }
            Box(
                Modifier.fillMaxWidth().heightIn(min = 88.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(78.dp)) {
                    val strokeWidth = 6.dp.toPx()
                    val inset = strokeWidth / 2
                    val arc = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    drawCircle(tint.copy(alpha = .19f), radius = size.minDimension / 2 - inset, style = arc)
                    val sweep = (percent ?: 0).coerceIn(0, 100) * 3.6f
                    if (sweep > 0f) drawArc(
                        color = tint, startAngle = -90f, sweepAngle = sweep, useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        style = arc
                    )
                }
                Text(
                    percent?.let { "$it%" } ?: "—",
                    color = tint,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 27.sp, fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold
                    )
                )
            }
            Text(
                "官方重置 " + fmtDayTime(resetsAt, zoneId),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            Text(
                "最近更新 " + fmtSmart(fetchedAt, zoneId),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun QuotaTrendCard(snapshots: List<RateLimitSnapshotEntity>, zoneId: String) {
    val points = remember(snapshots) {
        val recent = snapshots.filter {
            it.dataState == "LIVE" && it.fetchedAt > 0 && it.primaryResetsAt > 0 && it.primaryUsedPercent in 0..100
        }
        val latest = recent.firstOrNull()
        if (latest == null) {
            emptyList()
        } else {
            recent.filter { it.accountId == latest.accountId && it.primaryResetsAt == latest.primaryResetsAt }
                .distinctBy { it.fetchedAt }
                .take(12)
                .asReversed()
        }
    }

    GroupedRows {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("五小时用量走势", style = MaterialTheme.typography.titleLarge)
                Text("当前窗口", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (points.size < 2) {
                Text(
                    "当前窗口积累两条额度快照后显示走势",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                QuotaTrendPlot(points, zoneId)
            }
        }
    }
}

@Composable
private fun QuotaTrendPlot(points: List<RateLimitSnapshotEntity>, zoneId: String) {
    val colors = MaterialTheme.colorScheme
    val ceiling = 100
    val first = points.first()
    val last = points.last()
    val duration = (last.fetchedAt - first.fetchedAt).coerceAtLeast(1)

    Row(
        modifier = Modifier.fillMaxWidth().height(104.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            listOf(100, 75, 50, 25, 0).forEach {
                Text("$it%", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        Canvas(
            modifier = Modifier.weight(1f).fillMaxHeight().semantics {
                contentDescription = "${fmtClock(first.fetchedAt, zoneId)} 至 ${fmtClock(last.fetchedAt, zoneId)}，" +
                    "五小时用量从 ${first.primaryUsedPercent}% 到 ${last.primaryUsedPercent}%"
            }
        ) {
            val inset = 5.dp.toPx()
            val plotWidth = (size.width - 2 * inset).coerceAtLeast(1f)
            val plotHeight = (size.height - 2 * inset).coerceAtLeast(1f)
            val floor = inset + plotHeight
            repeat(5) { index ->
                val y = inset + plotHeight * index / 4
                drawLine(colors.outlineVariant, Offset(inset, y), Offset(inset + plotWidth, y))
            }
            val offsets = points.map {
                Offset(
                    x = inset + plotWidth * ((it.fetchedAt - first.fetchedAt).toFloat() / duration),
                    y = floor - plotHeight * it.primaryUsedPercent / ceiling
                )
            }
            val line = Path().apply {
                moveTo(offsets.first().x, offsets.first().y)
                offsets.drop(1).forEach { lineTo(it.x, it.y) }
            }
            val area = Path().apply {
                moveTo(offsets.first().x, floor)
                offsets.forEach { lineTo(it.x, it.y) }
                lineTo(offsets.last().x, floor)
                close()
            }
            drawPath(
                area, Brush.verticalGradient(
                    listOf(colors.primary.copy(alpha = 0.28f), colors.primary.copy(alpha = 0.02f)),
                    endY = floor
                )
            )
            drawPath(line, colors.primary, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            offsets.forEach { point ->
                drawCircle(colors.primary, radius = 2.8.dp.toPx(), center = point)
                drawCircle(colors.surface, radius = 1.6.dp.toPx(), center = point)
            }
        }
    }
    val startLabel = fmtClock(first.fetchedAt, zoneId)
    val endLabel = fmtClock(last.fetchedAt, zoneId)
    val middleLabel = fmtClock(first.fetchedAt + duration / 2, zoneId)
    Row(Modifier.fillMaxWidth().padding(start = 31.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(startLabel, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        if (middleLabel != startLabel && middleLabel != endLabel) {
            Text(middleLabel, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        Text(endLabel, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    }
}
