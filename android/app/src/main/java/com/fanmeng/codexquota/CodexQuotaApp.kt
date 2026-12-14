package com.fanmeng.codexquota

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.fanmeng.codexquota.platform.Notifier
import com.fanmeng.codexquota.work.ReconcileWorker
import com.fanmeng.codexquota.util.AppLog

class CodexQuotaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Notifier(this).createChannelIfNeeded()
        registerNetworkCallback()
        AppLog.i("Application onCreate")
    }

    /** 网络恢复时补一次对账（需求 §6「网络重连」），不做高频轮询。 */
    private fun registerNetworkCallback() {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                AppLog.i("网络恢复，触发一次对账")
                ReconcileWorker.enqueue(applicationContext, reason = "network_available")
            }
        })
    }
}
