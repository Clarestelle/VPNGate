package com.vpngate.kotlin.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.vpngate.kotlin.data.model.VpnConnectionState
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.service.VpnGateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object TunnelController {

    private val _state = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val state: StateFlow<VpnConnectionState> = _state.asStateFlow()

    var activeServer: VpnServer? = null
        private set

    var activeProtocol: VpnProtocol = VpnProtocol.OPENVPN
        private set

    fun updateState(next: VpnConnectionState) {
        _state.value = next
    }

    fun requestConnect(context: Context, server: VpnServer, protocol: VpnProtocol) {
        activeServer = server
        activeProtocol = protocol
        val intent = Intent(context, VpnGateService::class.java).apply {
            action = VpnGateService.ACTION_CONNECT
            putExtra(VpnGateService.EXTRA_PROTOCOL, protocol.id)
            putExtra(VpnGateService.EXTRA_SERVER_HOST, server.hostName)
            putExtra(VpnGateService.EXTRA_SERVER_IP, server.ip)
            putExtra(VpnGateService.EXTRA_SERVER_COUNTRY, server.countryLong)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    // --- 自動切換下一個節點（failover）---
    // 連線失敗（Error）時，依序嘗試佇列中的下一個節點（同協定），
    // 最多嘗試 MAX_FAILOVER_ATTEMPTS 個；成功連上或使用者手動斷線即清空。
    private const val MAX_FAILOVER_ATTEMPTS = 8
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var failoverQueue: ArrayDeque<VpnServer> = ArrayDeque()
    private var failoverProtocol: VpnProtocol = VpnProtocol.OPENVPN
    private var failoverAttempts = 0
    private var failoverJob: Job? = null

    fun requestConnectWithFailover(
        context: Context,
        first: VpnServer,
        protocol: VpnProtocol,
        candidates: List<VpnServer>
    ) {
        failoverQueue = ArrayDeque(candidates.filter { it.id != first.id })
        failoverProtocol = protocol
        failoverAttempts = 0
        watchForFailure(context.applicationContext)
        requestConnect(context, first, protocol)
    }

    private fun watchForFailure(appContext: Context) {
        failoverJob?.cancel()
        failoverJob = scope.launch {
            state.collect { current ->
                when (current) {
                    is VpnConnectionState.Error -> {
                        val next = failoverQueue.removeFirstOrNull()
                        if (next != null && failoverAttempts < MAX_FAILOVER_ATTEMPTS) {
                            failoverAttempts++
                            delay(3_000) // 放慢切換節奏，減少對本地路由器的衝擊
                            // delay 期間使用者可能已手動斷線或已連上，
                            // 只有仍處於 Error 才切換，避免「按斷線又自己連上」
                            if (state.value is VpnConnectionState.Error) {
                                requestConnect(appContext, next, failoverProtocol)
                            }
                        } else {
                            failoverQueue.clear()
                        }
                    }
                    // 連上後保留佇列供斷線時切換，但不重置次數，
                    // 避免「連上幾秒就斷」無限循環換節點耗電耗流量
                    is VpnConnectionState.Connected -> Unit
                    else -> Unit
                }
            }
        }
    }

    fun requestDisconnect(context: Context) {
        failoverQueue.clear()
        failoverJob?.cancel()
        val intent = Intent(context, VpnGateService::class.java).apply {
            action = VpnGateService.ACTION_DISCONNECT
        }
        runCatching { context.startService(intent) }
    }

    /**
     * 已內嵌 OpenVPN3 引擎（io.github.tim06:openvpn），
     * 由 VpnGateService 實作 IOpenVPNService 回呼並啟動原生引擎。
     */
    fun hasEmbeddedOpenVpnEngine(): Boolean = true
}
