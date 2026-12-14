package com.fanmeng.codexquota.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanmeng.codexquota.ServiceLocator
import com.fanmeng.codexquota.data.db.RateLimitSnapshotEntity
import com.fanmeng.codexquota.data.db.TriggerAttemptEntity
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class HistoryTab(val title: String) {
    ATTEMPTS("触发记录"),
    SNAPSHOTS("额度快照")
}

private class HistorySwipeBoundary(private val pager: PagerState) : NestedScrollConnection {
    private fun atAttempts(): Boolean =
        pager.settledPage == HistoryTab.ATTEMPTS.ordinal && pager.currentPage == HistoryTab.ATTEMPTS.ordinal

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // 从触发记录开始右滑时，由主页面继续处理历史分页器用剩的位移。
        if (source == NestedScrollSource.UserInput && atAttempts() && available.x > 0f) return Offset.Zero
        return Offset(available.x, 0f)
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (atAttempts() && available.x > 0f) return Velocity.Zero
        return Velocity(available.x, 0f)
    }
}

@Composable
internal fun HistoryScreen() {
    val context = LocalContext.current
    val db = remember(context) { ServiceLocator.database(context) }
    val settings by db.settingsDao().observe().collectAsState(null)
    val zoneId = settings?.timezoneId ?: "Asia/Shanghai"
    val attempts by remember(db) { db.attemptDao().observeRecent(30) }.collectAsState(null)
    val snapshots by remember(db) { db.snapshotDao().observeRecent(20) }.collectAsState(null)
    val pager = rememberPagerState { HistoryTab.entries.size }
    val scope = rememberCoroutineScope()
    val attemptList = rememberLazyListState()
    val snapshotList = rememberLazyListState()
    val swipeBoundary = remember(pager) { HistorySwipeBoundary(pager) }
    var attemptDetailId by rememberSaveable { mutableStateOf<String?>(null) }
    var snapshotDetailId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) { ScreenHeader("历史") }
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistoryTab.entries.forEach { entry ->
                val selected = pager.currentPage == entry.ordinal
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = if (selected) colors.primary else colors.surfaceContainer,
                    contentColor = if (selected) colors.onPrimary else colors.onSurface,
                    shadowElevation = if (selected) 3.dp else 0.dp,
                    border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant)
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = selected, role = Role.Tab) {
                                scope.launch { pager.animateScrollToPage(entry.ordinal) }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (entry == HistoryTab.ATTEMPTS) QuotaIcon else Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(entry.title, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().weight(1f).nestedScroll(swipeBoundary)
        ) { page ->
            if (page == HistoryTab.ATTEMPTS.ordinal) {
                attempts?.let { records ->
                    DatedHistory(records, attemptList, zoneId, "暂无触发记录", TriggerAttemptEntity::startedAt) {
                        AttemptRow(it, zoneId, onOpenDetails = { attemptDetailId = it.attemptId })
                    }
                }
            } else {
                snapshots?.let { records ->
                    DatedHistory(records, snapshotList, zoneId, "暂无额度快照", RateLimitSnapshotEntity::fetchedAt) {
                        SnapshotRow(it, zoneId, onOpenDetails = { snapshotDetailId = it.id })
                    }
                }
            }
        }
    }

    attemptDetailId?.let { selected ->
        attempts?.firstOrNull { it.attemptId == selected }?.let {
            AttemptRequestDetails(it, zoneId) { attemptDetailId = null }
        }
    }
    snapshotDetailId?.let { selected ->
        snapshots?.firstOrNull { it.id == selected }?.let {
            SnapshotRequestDetails(it, zoneId) { snapshotDetailId = null }
        }
    }
}

@Composable
private fun <T> DatedHistory(
    rows: List<T>,
    listState: LazyListState,
    zoneId: String,
    emptyText: String,
    timestamp: (T) -> Long,
    rowContent: @Composable (T) -> Unit
) {
    val zone = remember(zoneId) { ZoneId.of(zoneId) }
    val today = LocalDate.now(zone)
    val groups = remember(rows, zone) {
        rows.groupBy { Instant.ofEpochSecond(timestamp(it)).atZone(zone).toLocalDate() }.entries.toList()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        if (groups.isEmpty()) {
            item { GroupedRows { DetailRow(emptyText) } }
        }
        items(groups, key = { it.key.toEpochDay() }) { (date, entries) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val dateText = dateLabel(date, today)
                val heading = when (date) {
                    today -> "今天 · $dateText"
                    today.minusDays(1) -> "昨天 · $dateText"
                    else -> dateText
                }
                val colors = MaterialTheme.colorScheme
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(width = 4.dp, height = 18.dp).background(colors.primary, CircleShape))
                    Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Text(
                        "共 " + entries.size + " 条",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant
                    )
                }
                entries.forEach { entry -> rowContent(entry) }
            }
        }
    }
}

@Composable
internal fun AttemptRow(
    attempt: TriggerAttemptEntity,
    zoneId: String,
    compact: Boolean = false,
    onOpenDetails: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val result = attemptResultLabel(attempt.result)
    val (badgeColor, badgeText) = when (attempt.result) {
        "SUCCESS" -> colors.tertiaryContainer to colors.onTertiaryContainer
        "HTTP_ERROR", "NETWORK_ERROR", "REJECTED" -> colors.errorContainer to colors.onErrorContainer
        else -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    val source = attemptSourceLabel(attempt.source)
    val time = if (compact) fmtDayTime(attempt.startedAt, zoneId) else clockWithSeconds(attempt.startedAt, zoneId)
    val row: @Composable () -> Unit = {
        val click = if (onOpenDetails == null) Modifier else Modifier.clickable(
            role = Role.Button, onClickLabel = "查看触发请求详情", onClick = onOpenDetails
        )
        Row(
            Modifier.fillMaxWidth().then(click).heightIn(min = if (compact) 48.dp else 58.dp)
                .padding(horizontal = 13.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(time, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            Box(Modifier.width(1.dp).height(21.dp).background(colors.outlineVariant))
            if (!compact) {
                Icon(
                    Icons.Outlined.Refresh, null,
                    tint = if (attempt.source == "MANUAL") colors.secondary else colors.primary,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(source, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            StatusPill(result, badgeColor, badgeText)
            if (!compact) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
    if (compact) row() else GroupedRows { row() }
}

@Composable
private fun SnapshotRow(snapshot: RateLimitSnapshotEntity, zoneId: String, onOpenDetails: () -> Unit) {
    val colors = MaterialTheme.colorScheme

    GroupedRows {
        Row(
            Modifier.fillMaxWidth().clickable(
                role = Role.Button,
                onClickLabel = "查看额度查询详情",
                onClick = onOpenDetails
            ).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(shape = CircleShape, color = colors.primaryContainer, contentColor = colors.primary) {
                Icon(Icons.Outlined.Search, null, Modifier.padding(8.dp).size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        fmtClock(snapshot.fetchedAt, zoneId) + " 查询",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                    )
                    if (snapshot.dataState != "LIVE") {
                        Text(
                            dataStateLabel(snapshot.dataState),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    SnapshotUsage("五小时用量", snapshot.primaryUsedPercent, colors.primary, Modifier.weight(1f))
                    SnapshotUsage("每周用量", snapshot.secondaryUsedPercent, colors.secondary, Modifier.weight(1f))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(ClockIcon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(12.dp))
                    Text(
                        "五小时重置 " + fmtDayTime(snapshot.primaryResetsAt, zoneId),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            Surface(shape = CircleShape, color = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.padding(4.dp).size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun SnapshotUsage(label: String, percent: Int, tint: Color, modifier: Modifier) {
    val style = MaterialTheme.typography.labelMedium
    val inlineWidth = with(LocalDensity.current) { 88.sp.toDp() } + 30.dp
    BoxWithConstraints(modifier) {
        if (maxWidth >= inlineWidth) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = tint, style = style)
                SnapshotProgress(percent, tint, Modifier.weight(1f))
                Text(formatUsage(percent), color = tint, style = style)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, Modifier.weight(1f), color = tint, style = style)
                    Text(formatUsage(percent), color = tint, style = style)
                }
                SnapshotProgress(percent, tint, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SnapshotProgress(percent: Int, tint: Color, modifier: Modifier) {
    LinearProgressIndicator(
        progress = { percent.coerceIn(0, 100) / 100f },
        modifier = modifier.height(5.dp),
        color = tint,
        trackColor = tint.copy(alpha = .13f),
        gapSize = 0.dp,
        drawStopIndicator = {}
    )
}

internal fun formatUsage(percent: Int): String = if (percent < 0) "—" else "$percent%"
private val HistoryClock = DateTimeFormatter.ofPattern("HH:mm:ss")

private fun clockWithSeconds(time: Long, zoneId: String): String =
    Instant.ofEpochSecond(time).atZone(ZoneId.of(zoneId)).format(HistoryClock)
