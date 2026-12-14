package com.fanmeng.codexquota.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal val QuotaIcon = ImageVector.Builder("Quota", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(4f, 13f)
        horizontalLineTo(8f)
        verticalLineTo(21f)
        horizontalLineTo(4f)
        close()
        moveTo(10f, 8f)
        horizontalLineTo(14f)
        verticalLineTo(21f)
        horizontalLineTo(10f)
        close()
        moveTo(16f, 3f)
        horizontalLineTo(20f)
        verticalLineTo(21f)
        horizontalLineTo(16f)
        close()
    }
}.build()

internal val ClockIcon = ImageVector.Builder("Clock", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
        moveTo(21f, 12f)
        arcTo(9f, 9f, 0f, true, true, 3f, 12f)
        arcTo(9f, 9f, 0f, true, true, 21f, 12f)
        close()
        moveTo(12f, 7f)
        verticalLineTo(12f)
        lineTo(15.5f, 14f)
    }
}.build()

internal val HourglassIcon = ImageVector.Builder("Hourglass", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
        moveTo(5f, 3f)
        horizontalLineTo(19f)
        moveTo(5f, 21f)
        horizontalLineTo(19f)
        moveTo(7f, 3f)
        verticalLineTo(7f)
        lineTo(12f, 12f)
        lineTo(7f, 17f)
        verticalLineTo(21f)
        moveTo(17f, 3f)
        verticalLineTo(7f)
        lineTo(12f, 12f)
        lineTo(17f, 17f)
        verticalLineTo(21f)
    }
}.build()

internal val ShieldIcon = ImageVector.Builder("Shield", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
        moveTo(12f, 2.5f)
        lineTo(20f, 6f)
        verticalLineTo(11f)
        curveTo(20f, 16f, 16.8f, 19.6f, 12f, 21.5f)
        curveTo(7.2f, 19.6f, 4f, 16f, 4f, 11f)
        verticalLineTo(6f)
        close()
        moveTo(8f, 12f)
        lineTo(11f, 15f)
        lineTo(16f, 9f)
    }
}.build()

internal val BatteryIcon = ImageVector.Builder("Battery", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
        moveTo(3f, 6.5f)
        horizontalLineTo(19f)
        verticalLineTo(17.5f)
        horizontalLineTo(3f)
        close()
        moveTo(22f, 10f)
        verticalLineTo(14f)
        moveTo(6f, 12f)
        horizontalLineTo(14f)
    }
}.build()
