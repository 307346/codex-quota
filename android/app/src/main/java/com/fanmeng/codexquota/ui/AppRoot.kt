package com.fanmeng.codexquota.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fanmeng.codexquota.ui.theme.CodexQuotaTheme
import kotlinx.coroutines.launch

private enum class AppPage(val label: String, val icon: ImageVector, val selectedIcon: ImageVector = icon) {
    DASHBOARD("额度", Icons.Outlined.Home, Icons.Filled.Home),
    SETTINGS("设置", Icons.Outlined.Settings),
    HISTORY("历史", ClockIcon)
}

@Composable
fun AppRoot() {
    CodexQuotaTheme {
        val pager = rememberPagerState { AppPage.entries.size }
        val scope = rememberCoroutineScope()
        val pageState = rememberSaveableStateHolder()
        fun goTo(page: AppPage) {
            scope.launch { pager.animateScrollToPage(page.ordinal) }
        }

        val colors = MaterialTheme.colorScheme
        Scaffold(
            modifier = Modifier.drawBehind {
                drawRect(colors.background)
                drawRect(Brush.radialGradient(
                    listOf(Color(0xFFF8D8B4), Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 0.09f),
                    radius = size.width * 0.87f
                ))
                drawRect(Brush.radialGradient(
                    listOf(Color(0xFFFFFCF7), Color.Transparent),
                    center = Offset(0f, size.height * 0.24f),
                    radius = size.width
                ))
            },
            containerColor = Color.Transparent,
            bottomBar = {
                AppBottomBar(AppPage.entries[pager.currentPage], onPageSelected = ::goTo)
            }
        ) { padding ->
            HorizontalPager(state = pager, modifier = Modifier.padding(padding).fillMaxSize()) { index ->
                val page = AppPage.entries[index]
                pageState.SaveableStateProvider(page.name) {
                    when (page) {
                        AppPage.DASHBOARD -> DashboardScreen(
                            active = pager.settledPage == index,
                            onOpenHistory = { goTo(AppPage.HISTORY) }
                        )
                        AppPage.SETTINGS -> SettingsScreen(onBack = { goTo(AppPage.DASHBOARD) })
                        AppPage.HISTORY -> HistoryScreen()
                    }
                }
            }
        }
    }
}

@Composable
private fun AppBottomBar(currentPage: AppPage, onPageSelected: (AppPage) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, Color.White)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                        .union(WindowInsets(bottom = 10.dp))
                )
                .selectableGroup()
        ) {
            AppPage.entries.forEach { page ->
                val selected = currentPage == page
                val tint = if (selected) Color(0xFF103B30) else Color(0xFF6D6460)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onPageSelected(page) })
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                ) {
                    Icon(
                        imageVector = if (selected) page.selectedIcon else page.icon,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = tint
                    )
                    Text(
                        text = page.label,
                        color = tint,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }
    }
}
