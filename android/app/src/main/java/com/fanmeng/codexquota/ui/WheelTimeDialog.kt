package com.fanmeng.codexquota.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val WheelCycles = 1000
private val ColumnGap = 24.dp

@Composable
internal fun WheelTimeDialog(
    title: String,
    value: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val initial = SchedulerDefaults.parseMinute(value) ?: 0
    val hours = rememberLazyListState(initialFirstVisibleItemIndex = WheelCycles / 2 * 24 + initial / 60)
    val minutes = rememberLazyListState(initialFirstVisibleItemIndex = WheelCycles / 2 * 60 + initial % 60)
    val hourIndex by remember(hours) { derivedStateOf { hours.centeredIndex() } }
    val minuteIndex by remember(minutes) { derivedStateOf { minutes.centeredIndex() } }
    val rowHeight = maxOf(48.dp, with(LocalDensity.current) { 42.sp.toDp() })
    val availableHeight = LocalConfiguration.current.screenHeightDp.dp
    val visibleRows = if (availableHeight < rowHeight * 5 + 172.dp) 3 else 5

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(horizontal = 20.dp).widthIn(max = 368.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WheelLabel("时", Modifier.weight(1f))
                    Spacer(Modifier.width(ColumnGap))
                    WheelLabel("分", Modifier.weight(1f))
                }
                Box(
                    modifier = Modifier.fillMaxWidth().height(rowHeight * visibleRows).clipToBounds(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(rowHeight).background(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.shapes.small
                        )
                    )
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        TimeWheel(hours, 24, "小时", hourIndex, rowHeight, visibleRows, Modifier.weight(1f))
                        Box(Modifier.width(ColumnGap), contentAlignment = Alignment.Center) {
                            Text(
                                ":",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TimeWheel(minutes, 60, "分钟", minuteIndex, rowHeight, visibleRows, Modifier.weight(1f))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.small
                    ) { Text("取消") }
                    Button(
                        onClick = {
                            val selected = (hours.centeredIndex() % 24) * 60 + minutes.centeredIndex() % 60
                            onConfirm(SchedulerDefaults.formatMinute(selected))
                        },
                        enabled = !hours.isScrollInProgress && !minutes.isScrollInProgress,
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.small
                    ) { Text("完成") }
                }
            }
        }
    }
}

@Composable
private fun WheelLabel(label: String, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TimeWheel(
    state: LazyListState,
    cyclesThrough: Int,
    label: String,
    centered: Int,
    rowHeight: Dp,
    visibleRows: Int,
    modifier: Modifier
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val adjacentRows = visibleRows / 2
    LazyColumn(
        modifier = modifier.semantics { contentDescription = label },
        state = state,
        contentPadding = PaddingValues(vertical = rowHeight * adjacentRows),
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center)
    ) {
        items(cyclesThrough * WheelCycles) { index ->
            val distance = abs(centered - index)
            val isCurrent = distance == 0
            Box(
                modifier = Modifier.fillMaxWidth().height(rowHeight)
                    .clickable { scope.launch { state.animateScrollToItem(index) } }
                    .semantics { selected = isCurrent },
                contentAlignment = Alignment.Center
            ) {
                val fontSize = when (distance) {
                    0 -> 35.sp
                    1 -> 28.sp
                    else -> 23.sp
                }
                val color = when (distance) {
                    0 -> colors.onPrimaryContainer
                    1 -> colors.onSurfaceVariant
                    else -> colors.onSurfaceVariant.copy(alpha = 0.42f)
                }
                Text(
                    (index % cyclesThrough).toString().padStart(2, '0'),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = fontSize,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        fontFeatureSettings = "tnum"
                    ),
                    color = color
                )
            }
        }
    }
}

private fun LazyListState.centeredIndex(): Int {
    val layout = layoutInfo
    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
    return layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
        ?: firstVisibleItemIndex
}
