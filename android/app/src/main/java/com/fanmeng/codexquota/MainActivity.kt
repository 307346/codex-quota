package com.fanmeng.codexquota

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.fanmeng.codexquota.ui.AppRoot
import com.fanmeng.codexquota.util.AppLog
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.DKGRAY),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.DKGRAY)
        )
        AppLog.i("MainActivity onCreate version=${BuildConfigCompat.versionName}")
        requestNotificationPermissionIfNeeded()
        setContent { AppRoot() }
        lifecycleScope.launch { ServiceLocator.alarmInstance(this@MainActivity).restoreDailyStart() }
    }

    /** Android 13+ 通知权限；被拒不影响调度，只是看不到结果通知。 */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_CODE)
        }
    }

    companion object {
        private const val REQUEST_CODE = 7301
    }
}

object BuildConfigCompat {
    const val versionName = "1.2.0-p15"
    const val versionCode = 43
}
