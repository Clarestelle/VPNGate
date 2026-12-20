package com.vpngate.kotlin.service

import android.app.Notification
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.tim.basevpn.state.ConnectionState
import com.tim.openvpn.OpenVPNThreadv3
import com.tim.openvpn.model.CIDRIP
import com.tim.openvpn.service.IOpenVPNService
import net.openvpn.ovpn3.ClientAPI_Event
import net.openvpn.ovpn3.ClientAPI_LogInfo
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 系統 VPN 服務，同時是內嵌 OpenVPN3 引擎（io.github.tim06:openvpn）的宿主：
 * 引擎透過 [IOpenVPNService] 回呼把伺服器下推的 IP / 路由 / DNS 交給本服務，
 * 由 [openTun] 合併使用者設定（分流、區網直連、IPv6 防洩漏）後建立 TUN。
 *
 * 注意不要使用函式庫自帶的 OpenVPNService / VpnServiceConnection：
 * 其 start(config) 會丟棄傳入的設定，且會失去本 App 的分流/DNS/MTU 控制權。
 */
class VpnGateService : VpnService(), IOpenVPNService {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null

    // ---- OpenVPN 引擎狀態 ----
    @Volatile
    private var engine: OpenVPNThreadv3? = null
    private var engineThread: Thread? = null
    private var connectWatchdog: Job? = null

    // 連線世代編號：快速換節點時，舊引擎的遲到回呼不得污染新連線
    @Volatile
    private var connectGeneration = 0

    @Volatile
    private var activeServer: VpnServer? = null

    @Volatile
    private var activeSettings: VpnUserSettings? = null

    @Volatile
    private var userDisconnectRequested = false

    // ---- 引擎回呼收集的 TUN 參數（openTun 時一次套用）----
    private val tunLock = Any()
    private var engineMtu: Int = 0
    private var localIp: CIDRIP? = null
    private var localIpv6: String? = null
    private val engineDnsServers = mutableListOf<String>()
    private val engineRoutes = mutableListOf<CIDRIP>()
    private val engineRoutesV6 = mutableListOf<String>()
    private var searchDomain: String? = null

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
        // 仍寫出 .ovpn 設定檔，保留「匯出給外部用戶端」功能
        OpenVpnProfileBuilder.writeProfile(this, server, settings)
        TunnelController.updateState(VpnConnectionState.Connecting(server, VpnProtocol.OPENVPN))

        // 若已有舊引擎在跑，先停掉再啟動新的
        engine?.let { runCatching { it.stopVPN() } }
        engine = null
        engineThread = null

        activeServer = server
        activeSettings = settings
        fatalHandledFor = null
        val generation = ++connectGeneration
        userDisconnectRequested = false
        resetTunParameters()

        val config = OpenVpnProfileBuilder.buildEngineConfig(server, settings)
        val newEngine = object : OpenVPNThreadv3(this, config) {
            override fun log(info: ClientAPI_LogInfo?) {
                val text = info?.text.orEmpty()
                if (text.isNotBlank()) Log.i(TAG, "ovpn: $text")
                // 連上後 5~10 秒斷開的典型簽名：SoftEther 資料通道 bug /
                // 節點滿載。立即停引擎並回報 Error，讓自動切換換節點/傳輸。
                if (text.contains("DECRYPT_ERROR") ||
                    text.contains("Session invalidated") ||
                    text.contains("AUTH_FAILED")
                ) {
                    if (generation == connectGeneration) onEngineFatal(server, text)
                }
                super.log(info)
            }

            override fun event(event: ClientAPI_Event?) {
                val name = event?.name.orEmpty()
                if (name.isNotBlank()) Log.i(TAG, "ovpn event: $name ${event?.info.orEmpty()}")
                if (name == "DISCONNECTED" && !userDisconnectRequested &&
                    TunnelController.state.value is VpnConnectionState.Connected
                ) {
                    if (generation == connectGeneration) onEngineFatal(server, "連線中斷（$name）")
                }
                super.event(event)
            }
        }
        engine = newEngine
        engineThread = Thread({
            runCatching { newEngine.run() }
                .onFailure { err -> Log.w(TAG, "OpenVPN 引擎執行結束（異常）", err) }
        }, "vpngate-openvpn-engine").apply {
            isDaemon = true
            start()
        }

        // 免費節點常握手後無回應；逾時未連上就主動停止，避免 UI 卡在連線中
        connectWatchdog?.cancel()
        connectWatchdog = serviceScope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (generation == connectGeneration &&
                TunnelController.state.value is VpnConnectionState.Connecting
            ) {
                Log.w(TAG, "OpenVPN 連線逾時，主動停止引擎")
                runCatching { newEngine.stopVPN() }
                TunnelController.updateState(
                    VpnConnectionState.Error(
                        message = "連線逾時，節點可能已失效或滿載，請換一個節點再試。",
                        server = server,
                        protocol = VpnProtocol.OPENVPN
                    )
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    @Volatile
    private var fatalHandledFor: String? = null

    private fun onEngineFatal(server: VpnServer, detail: String) {
        if (fatalHandledFor == server.id + detail) return
        fatalHandledFor = server.id + detail
        Log.w(TAG, "OpenVPN 致命錯誤，停止引擎交給自動切換：$detail")
        runCatching { engine?.stopVPN() }
        serviceScope.launch {
            delay(2_000)
            // 若自動切換已啟動新連線，狀態會是 Connecting/Connected，不要誤殺
            if (TunnelController.state.value is VpnConnectionState.Error) {
                forceCleanup()
            }
        }
        TunnelController.updateState(
            VpnConnectionState.Error(
                message = "節點連線中斷，自動切換下一個…",
                server = server,
                protocol = VpnProtocol.OPENVPN
            )
        )
    }

    // =====================================================================
    // IOpenVPNService：引擎回呼（注意參數可為 null，ctResolver /
    // connectivityManager 是 property 不是 method，依 AAR bytecode 查證）
    // =====================================================================

    override val ctResolver: ContentResolver?
        get() = contentResolver

    override val connectivityManager: ConnectivityManager?
        get() = getSystemService(ConnectivityManager::class.java)

    override fun setMtu(mtu: Int) {
        synchronized(tunLock) { engineMtu = mtu }
    }

    override fun addDNS(dns: String?) {
        if (!dns.isNullOrBlank()) {
            synchronized(tunLock) { engineDnsServers.add(dns) }
        }
    }

    override fun addRoute(route: CIDRIP?, isVpn: Boolean) {
        if (route != null && route.ip.isNotBlank()) {
            synchronized(tunLock) { engineRoutes.add(route) }
        }
    }

    override fun addRoute(a: String?, b: String?, c: String?, d: String?) {
        // tun_builder_reroute_gw 會以 ("0.0.0.0","0.0.0.0","127.0.0.1","vpnservice-tun") 呼叫
        val ip = a?.takeIf { it.isNotBlank() } ?: return
        val prefix = netmaskToPrefix(b)
        synchronized(tunLock) { engineRoutes.add(CIDRIP(ip, prefix)) }
    }

    override fun addRoutev6(ip: String?, device: String?) {
        if (!ip.isNullOrBlank()) {
            synchronized(tunLock) { engineRoutesV6.add(ip) }
        }
    }

    override fun setDomain(domain: String?) {
        synchronized(tunLock) { searchDomain = domain?.takeIf { it.isNotBlank() } }
    }

    override fun addHttpProxy(host: String?, port: Int): Boolean = false

    override fun setLocalIP(ip: CIDRIP?) {
        synchronized(tunLock) { localIp = ip }
    }

    override fun setLocalIPv6(ip: String?) {
        synchronized(tunLock) { localIpv6 = ip?.takeIf { it.isNotBlank() } }
    }

    override fun protectFd(socket: Int): Boolean = protect(socket)

    override fun trigger_sso(url: String?) {
        Log.i(TAG, "引擎要求 SSO 驗證（VPNGate 不支援）：$url")
    }

    override fun openTun(): ParcelFileDescriptor {
        val settings = activeSettings ?: VpnUserSettings()
        val server = activeServer
        val builder = Builder()
            .setSession("VPNGate - ${server?.hostName ?: "OpenVPN"}")
            .setBlocking(true)

        synchronized(tunLock) {
            val mtu = when {
                engineMtu in 1280..1500 -> engineMtu
                else -> settings.mtuSize.coerceIn(1280, 1450)
            }
            builder.setMtu(mtu)

            // 本地位址：優先用伺服器下推的 IP，缺失時退回預設值
            val v4 = localIp
            if (v4 != null && v4.ip.isNotBlank()) {
                builder.addAddress(v4.ip, v4.len.coerceIn(0, 32))
            } else {
                builder.addAddress("10.8.0.2", 24)
            }
            localIpv6?.let { addr ->
                val (ip, prefix) = splitAddressPrefix(addr, 64)
                runCatching { builder.addAddress(ip, prefix) }
            }

            // 路由：引擎下推的路由；無預設路由時補 0.0.0.0/0，
            // 避免部分流量直連洩漏（splitTunnelMode=global 時全域）
            val routes = engineRoutes.distinctBy { "${it.ip}/${it.len}" }
            routes.forEach { route ->
                runCatching { builder.addRoute(route.ip, route.len.coerceIn(0, 32)) }
            }
            if (routes.none { it.len == 0 }) {
                builder.addRoute("0.0.0.0", 0)
            }
            engineRoutesV6.distinct().forEach { route ->
                val (ip, prefix) = splitAddressPrefix(route, 0)
                runCatching { builder.addRoute(ip, prefix) }
            }

            // DNS：使用者設定優先，其次引擎下推，最後預設值
            val dnsServers = (listOf(settings.primaryDns, settings.secondaryDns) +
                engineDnsServers.toList())
                .filter { it.isNotBlank() }
                .ifEmpty {
                    listOf(BuildConfig.DEFAULT_PRIMARY_DNS, BuildConfig.DEFAULT_SECONDARY_DNS)
                }
            dnsServers.distinct().forEach { dns ->
                runCatching { builder.addDnsServer(dns) }
            }
            searchDomain?.let { domain ->
                runCatching { builder.addSearchDomain(domain) }
            }
        }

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
            // 以 TUN 承接 IPv6 全域路由，避免 IPv6 流量繞過通道洩漏
            runCatching { builder.addAddress("fd00:1::2", 64) }
            runCatching { builder.addRoute("::", 0) }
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
            else -> {
                runCatching { builder.addDisallowedApplication(packageName) }
            }
        }

        val pfd = builder.establish()
            ?: throw IllegalStateException("無法建立 TUN 介面（VPN 權限可能未授予）")
        tunInterface?.close()
        tunInterface = pfd
        return pfd
    }

    override fun updateStateThread(state: ConnectionState) {
        val server = activeServer ?: return
        Log.i(TAG, "OpenVPN 引擎狀態：$state")
        when (state) {
            ConnectionState.CONNECTED -> {
                if (TunnelController.state.value !is VpnConnectionState.Connecting) {
                    Log.i(TAG, "忽略遲到的 CONNECTED 回呼（目前狀態非 Connecting）")
                    return
                }
                connectWatchdog?.cancel()
                TunnelController.updateState(
                    VpnConnectionState.Connected(server, VpnProtocol.OPENVPN, System.currentTimeMillis())
                )
                updateNotification("已連線 (OpenVPN)", "${server.countryLong} · ${server.ip}")
            }
            ConnectionState.CONNECTING,
            ConnectionState.READYFORCONNECT -> {
                if (TunnelController.state.value !is VpnConnectionState.Connected) {
                    TunnelController.updateState(
                        VpnConnectionState.Connecting(server, VpnProtocol.OPENVPN)
                    )
                }
            }
            ConnectionState.PERMISSION_NOT_GRANTED -> {
                connectWatchdog?.cancel()
                TunnelController.updateState(
                    VpnConnectionState.Error(
                        message = "VPN 權限未授予，請重新點擊連線並允許系統授權。",
                        server = server,
                        protocol = VpnProtocol.OPENVPN
                    )
                )
            }
            ConnectionState.DISCONNECTING,
            ConnectionState.DISCONNECTED,
            ConnectionState.IDLE -> {
                // 實際清理交給 openvpnStopped()，避免與引擎執行緒競態
            }
        }
    }

    override fun openvpnStopped() {
        Log.i(TAG, "OpenVPN 引擎已停止")
        val stateNow = TunnelController.state.value
        if (stateNow is VpnConnectionState.Connecting ||
            stateNow is VpnConnectionState.Connected
        ) {
            // 新連線已在進行，舊引擎的停止回呼不得關掉新 TUN / stopSelf
            Log.i(TAG, "已有新連線進行中，忽略舊引擎停止清理")
            return
        }
        connectWatchdog?.cancel()
        engine = null
        engineThread = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        val current = TunnelController.state.value
        if (current !is VpnConnectionState.Error) {
            TunnelController.updateState(VpnConnectionState.Disconnected)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun resetTunParameters() {
        synchronized(tunLock) {
            engineMtu = 0
            localIp = null
            localIpv6 = null
            engineDnsServers.clear()
            engineRoutes.clear()
            engineRoutesV6.clear()
            searchDomain = null
        }
    }

    private fun netmaskToPrefix(netmask: String?): Int = when (netmask) {
        "255.255.255.255" -> 32
        "255.255.255.0" -> 24
        "255.255.0.0" -> 16
        "255.0.0.0" -> 8
        "0.0.0.0", null, "" -> 0
        else -> netmask.split('.')
            .mapNotNull { it.toIntOrNull() }
            .sumOf { Integer.bitCount(it and 0xFF) }
            .coerceIn(0, 32)
    }

    private fun splitAddressPrefix(value: String, defaultPrefix: Int): Pair<String, Int> {
        val parts = value.split('/', limit = 2)
        val prefix = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 128) ?: defaultPrefix
        return parts[0] to prefix
    }

    // =====================================================================
    // 其他協定（維持原有行為：L2TP 跳系統設定、SSTP/SoftEther 探測骨架）
    // =====================================================================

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

    private fun stopTunnel() {
        userDisconnectRequested = true
        connectWatchdog?.cancel()
        val currentEngine = engine
        if (currentEngine != null) {
            runCatching { currentEngine.stopVPN() }
            TunnelController.updateState(VpnConnectionState.Disconnected)
            // 引擎卡在 Connecting 時 openvpnStopped() 可能永遠不回呼，
            // TUN 與 DNS 就會殘留、污染本機網路（其他 VPN 也連不上，
            // 要開關飛行模式才恢復）。2 秒寬限後強制清理。
            serviceScope.launch {
                delay(1_000)
                forceCleanup(killProcess = true)
            }
        } else {
            forceCleanup(killProcess = true)
        }
    }

    /** 不等引擎回呼，強制關閉 TUN、釋放底層網路並結束服務。 */
    private fun forceCleanup(killProcess: Boolean = false) {
        runCatching { tunInterface?.close() }
        tunInterface = null
        runCatching { setUnderlyingNetworks(null) }
        if (TunnelController.state.value !is VpnConnectionState.Error) {
            TunnelController.updateState(VpnConnectionState.Disconnected)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        if (killProcess) {
            // 引擎 native 層可能仍握著 TUN fd 的副本，只關 Java 端
            // ParcelFileDescriptor 釋放不了系統唯一的 VPN 槽位，
            // 其他 VPN 要等幾分鐘才能連。手動斷線直接結束程序，
            // 立刻釋放槽位、socket 與 DNS（App 會一併關閉，重開即可）。
            android.os.Process.killProcess(android.os.Process.myPid())
        }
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
        connectWatchdog?.cancel()
        engine?.let { runCatching { it.stopVPN() } }
        engine = null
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
        private const val CONNECT_TIMEOUT_MS = 25_000L
        private const val TAG = "VpnGateService"
    }
}
