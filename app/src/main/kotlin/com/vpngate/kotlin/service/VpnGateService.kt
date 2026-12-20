package com.vpngate.kotlin.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.vpngate.kotlin.BuildConfig
import com.vpngate.kotlin.MainActivity
import com.vpngate.kotlin.VpnGateApp
import com.vpngate.kotlin.VpnGateApp.Companion.VPN_CHANNEL_ID
import com.vpngate.kotlin.data.local.VpnUserSettings
import com.vpngate.kotlin.data.model.VpnConnectionState
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.vpn.MultiProtocolManager
import com.vpngate.kotlin.vpn.OpenVpnProfileBuilder
import com.vpngate.kotlin.vpn.ProtocolAutoSelector
import com.vpngate.kotlin.vpn.SoftEtherSslClient
import com.vpngate.kotlin.vpn.SstpTunnelClient
import com.vpngate.kotlin.vpn.TunnelController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class VpnGateService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopTunnel()
                return START_NOT_STICKY
            }
            ACTION_CONNECT -> {
                val server = TunnelController.activeServer
                if (server == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val protocol = VpnProtocol.fromId(intent.getStringExtra(EXTRA_PROTOCOL))
                startForegroundCompat(buildNotification("正在準備 ${protocol.shortLabel}", server.countryLong))
                serviceScope.launch {
                    connectWithProtocol(server, protocol)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun connectWithProtocol(server: VpnServer, protocol: VpnProtocol) {
        val resolved = if (protocol == VpnProtocol.AUTO) {
            ProtocolAutoSelector.select(server).primary
        } else {
            protocol
        }

        TunnelController.updateState(VpnConnectionState.Preparing(server, resolved))
        val app = application as VpnGateApp
        val settings = app.preferencesRepository.settings.first()

        runCatching {
            when (resolved) {
                VpnProtocol.OPENVPN -> connectOpenVpn(server, settings)
                VpnProtocol.L2TP_IPSEC -> handleL2tpIpsec(server, settings)
                VpnProtocol.SSTP -> handleSstp(server, settings)
                VpnProtocol.SOFTETHER -> handleSoftEther(server, settings)
                VpnProtocol.AUTO -> connectOpenVpn(server, settings)
            }
        }.onFailure { err ->
            TunnelController.updateState(
                VpnConnectionState.Error(
                    message = err.message ?: "建立 ${resolved.label} 通道失敗",
                    server = server,
                    protocol = resolved
                )
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun connectOpenVpn(server: VpnServer, settings: VpnUserSettings) {
        val profileFile = OpenVpnProfileBuilder.writeProfile(this, server, settings)
        TunnelController.updateState(VpnConnectionState.Connecting(server, VpnProtocol.OPENVPN))

        if (TunnelController.hasEmbeddedOpenVpnEngine()) {
            // Only establish the TUN once a real engine exists to forward its
            // packets. Establishing a default-route TUN with no data plane
            // blackholes all traffic for as long as it stays up.
            tunInterface?.close()
            tunInterface = establishTunInterface(server.hostName, settings)
            TunnelController.updateState(
                VpnConnectionState.Connected(server, VpnProtocol.OPENVPN, System.currentTimeMillis())
            )
            updateNotification("已連線 (OpenVPN)", "${server.countryLong} · ${server.ip}")
        } else {
            TunnelController.updateState(
                VpnConnectionState.Error(
                    message = "已產生 ${profileFile.name}。請點擊「匯出設定檔」透過 OpenVPN 用戶端連線，或於 TunnelController 接入 ics-openvpn 核心。",
                    server = server,
                    protocol = VpnProtocol.OPENVPN
                )
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun handleL2tpIpsec(server: VpnServer, settings: VpnUserSettings) {
        MultiProtocolManager.writeProtocolProfile(this, VpnProtocol.L2TP_IPSEC, server, settings)
        MultiProtocolManager.copyL2tpCredentials(this, server)
        val note = if (MultiProtocolManager.isL2tpNativelySupported()) {
            "已複製 L2TP/IPsec 金鑰（PSK: vpn）。請至 Android 系統 VPN 設定新增 ${server.ip}。"
        } else {
            "Android 12+ 已移除內建 L2TP/IPsec，已為你匯出設定並複製金鑰，建議改用 OpenVPN、MS-SSTP 或 SoftEther。"
        }
        TunnelController.updateState(
            VpnConnectionState.Error(message = note, server = server, protocol = VpnProtocol.L2TP_IPSEC)
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun handleSstp(server: VpnServer, settings: VpnUserSettings) {
        TunnelController.updateState(VpnConnectionState.Connecting(server, VpnProtocol.SSTP))
        val profileFile = MultiProtocolManager.writeProtocolProfile(this, VpnProtocol.SSTP, server, settings)
        val client = SstpTunnelClient(protectSocket = { protect(it) })
        val probe = client.probeAndHandshake(server.sstpProfile)
        val summary = probe.fold(
            onSuccess = { "SSTP TLS 握手回應：${it.statusLine}（${it.connectedHost}）。完整 PPP 封包轉發可接續 SstpTunnelClient，或匯出 ${profileFile.name}。" },
            onFailure = { "SSTP 443 握手探測未完成：${it.message}。已產生 ${profileFile.name} 可匯出使用。" }
        )
        TunnelController.updateState(
            VpnConnectionState.Error(message = summary, server = server, protocol = VpnProtocol.SSTP)
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun handleSoftEther(server: VpnServer, settings: VpnUserSettings) {
        TunnelController.updateState(VpnConnectionState.Connecting(server, VpnProtocol.SOFTETHER))
        val profileFile = MultiProtocolManager.writeProtocolProfile(this, VpnProtocol.SOFTETHER, server, settings)
        val client = SoftEtherSslClient(protectSocket = { protect(it) })
        val probe = client.probeAvailablePort(server.softEtherProfile)
        val summary = probe.fold(
            onSuccess = { "SoftEther 可用埠號 ${it.host}:${it.port}（Hub: ${it.hub}，${it.statusLine}）。完整 Session 封包請接續 SoftEtherSslClient，或匯出 ${profileFile.name}。" },
            onFailure = { "SoftEther 多埠探測失敗：${it.message}。已產生 ${profileFile.name} 可匯出使用。" }
        )
        TunnelController.updateState(
            VpnConnectionState.Error(message = summary, server = server, protocol = VpnProtocol.SOFTETHER)
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun establishTunInterface(
        sessionName: String,
        settings: VpnUserSettings
    ): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("VPNGate - $sessionName")
            .setMtu(settings.mtuSize.coerceIn(1280, 1450))
            .addAddress("10.8.0.2", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(settings.primaryDns.ifBlank { BuildConfig.DEFAULT_PRIMARY_DNS })
            .addDnsServer(settings.secondaryDns.ifBlank { BuildConfig.DEFAULT_SECONDARY_DNS })

        // Android 13+ 智慧分流：排除區域網路段，維持內網裝置與本地服務正常直連
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && settings.splitTunnelMode != "global") {
            val lanPrefixes = listOf(
                android.net.IpPrefix(java.net.InetAddress.getByName("10.0.0.0"), 8),
                android.net.IpPrefix(java.net.InetAddress.getByName("172.16.0.0"), 12),
                android.net.IpPrefix(java.net.InetAddress.getByName("192.168.0.0"), 16),
                android.net.IpPrefix(java.net.InetAddress.getByName("169.254.0.0"), 16)
            )
            lanPrefixes.forEach { builder.excludeRoute(it) }
            // 若需「中國大陸網段直連 (bypass_cn)」，可在此載入 chnroutes CIDR 清單並呼叫 excludeRoute()
        }

        if (settings.blockIpv6Leak) {
            builder.addAddress("fd00:1::2", 64)
            builder.addRoute("::", 0)
        }

        // App 分流（Per-App Split Tunneling）：addAllowedApplication 與 addDisallowedApplication 互斥
        when (settings.appSplitMode) {
            "bypass" -> {
                // 排除本 App 自身以避免 API 拉取形成迴圈
                runCatching { builder.addDisallowedApplication(packageName) }
                settings.appSplitPackages.forEach { targetPkg ->
                    if (targetPkg != packageName) {
                        runCatching { builder.addDisallowedApplication(targetPkg) }
                    }
                }
            }
            "include" -> {
                var addedCount = 0
                settings.appSplitPackages.forEach { targetPkg ->
                    if (targetPkg != packageName && runCatching { builder.addAllowedApplication(targetPkg) }.isSuccess) {
                        addedCount++
                    }
                }
                // 若白名單皆未安裝則改為僅排除自身，避免通道完全無流量
                if (addedCount == 0) {
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }
        }

        return builder.establish()
    }

    private fun stopTunnel() {
        runCatching { tunInterface?.close() }
        tunInterface = null
        TunnelController.updateState(VpnConnectionState.Disconnected)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, subtitle: String) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification(title, subtitle))
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VpnGateService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, VPN_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "中斷連線", disconnectIntent)
            .build()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { tunInterface?.close() }
        tunInterface = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_CONNECT = "${BuildConfig.APPLICATION_ID}.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "${BuildConfig.APPLICATION_ID}.ACTION_DISCONNECT"
        const val EXTRA_PROTOCOL = "extra_protocol"
        const val EXTRA_SERVER_HOST = "extra_server_host"
        const val EXTRA_SERVER_IP = "extra_server_ip"
        const val EXTRA_SERVER_COUNTRY = "extra_server_country"
        private const val NOTIFICATION_ID = 1001
    }
}
