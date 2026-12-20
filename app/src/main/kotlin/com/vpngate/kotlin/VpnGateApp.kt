package com.vpngate.kotlin

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.vpngate.kotlin.data.local.PreferencesRepository
import com.vpngate.kotlin.data.remote.VpnGateApi
import com.vpngate.kotlin.data.repository.VpnRepository

class VpnGateApp : Application() {

    lateinit var preferencesRepository: PreferencesRepository
        private set

    lateinit var vpnRepository: VpnRepository
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = PreferencesRepository(applicationContext)
        vpnRepository = VpnRepository(
            api = VpnGateApi(),
            preferences = preferencesRepository,
            context = applicationContext
        )
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                VPN_CHANNEL_ID,
                getString(R.string.vpn_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val VPN_CHANNEL_ID = "vpngate_tunnel_status"
    }
}
