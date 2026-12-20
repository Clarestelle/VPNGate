package com.vpngate.kotlin.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.vpngate.kotlin.data.model.VpnConnectionState
import com.vpngate.kotlin.data.model.VpnProtocol
import com.vpngate.kotlin.data.model.VpnServer
import com.vpngate.kotlin.service.VpnGateService
import kotlinx.coroutines.flow.MutableStateFlow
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

    fun requestDisconnect(context: Context) {
        val intent = Intent(context, VpnGateService::class.java).apply {
            action = VpnGateService.ACTION_DISCONNECT
        }
        context.startService(intent)
    }

    /**
     * 整合 ics-openvpn / openvpn3 AAR 時，將此回傳值改為 true，
     * 並於 VpnGateService.connectOpenVpn() 啟動原生引擎。
     */
    fun hasEmbeddedOpenVpnEngine(): Boolean = false
}
